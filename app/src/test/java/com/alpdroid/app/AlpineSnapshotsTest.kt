package com.alpdroid.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Snapshot coverage with no Android dependency: a real tree goes through the production tar writer,
 * the live tree is then changed the way a bad upgrade changes it, and the snapshot is restored over
 * it. (The Context-taking [AlpineSnapshots.restore] only adds the ready marker on top of the tar
 * half exercised here.)
 */
class AlpineSnapshotsTest {
    private fun tempDir(): File = Files.createTempDirectory("alp-snap").toFile()

    private fun write(file: File, text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }

    @Test
    fun `create then list sees the snapshot`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")

        val snap = AlpineSnapshots.create(root, dir, stamp = "20260101-000000")

        assertTrue(snap.file.isFile)
        assertEquals("snapshot-20260101-000000.tar.gz", snap.file.name)
        assertTrue(snap.bytes > 0)
        val listed = AlpineSnapshots.list(dir)
        assertEquals(1, listed.size)
        assertEquals(snap.file.name, listed.first().file.name)
    }

    @Test
    fun `restore puts the old contents back and drops files added since`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")
        write(File(root, "etc/motd"), "welcome\n")
        val snap = AlpineSnapshots.create(root, dir, stamp = "20260101-000001")

        write(File(root, "etc/hostname"), "broken\n")
        File(root, "etc/motd").delete()
        write(File(root, "etc/new-file"), "junk\n")

        AlpineBackup.restore(snap.file, root)

        assertEquals("alpine\n", File(root, "etc/hostname").readText())
        assertEquals("welcome\n", File(root, "etc/motd").readText())
        assertFalse(File(root, "etc/new-file").exists())
    }

    @Test
    fun `two snapshots in the same second do not overwrite each other`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")

        val a = AlpineSnapshots.create(root, dir, stamp = "20260101-000000")
        write(File(root, "etc/hostname"), "changed\n")
        val b = AlpineSnapshots.create(root, dir, stamp = "20260101-000000")

        assertNotEquals(a.file, b.file)
        assertEquals("snapshot-20260101-000000.tar.gz", a.file.name)
        assertEquals("snapshot-20260101-000000-2.tar.gz", b.file.name)
        assertEquals(2, AlpineSnapshots.list(dir).size)
        // The first snapshot is still the first tree, not a copy of the second: it can still be rolled back to.
        write(File(root, "etc/hostname"), "broken\n")
        AlpineBackup.restore(a.file, root)
        assertEquals("alpine\n", File(root, "etc/hostname").readText())
    }

    @Test
    fun `restore keeps each entry's own modification time`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")
        val fileTime = 1_600_000_000L
        val dirTime = 1_600_000_100L
        assertTrue(File(root, "etc/hostname").setLastModified(fileTime * 1000))
        assertTrue(File(root, "etc").setLastModified(dirTime * 1000))

        val snap = AlpineSnapshots.create(root, dir, stamp = "20260101-000020")

        // A later change rewrites the file, the way a bad upgrade would.
        write(File(root, "etc/hostname"), "broken\n")
        assertTrue(File(root, "etc/hostname").setLastModified(1_700_000_000L * 1000))

        AlpineBackup.restore(snap.file, root)

        assertEquals(fileTime, File(root, "etc/hostname").lastModified() / 1000)
        assertEquals(
            "a directory's own time must survive too, not be bumped by the files restored into it",
            dirTime,
            File(root, "etc").lastModified() / 1000,
        )
    }

    @Test
    fun `a restore that fails part way leaves no staging directory behind`() {
        val root = tempDir().resolve("rootfs")
        write(File(root, "etc/hostname"), "alpine\n")
        // An archive whose second entry escapes the destination: the restore throws after the first one is written,
        // which used to leave the half-extracted rootfs.restoring sidecar sitting there for good.
        val bad = File(tempDir(), "bad.tar.gz")
        bad.outputStream().buffered().use { out ->
            java.util.zip.GZIPOutputStream(out).use { gz ->
                val w = AlpineBackup.UstarWriter(gz)
                w.writeDirectory("etc")
                w.writeFile("../../escape.txt", File(root, "etc/hostname"), 0b110100100)
                w.finish()
            }
        }
        val staging = File(root.parentFile, root.name + ".restoring")

        assertTrue("the restore must fail on an entry that escapes the destination", runCatching { AlpineBackup.restore(bad, root) }.isFailure)

        assertFalse("the half-extracted staging tree must not be left behind", staging.exists())
        assertEquals("the live tree must be untouched", "alpine\n", File(root, "etc/hostname").readText())
    }

    @Test
    fun `list is newest first and prune keeps the newest`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")
        listOf("20260101-000001", "20260101-000002", "20260101-000003").forEach { stamp ->
            val f = AlpineSnapshots.create(root, dir, stamp = stamp).file
            // Directory order and mtime resolution can't be trusted on every filesystem, so pin them.
            f.setLastModified(stamp.substringAfter('-').toLong())
        }

        val listed = AlpineSnapshots.list(dir)
        assertEquals(3, listed.size)
        assertEquals("snapshot-20260101-000003.tar.gz", listed.first().file.name)

        AlpineSnapshots.prune(dir, keep = 2)
        val left = AlpineSnapshots.list(dir).map { it.file.name }
        assertEquals(2, left.size)
        assertTrue(left.contains("snapshot-20260101-000003.tar.gz"))
        assertTrue(left.contains("snapshot-20260101-000002.tar.gz"))
    }

    @Test
    fun `list on a directory that does not exist is empty`() {
        assertTrue(AlpineSnapshots.list(tempDir().resolve("never-created")).isEmpty())
    }

    @Test
    fun `delete removes one snapshot and leaves the rest`() {
        val root = tempDir().resolve("rootfs")
        val dir = tempDir().resolve("snapshots")
        write(File(root, "etc/hostname"), "alpine\n")
        val a = AlpineSnapshots.create(root, dir, stamp = "20260101-000010")
        val b = AlpineSnapshots.create(root, dir, stamp = "20260101-000011")

        assertTrue(AlpineSnapshots.delete(a.file))

        assertFalse(a.file.exists())
        assertTrue(b.file.exists())
        assertEquals(1, AlpineSnapshots.list(dir).size)
    }
}
