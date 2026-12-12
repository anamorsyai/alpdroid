package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The writer half of session recording, with no Android dependency: header shape, frame escaping,
 * the elapsed clock, and UTF-8 characters split across two reads.
 */
class TerminalRecorderTest {
    /** Elapsed time is measured from the moment the recording opened, so the clock starts there. */
    private var clock = 1_700_000_000_000L

    private fun newFile(): File = File(Files.createTempDirectory("cast").toFile(), "t.cast")

    @Test
    fun `header is asciicast v2 with the session size`() {
        assertEquals(
            "{\"version\":2,\"width\":120,\"height\":40,\"timestamp\":1700000000}\n",
            TerminalRecorder.header(120, 40, 1_700_000_000_000L),
        )
    }

    @Test
    fun `frames carry elapsed seconds and escape control characters`() {
        assertEquals("[0.000000,\"o\",\"hi\"]\n", TerminalRecorder.frame(0, "hi"))
        val expected = "[1.500000,\"o\",\"a\\u000d\\u000ab\\u001b[1m\\\"q\\\"\"]\n"
        assertEquals(expected, TerminalRecorder.frame(1500, "a\r\nb\u001b[1m\"q\""))
    }

    @Test
    fun `recording writes a header then one frame per chunk`() {
        val file = newFile()
        val rec = TerminalRecorder.open(file, 100, 30, startedAtMs = clock) { clock }
        val first = "hello\n".toByteArray()
        rec.output(first, first.size)
        clock += 250
        val second = "world\n".toByteArray()
        rec.output(second, second.size)
        rec.close()

        val lines = file.readLines().filter { it.isNotBlank() }
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("{\"version\":2,\"width\":100,\"height\":30"))
        assertEquals("[0.000000,\"o\",\"hello\\u000a\"]", lines[1])
        assertEquals("[0.250000,\"o\",\"world\\u000a\"]", lines[2])
    }

    @Test
    fun `a multi-byte character split across two reads is written whole`() {
        val file = newFile()
        val rec = TerminalRecorder.open(file, 80, 24, startedAtMs = clock) { clock }
        val bytes = "é".toByteArray(Charsets.UTF_8) // two bytes
        rec.output(byteArrayOf(bytes[0]), 1)
        rec.output(byteArrayOf(bytes[1]), 1)
        rec.close()

        val lines = file.readLines().filter { it.isNotBlank() }
        assertEquals(2, lines.size)
        assertEquals("[0.000000,\"o\",\"é\"]", lines[1])
    }

    @Test
    fun `completeUtf8Prefix leaves an unfinished sequence out`() {
        assertEquals(3, TerminalRecorder.completeUtf8Prefix("abc".toByteArray()))
        val split = "aé".toByteArray(Charsets.UTF_8)
        assertEquals(1, TerminalRecorder.completeUtf8Prefix(split.copyOfRange(0, 2)))
        assertEquals(3, TerminalRecorder.completeUtf8Prefix(split))
    }
}
