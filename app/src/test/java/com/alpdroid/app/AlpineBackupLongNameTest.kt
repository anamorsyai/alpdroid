package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/**
 * The cases ustar's fixed-width header fields cannot hold: a path whose last component is longer
 * than 100 bytes, a name too long to split into prefix+name at all, and a symlink target over 100
 * bytes. All three used to be written truncated, which produced a backup that restored a file
 * under a shorter name or a symlink pointing somewhere else — with no error anywhere, because the
 * app's own reader read back exactly the truncated field the writer had produced.
 *
 * The writer is exercised directly (the device-side [AlpineBackup.backup] walk needs
 * android.system.Os, which a plain JVM unit test does not have), and the restore path end to end.
 */
class AlpineBackupLongNameTest {
    private class Entry(val name: String, val type: Char, val linkName: String, val data: ByteArray)

    /** A ustar reader that understands pax extended headers, so a truncated field cannot pass. */
    private fun parse(archive: ByteArray): List<Entry> {
        val entries = mutableListOf<Entry>()
        var off = 0
        var pendingPath: String? = null
        var pendingLink: String? = null
        while (off + 512 <= archive.size) {
            val header = archive.copyOfRange(off, off + 512)
            if (header.all { it == 0.toByte() }) break
            val name = string(header, 0, 100)
            val prefix = string(header, 345, 155)
            val type = header[156].toInt().toChar()
            val link = string(header, 157, 100)
            val size = octal(header, 124, 12)
            off += 512
            val data = archive.copyOfRange(off, off + size.toInt())
            off += size.toInt() + ((512 - (size % 512)) % 512).toInt()
            if (type == 'x') {
                paxRecords(data).forEach { (key, value) ->
                    when (key) {
                        "path" -> pendingPath = value
                        "linkpath" -> pendingLink = value
                    }
                }
                continue
            }
            entries += Entry(
                pendingPath ?: if (prefix.isEmpty()) name else "$prefix/$name",
                type,
                pendingLink ?: link,
                data,
            )
            pendingPath = null
            pendingLink = null
        }
        return entries
    }

    private fun paxRecords(data: ByteArray): Map<String, String> {
        val records = HashMap<String, String>()
        var i = 0
        while (i < data.size) {
            var j = i
            while (j < data.size && data[j] != ' '.code.toByte()) j++
            if (j >= data.size) break
            val length = String(data, i, j - i, Charsets.US_ASCII).toIntOrNull() ?: break
            if (length <= 0 || i + length > data.size || i + length <= j) break
            val body = String(data, j + 1, i + length - j - 1, Charsets.UTF_8)
            val eq = body.indexOf('=')
            if (eq > 0) records[body.substring(0, eq)] = body.substring(eq + 1).trimEnd('\n')
            i += length
        }
        return records
    }

    private fun string(buf: ByteArray, offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun octal(buf: ByteArray, offset: Int, length: Int): Long {
        var end = offset
        while (end < offset + length && buf[end] != 0.toByte()) end++
        val text = String(buf, offset, end - offset, Charsets.US_ASCII).trim()
        return if (text.isEmpty()) 0L else text.toLong(8)
    }

    private fun write(block: (AlpineBackup.UstarWriter) -> Unit): List<Entry> {
        val out = ByteArrayOutputStream()
        val writer = AlpineBackup.UstarWriter(out)
        block(writer)
        writer.finish()
        return parse(out.toByteArray())
    }

    @Test
    fun aSymlinkTargetLongerThanTheFieldSurvives() {
        // node_modules, python venvs and pnpm stores all produce targets this long.
        val target = "/usr/lib/node_modules/" + "some-nested-package-name/".repeat(4) + "bin/cli.js"
        assertTrue("test target must exceed the 100-byte field", target.toByteArray().size > 100)
        val entries = write { w -> w.writeSymlink("usr/bin/tool", target) }
        assertEquals(1, entries.size)
        assertEquals('2', entries[0].type)
        assertEquals("usr/bin/tool", entries[0].name)
        assertEquals(target, entries[0].linkName)
    }

    @Test
    fun aNameThatCannotSplitStillCarriesItsWholePath() {
        val name = "opt/" + "d".repeat(200) + "/file"
        val file = File.createTempFile("alpdroid-long", ".txt").apply {
            writeText("x\n")
            deleteOnExit()
        }
        val entries = write { w -> w.writeFile(name, file, 0b110100100) }
        assertEquals(1, entries.size)
        assertEquals(name, entries[0].name)
    }

    @Test
    fun aNameTooLongToSplitIsRestoredUnderItsWholeName() {
        val source = Files.createTempDirectory("alpdroid-long-src").toFile()
        // One path component over 100 bytes: no prefix/name split can represent it.
        val longName = "f".repeat(130)
        File(source, longName).writeText("payload\n")
        val archive = File(Files.createTempDirectory("alpdroid-long-arc").toFile(), "backup.tar.gz")
        archive.outputStream().use { AlpineBackup.backupToStream(source, it) }

        val dest = File(Files.createTempDirectory("alpdroid-long-dst").toFile(), "alpine-rootfs")
        AlpineBackup.restore(archive, dest)

        assertEquals("payload\n", File(dest, longName).readText())
    }

    @Test
    fun aGnuLongNameHeaderIsHonoured() {
        // A tar made by GNU tar of a real rootfs carries long paths in 'L' entries; restore reads
        // any .tar.gz the user picks, so it has to follow them instead of failing or truncating.
        val fullName = "usr/share/" + "g".repeat(140) + "/doc.txt"
        val body = "doc\n".toByteArray()
        val archive = ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(archive).use { gz ->
            val linkName = fullName.toByteArray() + byteArrayOf(0)
            gz.write(rawHeader("longname", 'L', linkName.size.toLong()))
            gz.write(linkName)
            gz.write(ByteArray(((512 - (linkName.size % 512)) % 512)))
            gz.write(rawHeader(fullName.takeLast(100), '0', body.size.toLong()))
            gz.write(body)
            gz.write(ByteArray(((512 - (body.size % 512)) % 512)))
            gz.write(ByteArray(1024))
        }
        val file = File(Files.createTempDirectory("alpdroid-gnu").toFile(), "gnu.tar.gz")
        file.writeBytes(archive.toByteArray())

        val dest = File(Files.createTempDirectory("alpdroid-gnu-dst").toFile(), "alpine-rootfs")
        AlpineBackup.restore(file, dest)

        assertEquals("doc\n", File(dest, fullName).readText())
    }

    /** A 512-byte ustar header, with the standard unsigned checksum filled in. */
    private fun rawHeader(name: String, type: Char, size: Long): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray()
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
        System.arraycopy("0000644".toByteArray(), 0, header, 100, 7)
        System.arraycopy(java.lang.Long.toOctalString(size).padStart(11, '0').toByteArray(), 0, header, 124, 11)
        header[156] = type.code.toByte()
        System.arraycopy("ustar".toByteArray(), 0, header, 257, 5)
        System.arraycopy("00".toByteArray(), 0, header, 263, 2)
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        var sum = 0L
        for (b in header) sum += (b.toInt() and 0xFF)
        System.arraycopy(java.lang.Long.toOctalString(sum).padStart(6, '0').toByteArray(), 0, header, 148, 6)
        header[154] = 0
        header[155] = ' '.code.toByte()
        return header
    }
}
