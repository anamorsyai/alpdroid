package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The proot command line and environment decide whether the guest boots at all, and they had no
 * test coverage at all. Both builders are pure functions, so they are exercised here on a plain
 * JVM — no device, no rootfs.
 */
class AlpineSessionArgvTest {
    private val proot = "/data/app/lib/arm64/libalpineterm_proot.so"
    private val root = "/data/user/0/com.alpdroid.app/files/alpine-rootfs"
    private val guestTmp = "/data/user/0/com.alpdroid.app/cache/guest-tmp"

    private fun argv(
        sharedStorage: String? = "/storage/emulated/0",
        removableBinds: List<String> = emptyList(),
        command: String = "/bin/sh -i",
    ) = AlpineSession.buildAlpineArgv(proot, root, guestTmp, sharedStorage, removableBinds, command)

    private fun env(
        fastProotTracing: Boolean = false,
        efficiencyMask: String? = null,
        rows: Int = 24,
        cols: Int = 80,
    ) = AlpineSession.buildAlpineEnv(
        nativeLibDirPath = "/data/app/lib/arm64",
        prootScratchPath = "/data/user/0/com.alpdroid.app/cache/proot-scratch-7",
        rows = rows,
        cols = cols,
        fastProotTracing = fastProotTracing,
        efficiencyMask = efficiencyMask,
    )

    /** True when the argv carries the exact "-b host" pair [a], [b] — order matters to proot. */
    private fun binds(a: List<String>, flag: String, value: String): Boolean =
        a.windowed(2).any { it[0] == flag && it[1] == value }

    @Test fun argvStartsWithProotAndTheGuestRoot() {
        val a = argv()
        assertEquals(proot, a[0])
        assertEquals(listOf("-r", root), a.subList(1, 3))
    }

    @Test fun argvEmulatesRootAndReportsTheOlderKernel() {
        val a = argv()
        assertTrue(a.contains("-0"))
        assertTrue(binds(a, "-k", "3.10"))
    }

    @Test fun argvBindsThePseudoFilesystemsAndTheSharedGuestTmp() {
        val a = argv()
        assertTrue(binds(a, "-b", "/dev"))
        assertTrue(binds(a, "-b", "/proc"))
        assertTrue(binds(a, "-b", "/sys"))
        assertTrue(binds(a, "-b", "$guestTmp:/tmp"))
    }

    @Test fun argvBindsSharedStorageAtSdcardOnlyWhenItIsAvailable() {
        assertTrue(binds(argv(sharedStorage = "/storage/emulated/0"), "-b", "/storage/emulated/0:/sdcard"))
        assertFalse(argv(sharedStorage = null).contains("/storage/emulated/0:/sdcard"))
    }

    @Test fun argvCarriesTheRemovableDriveBindsItIsGiven() {
        val drives = listOf("-b", "/storage/1234-ABCD:/mnt/usb0")
        assertTrue(binds(argv(removableBinds = drives), "-b", "/storage/1234-ABCD:/mnt/usb0"))
    }

    @Test fun argvEndsWithTheWorkingDirectoryAndTheShellCommand() {
        val a = argv(command = "trap 'x' EXIT; /bin/sh -i")
        assertEquals(listOf("-w", "/root", "/bin/sh", "-c", "trap 'x' EXIT; /bin/sh -i"), a.takeLast(5))
    }

    @Test fun envCarriesTheLoginEnvironment() {
        val e = env()
        assertEquals("/root", e["HOME"])
        assertEquals("xterm-256color", e["TERM"])
        // musl needs a *UTF-8 locale name to turn on multibyte paths at all.
        assertEquals("C.UTF-8", e["LANG"])
        assertEquals("C.UTF-8", e["LC_ALL"])
        assertEquals("truecolor", e["COLORTERM"])
        assertEquals("/etc/profile", e["ENV"])
        assertTrue(e.getValue("PATH").endsWith("/root/.opencode/bin"))
        // The flat CA bundle, because the minirootfs has no hash-named cert symlinks.
        assertEquals("/etc/ssl/cert.pem", e["SSL_CERT_FILE"])
    }

    @Test fun envPointsProotAtItsOwnLoaderAndScratchDir() {
        val e = env()
        assertEquals("/data/app/lib/arm64", e["LD_LIBRARY_PATH"])
        assertEquals("/data/app/lib/arm64/libalpineterm_proot_loader.so", e["PROOT_LOADER"])
        assertEquals("/data/user/0/com.alpdroid.app/cache/proot-scratch-7", e["PROOT_TMP_DIR"])
    }

    @Test fun envReportsTheRealTerminalSize() {
        val e = env(rows = 51, cols = 137)
        assertEquals("137", e["COLUMNS"])
        assertEquals("51", e["LINES"])
    }

    @Test fun seccompStaysDisabledUnlessFastTracingIsOn() {
        assertEquals("1", env(fastProotTracing = false)["PROOT_NO_SECCOMP"])
        assertFalse(env(fastProotTracing = true).containsKey("PROOT_NO_SECCOMP"))
    }

    @Test fun efficiencyCoresBecomeTheCpuMask() {
        assertFalse(env(efficiencyMask = null).containsKey("ALPDROID_CPU_MASK"))
        assertEquals("f", env(efficiencyMask = "f")["ALPDROID_CPU_MASK"])
    }
}
