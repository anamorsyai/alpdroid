package com.alpdroid.app

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File

/**
 * Settings -> Sessions & Background, moved out of MainActivity as part of splitting its settings UI into one file per
 * category. The seam is the category list's own `build*Category(panel)` shape; the Activity members
 * this needs are `internal` for that reason.
 */
internal fun MainActivity.buildSessionsCategory(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it (an extension function has no
    // `this@MainActivity` label, and inside `apply { }` `this` is the widget).
    val activity = this
        panel.addView(guideLink("Sessions & keep-alive"))
        panel.addView(sectionLabel("Background sessions"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Keep sessions alive in background"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.keepAliveEnabled
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.keepAliveEnabled = checked
                    updateKeepAliveService()
                }
            },
        )
        panel.addView(
            TextView(this).apply {
                text = "Recommended for coding agents and long builds."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(4), 0, dp(8))
            },
        )
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Keep CPU and Wi-Fi awake in the background (uses more battery)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.wakeLockEnabled
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.wakeLockEnabled = checked
                    updateKeepAliveService()
                }
            },
        )

        // Even a running foreground service can be throttled by an OEM's own aggressive battery
        // manager (Xiaomi/MIUI, Huawei, Samsung's "sleeping apps", ...) — this is the other half
        // of actually surviving in the background on those devices, not a duplicate of keep-alive.
        panel.addView(
            pillButton().apply {
                text = "Ignore battery optimizations"
                setOnClickListener { openBatteryExemption() }
            },
        )
        // Android 12+ also caps how many child processes an app may keep ("phantom process
        // killer"); a foreground service does not exempt them. It can only be lifted over adb.
        panel.addView(
            TextView(this).apply {
                text = "Background processes still dying on Android 12+? The system limits child processes; it can only be lifted from a computer with USB or wireless debugging."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(8), 0, dp(4))
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Copy adb fix for killed processes"
                setOnClickListener {
                    val cmd = "adb shell \"settings put global settings_enable_monitor_phantom_procs false\"\n" +
                        "adb shell device_config set_sync_disabled_for_tests persistent\n" +
                        "adb shell device_config put activity_manager max_phantom_processes 2147483647"
                    (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("adb fix", cmd))
                    android.widget.Toast.makeText(activity, "Copied — run these three commands from a computer connected with adb", android.widget.Toast.LENGTH_LONG).show()
                }
            },
        )

        panel.addView(sectionLabel("Terminal bell"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Play a sound (works even on silent)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.bellSoundEnabled
                setOnCheckedChangeListener { _, checked -> settingsStore.bellSoundEnabled = checked }
            },
        )

        panel.addView(sectionLabel("Smart resource manager"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Adapt to heat, battery and memory"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.resourceManagerEnabled
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.resourceManagerEnabled = checked
                    (application as AlpineTermApp).resourceManager.onSettingsChanged()
                }
            },
        )
        panel.addView(
            TextView(this).apply {
                text = "Slows terminal repainting when the phone is warm or in battery saver, trims old scrollback of background tabs when memory is short, and closes a frozen session that keeps a CPU core busy."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(4), 0, dp(8))
            },
        )
        // The two core-placement modes exclude each other: turning one on turns the other off (the
        // switches below update themselves), since a fixed pin and dynamic balancing would fight.
        var balanceSwitch: MaterialSwitch? = null
        var efficiencySwitch: MaterialSwitch? = null
        var syncing = false // programmatic updates of the other switch must not run its listener
        balanceSwitch = MaterialSwitch(this).apply {
            text = "Balance load across cores"
            setTextColor(0xFFD4D4D4.toInt())
            // After an upgrade both stored values can be true (the fixed pin wins in ResourceManager): show what is in effect.
            isChecked = settingsStore.smartBalancing && !settingsStore.efficiencyCores
            setOnCheckedChangeListener { _, checked ->
                if (syncing) return@setOnCheckedChangeListener
                settingsStore.smartBalancing = checked
                if (checked && settingsStore.efficiencyCores) {
                    settingsStore.efficiencyCores = false
                    syncing = true; efficiencySwitch?.isChecked = false; syncing = false
                }
            }
        }
        panel.addView(balanceSwitch!!)
        panel.addView(
            TextView(this).apply {
                text = "A busy session in a background tab (or any busy session while the app is hidden) is parked on the phone's low-power cores, so the tab you're using and your other apps keep the fast ones; it moves back as soon as you return to it or it calms down. Only AlpDroid's own processes are touched, never other apps, and nothing is paused. Needs a phone whose low-power cores can be detected (the status above tells you when a session is parked). Turning this on turns \"Run sessions on efficiency cores\" off, and the other way round."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(4), 0, dp(8))
            },
        )
        val resourceStatus = TextView(this).apply {
            setTextColor(0xFFD4D4D4.toInt())
            textSize = 13f
            text = (application as AlpineTermApp).resourceManager.statusText()
        }
        panel.addView(resourceStatus)
        panel.addView(
            pillButton().apply {
                text = "Refresh usage"
                setOnClickListener {
                    val rm = (application as AlpineTermApp).resourceManager
                    rm.refreshNow()
                    mainHandler.postDelayed({ resourceStatus.text = rm.statusText() }, 600)
                }
            },
        )

        panel.addView(
            MaterialSwitch(this).apply {
                text = "Faster process tracing (experimental)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.fastProotTracing
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.fastProotTracing = checked
                    android.widget.Toast.makeText(activity, "Applies to new tabs", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        panel.addView(
            TextView(this).apply {
                text = "Makes programs like opencode, node and python use much less CPU (and run cooler) by letting proot trace only the syscalls it needs. If apk or another tool starts failing with \"Permission denied\" or EPERM in a new tab, turn this off."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(4), 0, dp(8))
            },
        )

        efficiencySwitch = MaterialSwitch(this).apply {
            text = "Run sessions on efficiency cores"
            setTextColor(0xFFD4D4D4.toInt())
            isChecked = settingsStore.efficiencyCores
            setOnCheckedChangeListener { _, checked ->
                if (syncing) return@setOnCheckedChangeListener
                settingsStore.efficiencyCores = checked
                if (checked && settingsStore.smartBalancing) {
                    settingsStore.smartBalancing = false
                    syncing = true; balanceSwitch?.isChecked = false; syncing = false
                }
                val msg = when {
                    checked && CpuTopology.readEfficiencyMask() == null -> "This phone doesn't expose its core layout — no effect"
                    checked -> "Applies to new tabs; load balancing is off while this is on"
                    else -> "Applies to new tabs"
                }
                android.widget.Toast.makeText(activity, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        panel.addView(efficiencySwitch!!)
        panel.addView(
            TextView(this).apply {
                text = "Pins new tabs to the phone's low-power cores. A program that keeps a core busy while idle (some CLIs do) then runs much cooler and drains less battery; heavy work such as builds is slower."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, dp(4), 0, dp(8))
            },
        )

        panel.addView(sectionLabel("Session recording"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Record this session (.cast)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = tabs.getOrNull(activeTabIndex)?.recorder != null
                setOnCheckedChangeListener { _, checked ->
                    val ok = if (checked) startRecordingActiveTab() else { stopRecordingActiveTab(); true }
                    if (!ok) {
                        isChecked = false
                        android.widget.Toast.makeText(activity, "Couldn't start recording", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
        panel.addView(
            devNote("Writes an asciicast v2 file (replay it with `asciinema play`) for the tab that is active when you turn this on. Files land in the app's AlpDroidRecordings folder, visible over USB, and the file is closed when the shell exits."),
        )

        panel.addView(sectionLabel("Terminal memory"))
        panel.addView(
            pillButton().apply {
                fun label() = "Scrollback: ${settingsStore.scrollbackLines} lines per tab"
                text = label()
                setOnClickListener {
                    val options = SettingsStore.SCROLLBACK_OPTIONS
                    val next = options[(options.indexOf(settingsStore.scrollbackLines) + 1) % options.size]
                    settingsStore.scrollbackLines = next
                    text = label()
                    android.widget.Toast.makeText(activity, "Applies to new tabs. Fewer lines use less memory.", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
}

/** Starts recording the active tab's session. False when there is no tab or the file can't be created. */
internal fun MainActivity.startRecordingActiveTab(): Boolean {
    val tab = tabs.getOrNull(activeTabIndex) ?: return false
    if (tab.recorder != null) return true
    val file = File(TerminalRecorder.dir(this), "session-${tab.id}-${AlpineSnapshots.stamp()}.cast")
    val rec = runCatching { TerminalRecorder.open(file, tab.emulator.cols, tab.emulator.rows) }.getOrNull() ?: return false
    tab.recorder = rec
    return true
}

internal fun MainActivity.stopRecordingActiveTab() {
    val tab = tabs.getOrNull(activeTabIndex) ?: return
    val rec = tab.recorder ?: return
    tab.recorder = null
    runCatching { rec.close() }
}
