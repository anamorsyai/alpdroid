package com.alpdroid.app

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.alpdroid.app.files.FileOps
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Settings -> Backup & Storage, moved out of MainActivity as part of splitting its settings UI into one file per
 * category. The seam is the category list's own `build*Category(panel)` shape; the Activity members
 * this needs are `internal` for that reason.
 */
internal fun MainActivity.buildBackupCategory(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it (an extension function has no
    // `this@MainActivity` label, and inside `apply { }` `this` is the widget).
    val activity = this
        // Refresh paths (snapshot taken/deleted/restore failed) call this directly on the same
        // panel; without clearing, the whole screen was appended again each time.
        panel.removeAllViews()
        panel.addView(sectionLabel("Backup"))
        panel.addView(guideLink("Backup & restore"))
        panel.addView(
            TextView(this).apply {
                text = "App-folder backups are deleted if the app is uninstalled — use \"chosen file\" to keep one in Downloads, on an SD card, or in the cloud."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, 0, 0, dp(6))
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Backup Alpine (app folder)"
                setOnClickListener { backupAlpine() }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Backup Alpine to chosen file…"
                setOnClickListener { backupAlpineToChosenFile() }
            },
        )
        backupCancelBtn = pillButton().apply {
            text = "Cancel backup"
            visibility = View.GONE
            setOnClickListener { backupCancelled.set(true) }
        }
        panel.addView(backupCancelBtn)
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Automatic weekly backup (keeps the newest 3)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.autoBackupEnabled
                setOnCheckedChangeListener { _, checked -> settingsStore.autoBackupEnabled = checked }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Restore Alpine from backup"
                setOnClickListener { restoreAlpinePicker() }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Restore Alpine from chosen file…"
                setOnClickListener { restoreAlpineFromChosenFile() }
            },
        )
        restoreCancelBtn = pillButton().apply {
            text = "Cancel restore"
            visibility = View.GONE
            setOnClickListener { restoreCancelled.set(true) }
        }
        panel.addView(restoreCancelBtn)
        panel.addView(
            pillButton().apply {
                text = "Export settings"
                setOnClickListener { exportSettings() }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Import settings"
                setOnClickListener { importSettingsPicker() }
            },
        )

        // Snapshots: rollback points taken on purpose, kept in the app folder so an upgrade that
        // goes wrong can be undone without hunting for a backup file the user had to manage.
        panel.addView(sectionLabel("Snapshots"))
        panel.addView(
            devNote("Point-in-time copies of Alpine, kept in the app folder. Restoring one replaces the Alpine filesystem; /sdcard is untouched. The newest 5 are kept."),
        )
        panel.addView(
            pillButton().apply {
                text = "Take a snapshot"
                setOnClickListener { takeAlpineSnapshot(panel) }
            },
        )
        val snapshots = AlpineSnapshots.list(AlpineSnapshots.dir(activity))
        if (snapshots.isEmpty()) {
            panel.addView(devNote("No snapshots yet."))
        }
        snapshots.forEach { snapshot ->
            panel.addView(
                devCard(
                    snapshot.file.name,
                    lines = listOf(
                        "Size" to FileOps.humanSize(snapshot.bytes),
                        "Taken" to snapshotLabel(snapshot.createdAt),
                    ),
                ),
            )
            panel.addView(
                pillButton().apply {
                    text = "Restore this snapshot"
                    setOnClickListener { confirmRestoreSnapshot(panel, snapshot) }
                },
            )
            panel.addView(
                pillButton().apply {
                    text = "Delete this snapshot"
                    setOnClickListener {
                        com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                            .setTitle("Delete ${snapshot.file.name}?")
                            .setMessage("The snapshot is deleted for good. Your current Alpine installation is not touched.")
                            .setPositiveButton("Delete") { _, _ ->
                                AlpineSnapshots.delete(snapshot.file)
                                buildBackupCategory(panel)
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                },
            )
        }

        // The setup screen's own "Grant shared-storage access" banner only exists briefly,
        // during first-run setup — if the moment is missed there (or storage is revoked later),
        // this is the only other way back to it, always reachable regardless of setup state.
        panel.addView(sectionLabel("Shared storage"))
        storageStatusText = TextView(this).apply {
            setTextColor(0xFFD4D4D4.toInt())
            textSize = 13f
        }
        panel.addView(storageStatusText)
        refreshStorageRow()
        panel.addView(
            pillButton().apply {
                text = "Grant / manage access"
                setOnClickListener { startActivity(StorageAccess.requestIntent(activity)) }
            },
        )
        // A running session's proot already made its bind-mount decision at launch — granting
        // storage afterward can't change an already-running shell, only a new one. This is the
        // "hot reload" for that: closes the current tab and opens a fresh one in its place,
        // rather than making the user hunt for a brand new tab number just to pick it up.
        panel.addView(
            pillButton().apply {
                text = "Restart current session"
                setOnClickListener {
                    hideSettingsSheet()
                    // Bridges the gap between destroy() below and addTab() actually being called
                    // right after it — addTab() increments pendingSessionStarts itself once it
                    // runs, so this hands off to that rather than double-counting.
                    pendingSessionStarts++
                    tabs.getOrNull(activeTabIndex)?.session?.destroy()
                    addTab()
                    pendingSessionStarts--
                }
            },
        )
        // The only way an already-set-up install picks up a change to which Alpine release the
        // app downloads (e.g. this build pinning to v3.22 instead of "latest-stable" to avoid a
        // newer apk-tools 3.x incompatibility) is a fresh download — short of a full app
        // uninstall/reinstall, this is that: wipes the current rootfs and closes every open tab,
        // so the very next one triggers the normal first-run setup flow again from scratch.
        panel.addView(
            pillButton().apply {
                text = "Reinstall Alpine (fresh download)"
                setOnClickListener {
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                        .setTitle("Reinstall Alpine?")
                        .setMessage("Deletes the current Alpine installation and closes all sessions. The next session will download a fresh copy. Anything you saved inside Alpine's own filesystem (not /sdcard) will be lost.")
                        .setPositiveButton("Reinstall") { _, _ ->
                            hideSettingsSheet()
                            // Held across the whole async wipe (unlike "Restart current session"'s
                            // handoff, addTab() here doesn't run until well after this returns) and
                            // handed off to addTab()'s own increment right before calling it.
                            pendingSessionStarts++
                            val closingSessions = tabs.toList().onEach { it.session.destroy() }
                            val app = application as AlpineTermApp
                            app.backgroundExecutor.execute {
                                // See confirmRestore()'s equivalent wait: destroy() only requests
                                // the process die, and wiping the rootfs right away risks racing
                                // one that's still exiting and still touching files underneath it.
                                closingSessions.forEach { it.session.awaitExit(2000) }
                                // Servers running from this rootfs (opencode web, sshd) must be gone before it is wiped.
                                OpencodeWeb.stopProxy(); app.services.stopAll(); app.services.awaitAllStopped(4000)
                                runCatching { AlpineRootfs.wipeForReinstall(activity) }
                                mainHandler.post {
                                    pendingSessionStarts--
                                    // This screen may be gone by now (swiped away mid-wipe): a new one starts its own session.
                                    if (!isFinishing && !isDestroyed) addTab()
                                }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
        )
}

internal fun snapshotLabel(createdAtMs: Long): String =
    java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.US).format(java.util.Date(createdAtMs))

internal fun MainActivity.takeAlpineSnapshot(panel: LinearLayout) {
    val app = application as AlpineTermApp
    val root = AlpineRootfs.rootDir(this)
    val destDir = AlpineSnapshots.dir(this)
    android.widget.Toast.makeText(this, "Taking a snapshot…", android.widget.Toast.LENGTH_SHORT).show()
    app.backupRestoreExecutor.execute {
        var failure: String? = null
        val ok = runCatching { AlpineSnapshots.create(root, destDir) }
            .onFailure { failure = it.message }
            .isSuccess
        if (ok) runCatching { AlpineSnapshots.prune(destDir) }
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            // The reason when there is one: a snapshot that could not read a directory names it.
            val text = if (ok) "Snapshot saved" else failure?.let { "Snapshot failed: $it" } ?: "Snapshot failed"
            android.widget.Toast.makeText(this, text, if (ok) android.widget.Toast.LENGTH_SHORT else android.widget.Toast.LENGTH_LONG).show()
            buildBackupCategory(panel)
        }
    }
}

/** Restoring replaces the whole Alpine tree, so every open session closes first, off the main thread. */
internal fun MainActivity.confirmRestoreSnapshot(panel: LinearLayout, snapshot: AlpineSnapshots.Snapshot) {
    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
        .setTitle("Restore ${snapshot.file.name}?")
        .setMessage("This replaces the entire current Alpine installation with the snapshot. All open sessions will be closed. Anything created since the snapshot is lost; /sdcard is untouched.")
        .setPositiveButton("Restore") { _, _ -> restoreAlpineSnapshot(panel, snapshot) }
        .setNegativeButton("Cancel", null)
        .show()
}

internal fun MainActivity.restoreAlpineSnapshot(panel: LinearLayout, snapshot: AlpineSnapshots.Snapshot) {
    val app = application as AlpineTermApp
    val root = AlpineRootfs.rootDir(this)
    pendingSessionStarts++
    val closingSessions = tabs.toList().onEach { it.session.destroy() }
    android.widget.Toast.makeText(this, "Restoring…", android.widget.Toast.LENGTH_SHORT).show()
    app.backupRestoreExecutor.execute {
        closingSessions.forEach { it.session.awaitExit(2000) }
        // Servers started from this rootfs (opencode web, sshd) have to be gone before it is swapped.
        OpencodeWeb.stopProxy(); app.services.stopAll(); app.services.awaitAllStopped(4000)
        val ok = runCatching { AlpineSnapshots.restore(this, snapshot.file, root, snapshot.file.name) }.isSuccess
        mainHandler.post {
            pendingSessionStarts--
            if (isFinishing || isDestroyed) return@post
            android.widget.Toast.makeText(this, if (ok) "Snapshot restored" else "Restore failed", android.widget.Toast.LENGTH_SHORT).show()
            if (ok) {
                hideSettingsSheet()
                addTab()
            } else {
                buildBackupCategory(panel)
            }
        }
    }
}
