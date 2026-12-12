package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Round-trip coverage for the hand-written ustar writer behind every rootfs backup: the archive it
 * produces is parsed back here with an independent, deliberately literal ustar reader, so a header
 * field, checksum or name split that drifts can't slip through unnoticed. (The restore path in
 * AlpineBackup is what reads these archives on a real device; this covers the half that has no
 * device dependency at all.)
 */
class AlpineBackupTarTest {
    private class Entry(
        val name: String,
        val type: Char,
        val size: Long,
        val mode: Int,
        val linkName: String,
        val data: ByteArray,
        val mtime: Long,
    )

    /** Minimal ustar reader: 512-byte headers, octal fields, prefix+name join, checksum verified. */
    private fun parse(archive: ByteArray): List<Entry> {
        val entries = mutableListOf<Entry>()
        var off = 0
        var zeroBlocks = 0
        while (off + 512 <= archive.size) {
            val header = archive.copyOfRange(off, off + 512)
            if (header.all { it == 0.toByte() }) {
                zeroBlocks++
                off += 512
                if (zeroBlocks == 2) break
                continue
            }
            zeroBlocks = 0
            // Checksum: every byte summed with the checksum field read as spaces.
            var sum = 0
            for (i in header.indices) {
                val b = if (i in 148..155) ' '.code else header[i].toInt() and 0xFF
                sum += b
            }
            assertEquals("checksum field must match the header bytes", sum, octal(header, 148, 8).toInt())
            assertEquals("ustar magic", "ustar", string(header, 257, 6))

            val name = string(header, 0, 100)
            val prefix = string(header, 345, 155)
            val fullName = if (prefix.isEmpty()) name else "$prefix/$name"
            val size = octal(header, 124, 12)
            val type = header[156].toInt().toChar()
            val linkName = string(header, 157, 100)
            off += 512
            val data = archive.copyOfRange(off, off + size.toInt())
            off += size.toInt()
            val pad = ((512 - (size % 512)) % 512).toInt()
            off += pad
            entries += Entry(fullName, type, size, octal(header, 100, 8).toInt(), linkName, data, octal(header, 136, 12))
        }
        assertEquals("archive must end with two zero blocks", 2, zeroBlocks)
        return entries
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

    @Test fun directoryFileAndSymlinkRoundTrip() {
        val file = File.createTempFile("alpdroid-tar", ".txt").apply {
            writeText("hello from the guest\n")
            deleteOnExit()
        }
        val entries = write { w ->
            w.writeDirectory("etc")
            w.writeFile("etc/motd", file, 0b110100100)
            w.writeSymlink("etc/link", "/etc/motd")
        }
        assertEquals(3, entries.size)

        assertEquals("etc", entries[0].name)
        assertEquals('5', entries[0].type)

        assertEquals("etc/motd", entries[1].name)
        assertEquals('0', entries[1].type)
        assertEquals(file.length(), entries[1].size)
        assertEquals(0b110100100, entries[1].mode)
        assertEquals("hello from the guest\n", String(entries[1].data, Charsets.UTF_8))

        assertEquals("etc/link", entries[2].name)
        assertEquals('2', entries[2].type)
        assertEquals("/etc/motd", entries[2].linkName)
    }

    @Test fun longPathsSplitAcrossPrefixAndName() {
        val deep = "usr/lib/node_modules/some-package/" + "nested-directory-name/".repeat(3) + "index.js"
        assertTrue("test path must be longer than one ustar name field", deep.length > 100)
        val file = File.createTempFile("alpdroid-tar-long", ".js").apply {
            writeText("console.log(1)\n")
            deleteOnExit()
        }
        val entries = write { w -> w.writeFile(deep, file, 0b110100100) }
        assertEquals(deep, entries[0].name)
    }

    @Test fun eachEntryCarriesItsOwnModificationTime() {
        val file = File.createTempFile("alpdroid-tar-mtime", ".txt").apply {
            writeText("timed\n")
            deleteOnExit()
        }
        // A fixed, whole-second time in the past: the header field must be this file's own time, not the
        // moment the archive was written (which is what it used to be, for every entry alike).
        val stamp = 1_600_000_000L
        assertTrue(file.setLastModified(stamp * 1000))
        val dir = File.createTempFile("alpdroid-tar-mtime-dir", "").apply { delete(); mkdirs(); deleteOnExit() }
        assertTrue(dir.setLastModified((stamp + 60) * 1000))

        val entries = write { w ->
            w.writeFile("timed", file, 0b110100100)
            w.writeDirectory("timed-dir", 0b111101101, stamp + 60)
        }

        assertEquals("a file entry carries the file's own mtime", stamp, entries[0].mtime)
        assertEquals("a directory entry carries the directory's own mtime", stamp + 60, entries[1].mtime)
        assertTrue("the two entries must not share one timestamp", entries[0].mtime != entries[1].mtime)
    }

    @Test fun emptyFileStillFramesTheNextEntry() {
        val empty = File.createTempFile("alpdroid-tar-empty", ".txt").apply {
            writeText("")
            deleteOnExit()
        }
        val entries = write { w ->
            w.writeFile("empty", empty, 0b110100100)
            w.writeDirectory("after")
        }
        assertEquals(2, entries.size)
        assertEquals(0L, entries[0].size)
        assertEquals("after", entries[1].name)
    }
}
