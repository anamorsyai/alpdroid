package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

/**
 * `restore` reads any `.tar.gz` the user picks, so a damaged or crafted header must not extract
 * silently. Each ustar header's checksum is now verified against both conventions in the wild: the
 * unsigned byte sum POSIX specifies and the signed-byte sum older writers used.
 */
class AlpineBackupChecksumTest {
    private val body = "hello\n".toByteArray()

    @Test
    fun aCorruptedHeaderIsRefused() {
        val header = header("notes.txt", '0', body.size.toLong(), signed = false)
        // A mode digit: the name and size stay valid, only the stored sum stops matching.
        header[103] = '7'.code.toByte()
        val error = restoreExpectingFailure(archive(header, body))
        assertTrue(
            "expected a checksum failure, got: ${error?.message}",
            error?.message?.contains("checksum") == true,
        )
    }

    @Test
    fun aHeaderWithTheStandardUnsignedChecksumIsAccepted() {
        val name = "notes-ü.txt"
        val dest = restore(archive(header(name, '0', body.size.toLong(), signed = false), body))
        assertEquals("hello\n", File(dest, name).readText())
    }

    @Test
    fun aHeaderWithTheOlderSignedByteChecksumIsAccepted() {
        // The high bytes in this name make the two conventions disagree; this header carries the
        // signed sum, which a strict POSIX-only check would reject.
        val name = "ملف-تجربة.txt"
        val dest = restore(archive(header(name, '0', body.size.toLong(), signed = true), body))
        assertEquals("hello\n", File(dest, name).readText())
    }

    /** A ustar header whose checksum field carries the chosen convention's sum. */
    private fun header(name: String, type: Char, size: Long, signed: Boolean): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
        System.arraycopy("0000644".toByteArray(), 0, header, 100, 7)
        System.arraycopy(java.lang.Long.toOctalString(size).padStart(11, '0').toByteArray(), 0, header, 124, 11)
        header[156] = type.code.toByte()
        System.arraycopy("ustar".toByteArray(), 0, header, 257, 5)
        System.arraycopy("00".toByteArray(), 0, header, 263, 2)
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        var sum = 0L
        for (b in header) sum += if (signed) b.toInt().toLong() else (b.toInt() and 0xFF).toLong()
        assertTrue("test header must keep a positive sum", sum > 0)
        System.arraycopy(java.lang.Long.toOctalString(sum).padStart(6, '0').toByteArray(), 0, header, 148, 6)
        header[154] = 0
        header[155] = ' '.code.toByte()
        return header
    }

    private fun archive(header: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gz ->
            gz.write(header)
            gz.write(data)
            gz.write(ByteArray((512 - (data.size % 512)) % 512))
            gz.write(ByteArray(1024)) // two zero blocks: end of archive
        }
        return out.toByteArray()
    }

    private fun archiveFile(bytes: ByteArray): File =
        File(Files.createTempDirectory("alpdroid-checksum").toFile(), "backup.tar.gz").apply { writeBytes(bytes) }

    private fun destRoot(): File =
        File(Files.createTempDirectory("alpdroid-checksum-dst").toFile(), "alpine-rootfs")

    private fun restore(bytes: ByteArray): File {
        val dest = destRoot()
        AlpineBackup.restore(archiveFile(bytes), dest)
        return dest
    }

    private fun restoreExpectingFailure(bytes: ByteArray): Throwable? =
        runCatching { AlpineBackup.restore(archiveFile(bytes), destRoot()) }.exceptionOrNull()
}
