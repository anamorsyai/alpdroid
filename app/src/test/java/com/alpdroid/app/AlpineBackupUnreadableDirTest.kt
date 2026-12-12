package com.alpdroid.app

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A backup that could not list a directory used to skip it in silence: the archive was written, renamed into place,
 * and every file under that directory was missing from a backup the user had no reason to doubt. It has to fail
 * instead, name the directory, and leave nothing behind — a loud failure someone can act on beats a complete-looking
 * archive that is not complete.
 */
class AlpineBackupUnreadableDirTest {
    private fun tempDir(): File = Files.createTempDirectory("alp-backup").toFile()

    private fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    private val madeUnreadable = mutableListOf<File>()

    @After
    fun restorePermissions() {
        madeUnreadable.forEach {
            it.setReadable(true, false)
            it.setExecutable(true, false)
        }
    }

    @Test
    fun `a directory that cannot be listed fails the backup and is named`() {
        val root = tempDir().resolve("rootfs")
        val dest = tempDir().resolve("backup.tar.gz")
        write(File(root, "etc/hostname"), "alpine\n")
        val locked = File(root, "locked").apply { mkdirs() }
        write(File(locked, "secret.txt"), "x\n")

        locked.setReadable(false, false)
        madeUnreadable += locked
        assumeTrue("this filesystem does not block listing on chmod (running as root?)", locked.listFiles() == null)

        val error = runCatching { AlpineBackup.backup(root, dest) }.exceptionOrNull()

        assertTrue("the backup must fail rather than silently skip the directory", error is IllegalStateException)
        val message = error?.message ?: ""
        assertTrue("the message must name the directory, was: $message", message.contains(locked.absolutePath))
        assertTrue("the message must say the backup was not written, was: $message", message.contains("not written"))
        assertFalse("no archive may be left at the destination", dest.exists())
        assertFalse("no .part file may be left behind", File(dest.parentFile, "${dest.name}.part").exists())
    }

    @Test
    fun `a tree with nothing locked still backs up normally`() {
        val root = tempDir().resolve("rootfs")
        val dest = tempDir().resolve("backup.tar.gz")
        write(File(root, "etc/hostname"), "alpine\n")

        AlpineBackup.backup(root, dest)

        assertTrue("the archive must be written", dest.isFile && dest.length() > 0)
    }
}
