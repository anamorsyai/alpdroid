package com.alpdroid.app

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.util.Locale

/**
 * Records one terminal session as an asciicast v2 file — the format `asciinema play`/`asciinema cat`
 * read — so a session that went wrong can be replayed or handed over as evidence instead of
 * described from memory. The file is plain text: a JSON header line, then one
 * `[elapsed, "o", "data"]` line per output chunk.
 *
 * Width/height are the session's at the moment recording starts; a resize mid-recording is not
 * re-announced (asciicast v2 has a resize event, but a replay that keeps the starting size is
 * still correct output, just laid out at the old width).
 */
class TerminalRecorder private constructor(
    private val out: OutputStream,
    private val startedAtMs: Long,
    private val now: () -> Long,
) {
    private var closed = false

    /** Trailing bytes of a UTF-8 sequence split across two reads, held until the rest arrives. */
    private var carry = ByteArray(0)

    /** Called from the pty reader thread with each chunk exactly as the emulator received it. */
    @Synchronized
    fun output(buf: ByteArray, len: Int) {
        if (closed || len <= 0) return
        val bytes = ByteArray(carry.size + len)
        carry.copyInto(bytes)
        buf.copyInto(bytes, carry.size, 0, len)
        val complete = completeUtf8Prefix(bytes)
        carry = if (complete < bytes.size) bytes.copyOfRange(complete, bytes.size) else ByteArray(0)
        if (complete == 0) return
        runCatching {
            out.write(frame(now() - startedAtMs, String(bytes, 0, complete, Charsets.UTF_8)).toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        // A partial multi-byte sequence at the very end is dropped rather than written as U+FFFD:
        // it is a truncated character, not something the user saw.
        runCatching { out.flush(); out.close() }
    }

    companion object {
        /** Recordings go in app-scoped external storage so they can be pulled off the phone over
         *  USB/MTP the way backups are; filesDir is the fallback when shared storage is unmounted. */
        fun dir(context: Context): File =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "AlpDroidRecordings").apply { mkdirs() }

        fun open(
            file: File,
            cols: Int,
            rows: Int,
            startedAtMs: Long = System.currentTimeMillis(),
            now: () -> Long = { System.currentTimeMillis() },
        ): TerminalRecorder {
            val out = file.outputStream().buffered()
            out.write(header(cols, rows, startedAtMs).toByteArray(Charsets.UTF_8))
            out.flush()
            return TerminalRecorder(out, startedAtMs, now)
        }

        fun header(cols: Int, rows: Int, startedAtMs: Long): String =
            """{"version":2,"width":${cols.coerceAtLeast(1)},"height":${rows.coerceAtLeast(1)},"timestamp":${startedAtMs / 1000}}""" + "\n"

        fun frame(elapsedMs: Long, text: String): String =
            "[" + String.format(Locale.US, "%.6f", elapsedMs.coerceAtLeast(0) / 1000.0) + ",\"o\"," + quote(text) + "]\n"

        /** JSON string escaping: quotes, backslashes, and every control character (a terminal
         *  stream is full of them) as \uXXXX, so each frame stays on one line. */
        fun quote(text: String): String {
            val sb = StringBuilder(text.length + 2)
            sb.append('"')
            for (c in text) {
                when {
                    c == '"' -> sb.append("\\\"")
                    c == '\\' -> sb.append("\\\\")
                    c < ' ' -> sb.append(String.format(Locale.US, "\\u%04x", c.code))
                    else -> sb.append(c)
                }
            }
            sb.append('"')
            return sb.toString()
        }

        /** Length of [bytes] that ends on a UTF-8 character boundary (the rest is a partial char). */
        fun completeUtf8Prefix(bytes: ByteArray): Int {
            var i = bytes.size - 1
            var back = 0
            while (i >= 0 && back < 4) {
                val b = bytes[i].toInt() and 0xFF
                if (b and 0xC0 == 0x80) { i--; back++; continue }
                val need = when {
                    b and 0x80 == 0 -> 1
                    b and 0xE0 == 0xC0 -> 2
                    b and 0xF0 == 0xE0 -> 3
                    b and 0xF8 == 0xF0 -> 4
                    else -> 1
                }
                return if (bytes.size - i < need) i else bytes.size
            }
            return bytes.size
        }
    }
}
