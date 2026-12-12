package com.alpdroid.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * The guest shell's EXIT trap is the last line of defence against a daemon a tool started
 * (`python -m http.server &`, a background build) outliving the tab that started it. It is a shell
 * string, so nothing on the Kotlin side can type-check it: these tests run the real thing through
 * /bin/sh and check that a process left in the shell's own process group is actually gone once the
 * shell exits.
 *
 * `setsid` puts the test's shell in its own session, so the process group the trap kills is that
 * shell's own and never the test JVM's.
 */
class AlpineSessionExitTrapTest {
    @Test
    fun theTrapKillsADaemonLeftInTheShellsProcessGroup() {
        val setsid = listOf("/usr/bin/setsid", "/bin/setsid").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("setsid is needed to run the shell in its own process group", setsid != null)
        val dir = Files.createTempDirectory("alpdroid-exit-trap").toFile()
        val marker = File(dir, "daemon-alive")
        // A daemon in the shell's own process group, then a normal exit — what closing a tab does.
        val script = AlpineSession.EXIT_REAPER +
            "( sleep 1; : > '" + marker.absolutePath + "' ) & exit 0"
        val process = ProcessBuilder(setsid!!.absolutePath, "/bin/sh", "-c", script)
            .redirectErrorStream(true)
            .start()
        assertTrue("the shell must exit on its own", process.waitFor(20, TimeUnit.SECONDS))
        Thread.sleep(2500)
        assertFalse(
            "the EXIT trap must kill the daemon left in the shell's process group",
            marker.exists(),
        )
    }

    @Test
    fun theTrapPassesARealProcessIdToKill() {
        // The bug this guards against: the dollars were written backslash-escaped, so the shell
        // handed `kill` the literal two characters "$$" instead of a pid, every invocation failed
        // with "illegal pid", and the trap silently did nothing at all.
        val dollars = "" + '\$' + '\$'
        assertTrue("the trap must use an unescaped \$\$", AlpineSession.EXIT_REAPER.contains("-$dollars"))
        assertFalse("the trap must not escape the dollars", AlpineSession.EXIT_REAPER.contains("\\$dollars"))
        // busybox/dash `kill` do not take "--" as an end-of-options marker; it was read as a pid.
        assertFalse("kill must not be given a -- it cannot parse", AlpineSession.EXIT_REAPER.contains("-- "))
    }
}
