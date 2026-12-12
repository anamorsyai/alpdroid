package com.alpdroid.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Point-in-time snapshots of the Alpine rootfs: the rollback half of a risky change (`apk upgrade`,
 * a large install, a config file someone is about to edit). A snapshot is an [AlpineBackup] archive
 * with a timestamped name, so creating and restoring one reuses the tar writer and reader the
 * manual backup already ships, including its extract-to-a-sidecar-then-swap restore.
 */
object AlpineSnapshots {
    data class Snapshot(val file: File, val bytes: Long, val createdAt: Long)

    private const val PREFIX = "snapshot-"
    private const val SUFFIX = ".tar.gz"

    /** Kept inside the app folder, not shared storage: the guest can write /sdcard, so a rollback
     *  point parked there could be overwritten or planted by anything running in the terminal. */
    fun dir(context: Context): File = File(context.filesDir, "alpine-snapshots").apply { mkdirs() }

    fun create(root: File, destDir: File, stamp: String = stamp(), onEntry: (count: Int) -> Unit = {}): Snapshot {
        destDir.mkdirs()
        val dest = freeFile(destDir, stamp)
        AlpineBackup.backup(root, dest, onEntry)
        return Snapshot(dest, dest.length(), dest.lastModified())
    }

    /**
     * Where a snapshot stamped [stamp] goes: `snapshot-<stamp>.tar.gz`, or the first free `-2`, `-3`… name after it.
     *
     * The name carries whole seconds, so two snapshots taken in the same second used to land on the same file and the
     * second one silently replaced the first — the rollback point someone thought they had was gone, with a single
     * entry in the list to show for it. Creating one snapshot right after another (a risky change taken back to back,
     * or a snapshot taken while a previous one is still finishing) is enough to hit it.
     */
    internal fun freeFile(destDir: File, stamp: String): File {
        val first = File(destDir, "$PREFIX$stamp$SUFFIX")
        if (!first.exists()) return first
        var n = 2
        while (true) {
            val next = File(destDir, "$PREFIX$stamp-$n$SUFFIX")
            if (!next.exists()) return next
            n++
        }
    }

    /** Newest first — the one someone is most likely to want back after a mistake. */
    fun list(destDir: File): List<Snapshot> =
        destDir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }
            ?.map { Snapshot(it, it.length(), it.lastModified()) }
            ?.sortedByDescending { it.createdAt }
            ?: emptyList()

    /**
     * Replaces the live rootfs with the snapshot's contents. [AlpineBackup.restore] extracts into a
     * sidecar and swaps it in only on success, so a damaged snapshot leaves the current install
     * alone. Callers stop the terminal first: a shell still writing while the tree is swapped would
     * end up half from each side.
     */
    fun restore(context: Context, snapshot: File, root: File, label: String, onEntry: (count: Int) -> Unit = {}) {
        if (!snapshot.isFile) throw IllegalArgumentException("no such snapshot: ${snapshot.name}")
        AlpineBackup.restore(snapshot, root, onEntry)
        AlpineRootfs.markReady(context, label)
    }

    fun delete(snapshot: File): Boolean = snapshot.delete()

    /** Keeps the newest [keep], so a snapshot before every risky command can't fill the device. */
    fun prune(destDir: File, keep: Int = 5) {
        list(destDir).drop(keep).forEach { it.file.delete() }
    }

    fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
}
