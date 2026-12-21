package com.alpdroid.app

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * A full copy of the Alpine rootfs, as a plain `.tar.gz` a user can move off-device — cheap
 * insurance before a risky `apk upgrade`, or for carrying a set-up environment to a new device.
 * [AlpineRootfs] only ever needed to *read* a tarball (the one it downloads); this is the writer
 * half, plus the matching reader for restoring one back.
 */
object AlpineBackup {
    fun backupsDir(context: Context): File {
        // App-scoped storage, NOT shared storage: the guest can read/write /sdcard, so
        // backups (and settings exports) kept there could be overwritten or planted by
        // anything in the terminal. Still visible over MTP for copying off-device.
        // getExternalFilesDir() can return null if shared storage is temporarily
        // unavailable (unmounted, being shared over USB, ...) — filesDir always exists.
        return File(context.getExternalFilesDir(null) ?: context.filesDir, "AlpDroidBackups").apply { mkdirs() }
    }

    /** Legacy shared-storage location (pre-move): listed by the restore picker so old
     *  backups aren't orphaned, but never written to anymore. */
    fun legacyBackupsDir(context: Context): File? {
        if (!StorageAccess.isGranted(context)) return null
        return File(StorageAccess.sharedStorageRoot(), "AlpDroidBackups").takeIf { it.isDirectory }
    }

    fun backup(root: File, destTarGz: File, onEntry: (count: Int) -> Unit = {}, isCancelled: () -> Boolean = { false }) {
        // Write to a temp sibling and rename into place: an aborted run (killed app, full
        // disk) used to leave a truncated file at the real path that looked restorable.
        val tmp = File(destTarGz.parentFile, "${destTarGz.name}.part")
        try {
            tmp.outputStream().buffered().use { fileOut ->
                backupToStream(root, fileOut, onEntry, isCancelled)
            }
            if (!tmp.renameTo(destTarGz)) throw IllegalStateException("could not finalize backup")
        } catch (e: Throwable) {
            tmp.delete() // a full disk or a cancel must not leave a multi-GB partial archive behind
            throw e
        }
    }

    /** Stream variant for user-chosen locations (SAF `ACTION_CREATE_DOCUMENT`): the caller
     *  owns the stream (a `ContentResolver` URI, not a `File`), so no temp-file + rename —
     *  a killed process can still leave a partial file behind, same trade-off as any SAF
     *  write. Internal backups via [backup] above keep the atomic rename. */
    fun backupToStream(root: File, out: OutputStream, onEntry: (count: Int) -> Unit = {}, isCancelled: () -> Boolean = { false }) {
        GZIPOutputStream(out.buffered()).use { gz ->
            val writer = UstarWriter(gz)
            addTree(writer, root, root, intArrayOf(0), onEntry, isCancelled)
            writer.finish()
        }
    }

    /** Live secrets that are regenerated at every session start — never copied into a backup that sits
     *  in shared storage: the agent-API token, the LAN opencode-web password, the SSH server's root
     *  password, and AlpBrowser's control token (etc/alpdroid/alpbrowser.env — full control of the
     *  browser, and the token does not rotate by itself). */
    private val NEVER_BACKED_UP = setOf("etc/alpdroid/bridge", "root/.opencode-web.env", "etc/alpdroid/ssh_password", "etc/alpdroid/alpbrowser.env")

    /** The entry's own modification time in seconds: from lstat when it was taken (it does not follow a symlink), else the file's. */
    private fun entryMtime(lstat: StructStat?, file: File): Long {
        val seconds = lstat?.st_mtime ?: (file.lastModified() / 1000)
        return if (seconds > 0) seconds else System.currentTimeMillis() / 1000
    }

    private fun addTree(writer: UstarWriter, base: File, file: File, count: IntArray, onEntry: (Int) -> Unit, isCancelled: () -> Boolean) {
        // Cooperative cancel, checked every 256 entries (not every file — a volatile read
        // per file over 500k files is measurable).
        if (count[0] % 256 == 0 && isCancelled()) throw java.util.concurrent.CancellationException("backup cancelled")
        val relative = if (file == base) "" else file.relativeTo(base).path
        if (relative in NEVER_BACKED_UP) return
        if (relative.isNotEmpty()) {
            // The real permission bits, not a guessed 755/644/755 — a restored ~/.ssh/id_* at 0644
            // instead of its real 0600 gets rejected outright by ssh ("UNPROTECTED PRIVATE KEY
            // FILE"), and setuid/setgid bits or a 0700 home/.ssh directory were silently dropped
            // the same way. Also doubles as the one reliable way to tell a FIFO or socket apart
            // from a regular file before ever trying to read it below.
            val lstat = runCatching { Os.lstat(file.path) }.getOrNull()
            val mode = lstat?.st_mode?.and(0xFFF)
                ?: (if (file.isDirectory) 0b111101101 else if (file.canExecute()) 0b111101101 else 0b110100100)
            when {
                Files.isSymbolicLink(file.toPath()) -> {
                    val target = Os.readlink(file.absolutePath)
                    writer.writeSymlink(relative, target, entryMtime(lstat, file))
                    onEntry(++count[0])
                    return
                }
                file.isDirectory -> writer.writeDirectory(relative, mode, entryMtime(lstat, file))
                // A FIFO (gpg-agent, some daemons drop these in a run/ dir) blocks forever on
                // open/read since nothing else has it open for writing — wedging the single
                // background executor this runs on, so no new tab can even start until the backup
                // is force-killed. A socket throws outright. Neither has meaningful "contents" to
                // preserve as a file entry anyway, so both are simply skipped rather than storing
                // (or hanging trying to read) something a restore couldn't recreate as-is either.
                lstat != null && !OsConstants.S_ISREG(lstat.st_mode) -> return
                else -> writer.writeFile(relative, file, mode)
            }
            onEntry(++count[0])
        }
        if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) {
            // A directory that cannot be listed used to be skipped in silence: the backup finished, the archive was
            // renamed into place, and every file under it was missing from a backup the user had no reason to doubt.
            // Fail instead, naming the directory, so the screen they took the backup on says why and they can fix the
            // permission and run it again. Nothing is left behind: backup() deletes its .part file on any failure.
            val children = file.listFiles()
                ?: throw IllegalStateException("could not read directory ${file.absolutePath} — nothing was backed up from it, so the backup was not written")
            children.forEach { addTree(writer, base, it, count, onEntry, isCancelled) }
        }
    }

    /** Extracts into a sidecar next to [destRoot] and swaps it in only on full success —
     *  a partial restore never touches the live tree (a failed validation previously left
     *  nothing usable behind, since the wipe came first). */
    fun restore(srcTarGz: File, destRoot: File, onEntry: (count: Int) -> Unit = {}, isCancelled: () -> Boolean = { false }) {
        srcTarGz.inputStream().buffered().use { fileIn ->
            restoreFromStream(fileIn, destRoot, onEntry, isCancelled)
        }
    }

    /** Stream variant for user-chosen files (SAF `ACTION_OPEN_DOCUMENT`): reads any
     *  `.tar.gz` the user picks, same validation and tar-bomb caps as [restore]. */
    fun restoreFromStream(src: java.io.InputStream, destRoot: File, onEntry: (count: Int) -> Unit = {}, isCancelled: () -> Boolean = { false }) {
        // Extract into a sidecar, swap only on success: a crafted archive that throws on
        // entry N used to leave the live rootfs already wiped with nothing usable behind.
        val staging = File(destRoot.parentFile, destRoot.name + ".restoring")
        staging.deleteRecursivelyNoFollow()
        staging.mkdirs()
        val root = staging
        var count = 0
        var totalBytes = 0L
        // Compared lexically (Path.normalize(), never touching the filesystem) rather than via
        // File.canonicalPath, which resolves real symlinks on disk — including ones THIS SAME
        // restore already extracted moments earlier from entries earlier in the archive. A crafted
        // archive (this reads any .tar.gz the user picks, not just ones this app wrote) could plant
        // a symlink entry pointing outside destRoot, followed by a file entry whose path runs
        // through that symlink — canonicalPath would legitimately resolve through it and pass the
        // check, since by then the escape really does exist on disk. Pure lexical comparison of the
        // declared name never depends on what's already been written.
        val rootNormalized = root.toPath().normalize()
        val verifiedDirs = mutableSetOf<String>()
        // A path or link target too long for ustar's fixed fields arrives in the data of a
        // preceding extended-header entry, not in the entry's own header.
        var pendingPath: String? = null
        var pendingLink: String? = null
        // Directory times are applied after the whole archive is extracted, deepest first: writing a child updates
        // its parent's mtime, so setting a directory's time as its entry is read would be undone by the next entry.
        val dirTimes = mutableListOf<Pair<File, Long>>()
        // A restore that fails part way through used to leave the half-extracted sidecar behind: on a real rootfs
        // that is hundreds of megabytes of dead files nothing would ever remove, and the only thing that cleaned it
        // up was the next restore's own deleteRecursivelyNoFollow at the top. Drop it as the failure happens; the
        // live tree is untouched either way, and a swap failure below still keeps the finished extraction.
        var extracted = false
        try {
            GZIPInputStream(src.buffered()).use { input ->
                val header = ByteArray(512)
                while (true) {
                    readFully(input, header)
                    if (header.all { it == 0.toByte() }) break
                    val headerName = ustarName(header)
                    val mode = header.readString(100, 8).trimEnd('\u0000', ' ').toIntOrNull(8) ?: 0
                    val type = header[156].toInt().toChar()
                    val headerLink = header.readString(157, 100).trimEnd('\u0000')
                    val size = header.readString(124, 12).trimEnd('\u0000', ' ').toLongOrNull(8) ?: 0L
                    // The entry's own modification time. Archives written before this was honoured carry the backup's
                    // timestamp in every entry, which is what a restore then applies — no worse than before, and every
                    // archive written from now on carries the real times.
                    val mtime = header.readString(136, 12).trimEnd('\u0000', ' ').toLongOrNull(8) ?: 0L
                    // Every entry's header, extended ones included: a damaged or malicious archive used
                    // to extract anyway, because only names, types and sizes were ever read from it.
                    verifyHeaderChecksum(header, headerName)

                    // Extended headers: a path or a symlink target that does not fit the fixed fields
                    // lives in the DATA of an entry just before the real one — POSIX pax ('x', what this
                    // app's own writer emits) or the GNU long-name forms ('L'/'K', what GNU tar writes).
                    // Reading only the fixed fields, as this did, restored such an entry under a
                    // truncated name, or as a symlink pointing at a truncated target, with nothing
                    // anywhere reporting it. 'g' is a pax global header: it carries nothing this needs,
                    // but its data still has to be consumed so the next header stays aligned.
                    if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                        if (++count > MAX_RESTORE_ENTRIES) throw IllegalStateException("archive has more than $MAX_RESTORE_ENTRIES entries")
                        if (size < 0 || size > MAX_EXTENDED_HEADER_BYTES) throw IllegalStateException("unreasonable extended header")
                        totalBytes += size
                        if (totalBytes > MAX_RESTORE_BYTES) throw IllegalStateException("archive extracts more than ${MAX_RESTORE_BYTES / (1024 * 1024)} MB")
                        val data = ByteArray(size.toInt())
                        readFully(input, data)
                        skipPadding(input, size)
                        when (type) {
                            'x' -> parsePaxRecords(data).forEach { (key, value) ->
                                when (key) {
                                    "path" -> pendingPath = value
                                    "linkpath" -> pendingLink = value
                                }
                            }
                            'L' -> pendingPath = String(data, Charsets.UTF_8).trimEnd('\u0000')
                            'K' -> pendingLink = String(data, Charsets.UTF_8).trimEnd('\u0000')
                        }
                        onEntry(count)
                        continue
                    }
                    val name = pendingPath ?: headerName
                    val linkName = pendingLink ?: headerLink
                    pendingPath = null
                    pendingLink = null

                    if (name.isEmpty()) { skipSized(input, size); skipPadding(input, size); continue }
                    // Tar-bomb guard (same threat class as FileOps' zip caps): this reads any
                    // user-picked .tar.gz, and the size field is attacker-controlled.
                    if (++count > MAX_RESTORE_ENTRIES) throw IllegalStateException("archive has more than $MAX_RESTORE_ENTRIES entries")
                    if (count % 256 == 0 && isCancelled()) throw java.util.concurrent.CancellationException("restore cancelled")
                    totalBytes += size
                    if (totalBytes > MAX_RESTORE_BYTES) throw IllegalStateException("archive extracts more than ${MAX_RESTORE_BYTES / (1024 * 1024)} MB")
                    val dest = File(root, name)
                    val destNormalized = dest.toPath().normalize()
                    if (destNormalized != rootNormalized && !destNormalized.startsWith(rootNormalized)) {
                        throw SecurityException("backup entry escapes destination: $name")
                    }
                    // Symlink-planted parents: entry 1 `m -> /sdcard` (absolute targets are
                    // rebased inside, so allowed) followed by file `m/pwn` (lexically inside)
                    // would otherwise write through `m` onto the host filesystem, since the
                    // lexical check never looks at intermediate components. Symlink entries
                    // themselves are included: `m/pwn -> ...` after `m -> /sdcard` would
                    // otherwise create the link on the host filesystem.
                    if ((type == '5' || type == '0' || type == '\u0000' || type == '2') && hasSymlinkParent(destNormalized, rootNormalized, verifiedDirs)) {
                        throw SecurityException("backup entry runs through a symlink: $name")
                    }

                    when (type) {
                        // 0xFFF (not 0b1111111111/0o1777) so setuid/setgid survive a restore too, not
                        // just the sticky bit and permission bits — matching addTree()'s own mask above.
                        '5' -> {
                            // mkdirs() follows a pre-existing symlink at dest (planted by an earlier
                            // entry) — never bless that as a verified clean dir, and never chmod
                            // through it (Os.chmod follows links: it would chmod the host target).
                            if (Files.isSymbolicLink(dest.toPath())) throw SecurityException("backup entry is a directory over a symlink: $name")
                            dest.mkdirs()
                            if (Files.isSymbolicLink(dest.toPath())) throw SecurityException("backup entry is a directory over a symlink: $name")
                            verifiedDirs.add(destNormalized.toString())
                            runCatching { Os.chmod(dest.absolutePath, mode and 0xFFF) }
                            if (mtime > 0) dirTimes += dest to mtime
                        }
                        '0', '\u0000' -> {
                            dest.parentFile?.mkdirs()
                            // Never write through a symlink planted by an earlier entry: delete
                            // first (mirrors the '2' branch) so bytes land at dest itself.
                            // Planted targets are confined in-tree, so this is placement
                            // integrity, not a host escape — still worth closing.
                            if (Files.isSymbolicLink(dest.toPath())) dest.delete()
                            dest.outputStream().use { out -> copySized(input, out, size) }
                            skipPadding(input, size)
                            // Nofollow: dest could have become a symlink between mkdirs and write.
                            if (!Files.isSymbolicLink(dest.toPath())) {
                                runCatching { Os.chmod(dest.absolutePath, mode and 0xFFF) }
                                // The file's own time, so a restored tree keeps the times it was backed up with
                                // (make, git, apk and find -newer all compare them). setLastModified follows a
                                // symlink, hence the same nofollow guard as the chmod above.
                                if (mtime > 0) runCatching { dest.setLastModified(mtime * 1000) }
                            }
                        }
                        '2' -> {
                            // The entry's own path was already checked above, but that says nothing
                            // about where the symlink itself POINTS — a crafted archive could plant a
                            // symlink whose path is safely inside destRoot but whose target is an
                            // absolute path or a "../"-escaping relative one, reaching anywhere else
                            // on the filesystem once something (proot, the file browser) follows it.
                            // An absolute target means absolute *inside the guest rootfs* (that's what
                            // every symlink in a real Alpine install already is — bin/sh -> /bin/busybox
                            // — since proot fakes "/" to be destRoot once the guest is running), not
                            // absolute on the host filesystem. Resolving it against the host's real "/"
                            // made every restore of an actual Alpine backup fail here: none of its
                            // absolute-target symlinks could ever resolve back under destRoot, so this
                            // threw a SecurityException on the very first one, well after destRoot had
                            // already been wiped by the deleteRecursivelyNoFollow() above. Same lexical
                            // (not canonical) comparison as the entry-path check above, for the same
                            // already-extracted-symlink reason.
                            val resolvedTarget = if (linkName.startsWith("/")) File(root, linkName) else File(dest.parentFile, linkName)
                            val resolvedNormalized = resolvedTarget.toPath().normalize()
                            if (resolvedNormalized != rootNormalized && !resolvedNormalized.startsWith(rootNormalized)) {
                                throw SecurityException("backup symlink target escapes destination: $name -> $linkName")
                            }
                            dest.parentFile?.mkdirs()
                            dest.delete()
                            Os.symlink(linkName, dest.absolutePath)
                            // A path that was a verified real dir may now be a link — drop it and
                            // everything beneath it from the cache so later entries re-check.
                            verifiedDirs.removeAll { it == destNormalized.toString() || it.startsWith(destNormalized.toString() + "/") }
                        }
                        else -> throw IllegalStateException("unsupported backup entry type '$type': $name")
                    }
                    onEntry(count)
                }
            }
            extracted = true
        } finally {
            if (!extracted) runCatching { staging.deleteRecursivelyNoFollow() }
        }
        // Directory times last, deepest first, so no later entry can bump them. Symlinks are left alone: Java has no
        // portable way to set a link's own time without following it.
        dirTimes.sortedByDescending { it.first.path.length }.forEach { (dir, seconds) ->
            runCatching { dir.setLastModified(seconds * 1000) }
        }
        // Atomic-ish swap: same filesystem, so rename is instant. Only reached when every
        // entry extracted cleanly — a failure above leaves the live tree untouched. The live
        // tree is moved aside to .old first (not deleted): if the swap-in rename then fails,
        // .old is moved back, so a failed swap never leaves no usable system at all. .old is
        // deleted only once the new tree is in place.
        val oldRoot = File(destRoot.parentFile, destRoot.name + ".old")
        val hadLiveRoot = destRoot.exists()
        if (hadLiveRoot) {
            oldRoot.deleteRecursivelyNoFollow()
            if (!destRoot.renameTo(oldRoot)) throw IllegalStateException("could not move current system aside")
        }
        if (!staging.renameTo(destRoot)) {
            if (hadLiveRoot) runCatching { oldRoot.renameTo(destRoot) }
            throw IllegalStateException("could not swap in restored system")
        }
        if (hadLiveRoot) oldRoot.deleteRecursivelyNoFollow()
    }

    /** Tar-bomb caps for [restore] — mirrors FileOps' zip caps, sized for a whole rootfs. */
    private const val MAX_RESTORE_ENTRIES = 500_000
    private const val MAX_RESTORE_BYTES = 8L * 1024 * 1024 * 1024

    /** A pax/GNU extended header holds one path or link target; anything near this is not one. */
    private const val MAX_EXTENDED_HEADER_BYTES = 1L * 1024 * 1024

    /**
     * Checks a 512-byte ustar header against the checksum stored in it, accepting both conventions
     * found in the wild: the unsigned byte sum POSIX specifies (what this app's own writer produces)
     * and the signed-byte sum older writers used, where a byte >= 0x80 counts as negative. A header
     * that matches neither is corrupt, and the archive is refused rather than extracted.
     */
    private fun verifyHeaderChecksum(header: ByteArray, name: String) {
        val stored = String(header, 148, 8, Charsets.US_ASCII).trim('\u0000', ' ').toLongOrNull(8)
            ?: throw IllegalStateException("backup header has no readable checksum: $name")
        var unsigned = 0L
        var signed = 0L
        for (i in header.indices) {
            if (i in 148..155) {
                unsigned += ' '.code
                signed += ' '.code
            } else {
                unsigned += header[i].toInt() and 0xFF
                signed += header[i].toInt() // sign-extended: what the old convention summed
            }
        }
        if (stored != unsigned && stored != signed) {
            throw IllegalStateException("backup header checksum mismatch: $name")
        }
    }

    /**
     * The records of a pax extended header, each written as `"<length> <key>=<value>\n"` where
     * `<length>` counts its own digits, the space and the newline. Unknown keys are kept; the
     * caller only reads the two it understands.
     */
    /** Parses a pax extended header's data ("<len> <key>=<value>\n" records). Shared with [AlpineRootfs]'s reader. */
    internal fun parsePaxRecords(data: ByteArray): Map<String, String> {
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

    /**
     * True when any component of [path] below [root] is a symlink (NOFOLLOW — what is
     * actually on disk right now, not where links resolve). [verified] caches directories
     * already proven link-free; creating a symlink evicts it and its subtree (see
     * restore()), so hitting the cache is proof the whole chain above is still clean.
     */
    private fun hasSymlinkParent(path: java.nio.file.Path, root: java.nio.file.Path, verified: MutableSet<String>): Boolean {
        var dir = path.parent
        while (dir != null && dir != root && dir.startsWith(root)) {
            val key = dir.toString()
            // Verified dir: proven link-free, and symlink creation evicts its subtree —
            // nothing above it can have changed without evicting this entry. Safe to stop.
            if (key in verified) return false
            if (java.nio.file.Files.isSymbolicLink(dir)) return true
            dir = dir.parent
        }
        // Mark the whole chain clean so later files beneath these dirs skip re-statting.
        var mark: java.nio.file.Path? = path.parent
        while (mark != null && mark != root && mark.startsWith(root)) {
            verified.add(mark.toString())
            mark = mark.parent
        }
        return false
    }

    private fun ustarName(header: ByteArray): String {
        val prefix = header.readString(345, 155).trimEnd('\u0000')
        val name = header.readString(0, 100).trimEnd('\u0000')
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    private fun readFully(input: java.io.InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n == -1) throw java.io.EOFException("truncated backup archive")
            off += n
        }
    }

    private fun copySized(input: java.io.InputStream, out: OutputStream, size: Long) {
        val buf = ByteArray(32 * 1024)
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n == -1) throw java.io.EOFException("truncated backup entry")
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    /** Discards `size` data bytes (for entries with no usable name — skipPadding alone only
     *  skips the alignment bytes, which mis-framed every later entry). */
    private fun skipSized(input: java.io.InputStream, size: Long) {
        val buf = ByteArray(32 * 1024)
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n == -1) throw java.io.EOFException("truncated backup entry")
            remaining -= n
        }
    }

    private fun skipPadding(input: java.io.InputStream, size: Long) {
        var remaining = ((512 - (size % 512)) % 512).toInt()
        val buf = ByteArray(512)
        while (remaining > 0) {
            val n = input.read(buf, 0, remaining)
            if (n == -1) throw java.io.EOFException("truncated backup padding")
            remaining -= n
        }
    }

    private fun ByteArray.readString(offset: Int, length: Int): String {
        var end = offset
        while (end < offset + length && this[end] != 0.toByte()) end++
        return String(this, offset, end - offset, Charsets.UTF_8)
    }

    /** Minimal POSIX ustar writer: directories, regular files, symlinks, plus a pax extended
     *  header for the rare entry whose path or link target does not fit ustar's fixed fields.
     *  Everything it writes is read back by [restore] above; [AlpineRootfs]'s own reader only
     *  ever reads Alpine's tarball, which is plain ustar. */
    internal class UstarWriter(private val out: OutputStream) {
        fun writeDirectory(name: String, mode: Int = 0b111101101, mtime: Long = nowSeconds()) = writeHeader(name, '5', 0, mode, "", mtime)

        fun writeFile(name: String, file: File, mode: Int) {
            val size = file.length()
            writeHeader(name, '0', size, mode, "", mtimeSeconds(file.lastModified()))
            file.inputStream().use { input ->
                // Bounded to exactly the size already committed to the header above, not "until
                // EOF" — a session is very likely still live while a backup runs, and a file that
                // grows between the length() call and this read (a shell history file, a log) used
                // to write more bytes than the header declared, mis-framing every single entry that
                // followed it for the rest of the archive. A file that *shrank* instead is zero-
                // padded out to the declared size so the framing still holds.
                val buf = ByteArray(32 * 1024)
                var copied = 0L
                while (copied < size) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), size - copied).toInt())
                    if (n == -1) break
                    out.write(buf, 0, n)
                    copied += n
                }
                // Padded in chunks: a single ByteArray((size - copied).toInt()) allocation
                // wraps negative past 2GB (Long→Int narrowing) and OOMs even below that.
                var pad = size - copied
                val zeros = ByteArray(32 * 1024)
                while (pad > 0) {
                    val n = minOf(zeros.size.toLong(), pad).toInt()
                    out.write(zeros, 0, n)
                    pad -= n
                }
                padTo512(size)
            }
        }

        fun writeSymlink(name: String, target: String, mtime: Long = nowSeconds()) = writeHeader(name, '2', 0, 0b111111111, target, mtime)

        fun finish() {
            val zeros = ByteArray(1024) // two zero blocks mark end-of-archive
            out.write(zeros)
        }

        private fun padTo512(size: Long) {
            val pad = ((512 - (size % 512)) % 512).toInt()
            if (pad > 0) out.write(ByteArray(pad))
        }

        private fun writeHeader(name: String, type: Char, size: Long, mode: Int, linkName: String, mtime: Long) {
            // ustar's fields are fixed-width: 100 bytes for a name, 100 for a symlink target, and a
            // prefix(155)+name(100) split that only reaches 256 in total. Anything that does not fit
            // goes into a POSIX pax extended header written just before this entry. The old behaviour
            // truncated the field instead, which silently produced an archive that restored a file
            // under a wrong (shorter) name, or a symlink pointing at a truncated path — nothing in
            // the archive, and nothing in restore, ever reported it. Names over 100 bytes but under
            // 256 still split across prefix+name, as before, so those archives stay readable by a
            // plain ustar reader.
            var prefix = ""
            var shortName = name
            var shortLink = linkName
            var paxPath: String? = null
            var paxLink: String? = null
            if (utf8Length(name) > 100) {
                val split = splitName(name)
                if (split == null) {
                    paxPath = name
                } else {
                    prefix = split.first
                    shortName = split.second
                }
            }
            if (utf8Length(linkName) > 100) {
                paxLink = linkName
                shortLink = ""
            }
            if (paxPath != null || paxLink != null) writePaxHeader(name, paxPath, paxLink)
            writeRawHeader(prefix, truncateUtf8(shortName, 100), type, size, mode, truncateUtf8(shortLink, 100), mtime)
        }

        private fun writeRawHeader(prefix: String, shortName: String, type: Char, size: Long, mode: Int, linkName: String, mtime: Long) {
            val header = ByteArray(512)
            writeString(header, 0, 100, shortName)
            writeOctal(header, 100, 8, mode.toLong())
            writeOctal(header, 108, 8, 0) // uid
            writeOctal(header, 116, 8, 0) // gid
            writeOctal(header, 124, 12, size)
            // Each entry's own modification time, not the moment the backup ran: the field used to be
            // System.currentTimeMillis(), so every file in every backup carried the backup's timestamp. Nothing
            // in this app reads it back, so nobody noticed — but a restored rootfs then says every file was
            // written at the same instant, which misleads anything that compares times (make, git, apk, find
            // -newer), and the real times are gone for good once the tree is replaced.
            writeOctal(header, 136, 12, mtime)
            for (i in 148 until 156) header[i] = ' '.code.toByte() // chksum placeholder
            header[156] = type.code.toByte()
            writeString(header, 157, 100, linkName)
            writeString(header, 257, 6, "ustar")
            writeString(header, 263, 2, "00")
            writeString(header, 345, 155, prefix)

            var checksum = 0
            for (b in header) checksum += (b.toInt() and 0xFF)
            // Standard ustar checksum field: six octal digits, then NUL, then a space. This used to
            // go through writeOctal(.., 8, ..), which pads to seven digits and puts its NUL one byte
            // further along — so the header[154] = 0 below overwrote the last *significant* digit
            // rather than a leading pad, and every archive carried a checksum a standard tar reader
            // rejects (restore only reads sizes and names, so it never noticed). Caught by
            // AlpineBackupTarTest, which verifies the field against the header bytes.
            writeString(header, 148, 6, java.lang.Long.toOctalString(checksum.toLong()).padStart(6, '0'))
            header[154] = 0
            header[155] = ' '.code.toByte()

            out.write(header)
        }

        /** Splits [name] across ustar's prefix(155)+name(100) fields, or null when it cannot be represented. */
        private fun splitName(name: String): Pair<String, String>? {
            // Byte offsets, not char offsets: the fields are byte-sized, and a name of 60 Arabic
            // characters is 120 bytes. The old char-based split wrote 100 bytes of it anyway,
            // cutting a multi-byte character in half and producing a name nothing could match.
            val bytes = name.toByteArray(Charsets.UTF_8)
            if (bytes.size <= 100) return "" to name
            // A valid split needs a slash with at most 155 bytes before it and at most 100 after,
            // so a name longer than 256 bytes has no valid split at all.
            val earliest = (bytes.size - 101).coerceAtLeast(0)
            val latest = minOf(155, bytes.size - 2)
            if (latest < earliest) return null
            var slash = -1
            for (i in latest downTo earliest) {
                if (bytes[i] == '/'.code.toByte()) { slash = i; break }
            }
            if (slash < 0) return null
            return String(bytes, 0, slash, Charsets.UTF_8) to String(bytes, slash + 1, bytes.size - slash - 1, Charsets.UTF_8)
        }

        /**
         * A POSIX pax extended header ("typeflag x") carrying the full path and/or link target for
         * the entry that follows it, for the cases ustar's fixed fields cannot hold.
         */
        private fun writePaxHeader(entryName: String, path: String?, linkPath: String?) {
            val records = StringBuilder()
            if (path != null) records.append(paxRecord("path", path))
            if (linkPath != null) records.append(paxRecord("linkpath", linkPath))
            val data = records.toString().toByteArray(Charsets.UTF_8)
            val base = entryName.substringAfterLast('/')
            val paxName = "PaxHeaders.0/" + truncateUtf8(base, 80).ifEmpty { "entry" }
            writeRawHeader("", paxName, 'x', data.size.toLong(), 0b110100100, "", nowSeconds())
            out.write(data)
            padTo512(data.size.toLong())
        }

        /** One pax record: `"<length> <key>=<value>\n"`, where <length> counts its own digits. */
        private fun paxRecord(key: String, value: String): String {
            val body = " $key=$value\n".toByteArray(Charsets.UTF_8)
            var length = body.size + 2
            while (true) {
                val total = length.toString().length + body.size
                if (total == length) break
                length = total
            }
            return length.toString() + String(body, Charsets.UTF_8)
        }

        private fun utf8Length(value: String): Int = value.toByteArray(Charsets.UTF_8).size

        /** [value] cut to at most [maxBytes] bytes without splitting a multi-byte character. */
        private fun truncateUtf8(value: String, maxBytes: Int): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            if (bytes.size <= maxBytes) return value
            var end = maxBytes
            while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
            return String(bytes, 0, end, Charsets.UTF_8)
        }

        private fun writeString(buf: ByteArray, offset: Int, maxLen: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val len = minOf(bytes.size, maxLen)
            System.arraycopy(bytes, 0, buf, offset, len)
        }

        private fun nowSeconds(): Long = System.currentTimeMillis() / 1000

        /** [millis] in whole seconds, never negative, and never 0 (a 0 mtime field reads as "unset"). */
        private fun mtimeSeconds(millis: Long): Long = if (millis > 0) millis / 1000 else nowSeconds()

        private fun writeOctal(buf: ByteArray, offset: Int, length: Int, value: Long) {
            val octal = java.lang.Long.toOctalString(value)
            val padded = octal.padStart(length - 1, '0')
            writeString(buf, offset, length - 1, padded)
            buf[offset + length - 1] = 0
        }
    }
}
