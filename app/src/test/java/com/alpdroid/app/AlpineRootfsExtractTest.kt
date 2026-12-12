package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/**
 * The install path's ustar reader against the archives it can actually meet: a path longer than ustar's 100-byte
 * name field, which arrives either as a prefix+name split (plain ustar) or in a pax extended header.
 *
 * It used to read the name field alone. A split entry was then extracted at the bare name — the file landed in the
 * rootfs root instead of its directory, with nothing reporting it, and the archive's checksum still matched because
 * that covers the whole download, not the placement. A pax entry aborted the install outright.
 */
class AlpineRootfsExtractTest {
    private fun tempDir(): File = Files.createTempDirectory("alp-rootfs").toFile()

    private fun archiveOf(block: (AlpineBackup.UstarWriter) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = AlpineBackup.UstarWriter(out)
        block(writer)
        writer.finish()
        return out.toByteArray()
    }

    private fun tempFile(suffix: String, text: String): File =
        File.createTempFile("alpdroid-rootfs", suffix).apply { writeText(text); deleteOnExit() }

    @Test
    fun `a name split across prefix and name lands in its own directory`() {
        val name = "usr/share/alpine/" + "a-fairly-long-directory-name/".repeat(3) + "file.txt"
        assertTrue("the test name must not fit ustar's name field", name.length > 100)
        assertTrue("the test name must still fit prefix+name", name.length < 256)
        val archive = archiveOf { w -> w.writeFile(name, tempFile(".txt", "hi\n"), 0b110100100) }

        val root = tempDir()
        AlpineRootfs.extractUstar(ByteArrayInputStream(archive), root)

        assertEquals("hi\n", File(root, name).readText())
        assertFalse("the entry must not also appear at the bare name field", File(root, "file.txt").exists())
    }

    @Test
    fun `a path too long for prefix and name arrives in a pax header and still lands correctly`() {
        val name = "usr/lib/" + "deeply-nested-package-directory/".repeat(8) + "index.js"
        assertTrue("the test name must be longer than prefix+name can hold", name.length > 256)
        val archive = archiveOf { w -> w.writeFile(name, tempFile(".js", "console.log(1)\n"), 0b110100100) }

        val root = tempDir()
        AlpineRootfs.extractUstar(ByteArrayInputStream(archive), root)

        assertEquals("console.log(1)\n", File(root, name).readText())
    }

    @Test
    fun `an ordinary short entry is unaffected`() {
        val archive = archiveOf { w ->
            w.writeDirectory("etc")
            w.writeFile("etc/hostname", tempFile(".txt", "alpine\n"), 0b110100100)
        }
        val root = tempDir()
        AlpineRootfs.extractUstar(ByteArrayInputStream(archive), root)
        assertEquals("alpine\n", File(root, "etc/hostname").readText())
    }
}
