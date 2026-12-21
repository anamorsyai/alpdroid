package com.alpdroid.app

import android.content.ClipData
import android.content.ClipboardManager
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Settings -> Network & SSH, moved out of MainActivity as part of splitting its settings UI into one file per
 * category. The seam is the category list's own `build*Category(panel)` shape; the Activity members
 * this needs are `internal` for that reason.
 */
internal fun MainActivity.buildNetworkCategory(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it (an extension function has no
    // `this@MainActivity` label, and inside `apply { }` `this` is the widget).
    val activity = this
        panel.addView(sectionLabel("Running in the background"))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(box)
        servicesBox = box
        renderServices(box)
        panel.addView(sectionLabel("Network"))
        panel.addView(guideLink("Network, SSH & opencode web"))
        panel.addView(
            TextView(this).apply {
                val ips = NetworkInfo.localIpv4Addresses()
                text = if (ips.isEmpty()) "No local network address found." else "Reachable on your network at: ${ips.joinToString(", ")}"
                setTextColor(0xFFD4D4D4.toInt())
                textSize = 13f
            },
        )
        val ocRunning = opencodeRunning()
        panel.addView(
            pillButton().apply {
                text = if (ocRunning) "opencode web is running — open in browser" else "Start opencode web server (:${OpencodeWeb.PORT})"
                setOnClickListener { if (ocRunning) openOpencodeInBrowser() else confirmOpencodeWeb() }
            },
        )
        if (ocRunning) panel.addView(
            pillButton().apply {
                text = "opencode page stuck on Loading? Reset it"
                setOnClickListener { openOpencodeReset() }
            },
        )
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Allow other devices on the Wi-Fi to use it"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.opencodeWebLan
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.opencodeWebLan = checked
                    if (opencodeRunning()) android.widget.Toast.makeText(activity, "Applies the next time the server starts", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        panel.addView(
            MaterialSwitch(this).apply {
                text = "No login on this phone (other apps on this phone can use it too)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.opencodeWebNoLogin
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.opencodeWebNoLogin = checked
                    if (opencodeRunning()) android.widget.Toast.makeText(activity, "Applies the next time the server starts", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Start opencode web when AlpDroid opens"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.opencodeWebAutoStart
                setOnCheckedChangeListener { _, checked -> settingsStore.opencodeWebAutoStart = checked }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Start SSH server (port ${MainActivity.SSH_SERVER_PORT})"
                setOnClickListener { confirmSshServer() }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Add SSH public key"
                setOnClickListener { promptAddSshPublicKey() }
            },
        )
        panel.addView(
            pillButton().apply {
                text = "Copy SSH setup command"
                setOnClickListener {
                    val cmd = "${apkAddRetry("openssh")}; ssh-keygen -A; passwd root; /usr/sbin/sshd -D"
                    val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("ssh setup", cmd))
                    android.widget.Toast.makeText(activity, "Paste it into the terminal to enable SSH", android.widget.Toast.LENGTH_LONG).show()
                }
            },
        )
        // resolv.conf inside the shared rootfs is only (re)written when a session starts, so a
        // network switch (wifi <-> mobile data) or a carrier DNS server that's stopped
        // responding — "DNS: transient error"/"I/O error" from apk mid-session — stays broken
        // until the user thinks to open a new tab. This re-writes it immediately, live, without
        // needing to restart anything.
        panel.addView(
            pillButton().apply {
                text = "Refresh network / DNS"
                setOnClickListener {
                    val app = application as AlpineTermApp
                    app.backgroundExecutor.execute {
                        runCatching { AlpineSession.refreshNetwork(activity) }
                        mainHandler.post {
                            android.widget.Toast.makeText(activity, "Network settings refreshed", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
        )
        // A fresh install picks up the fallback mirror list automatically (AlpineRootfs runs
        // this once right after extraction) — this button is for an installation that predates
        // the feature, so a repeatedly blocked/failing dl-cdn.alpinelinux.org (a "Permission
        // denied"/"DNS: transient error" from apk that a plain wget to the same host doesn't
        // hit) has somewhere else to actually resolve packages from without re-downloading Alpine.
        panel.addView(
            pillButton().apply {
                text = "Add fallback apk mirrors"
                setOnClickListener {
                    val app = application as AlpineTermApp
                    app.backgroundExecutor.execute {
                        val added = runCatching { AlpineRootfs.addFallbackMirrors(activity) }.getOrDefault(false)
                        mainHandler.post {
                            android.widget.Toast.makeText(
                                activity,
                                if (added) "Fallback mirrors added — try apk update again" else "Already up to date (or Alpine isn't set up yet)",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
            },
        )
        panel.addView(sectionLabel("SSH quick-connect"))
        val sshListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(sshListContainer)
        fun refreshSshList() {
            sshListContainer.removeAllViews()
            SshProfiles.list(this).forEach { profile ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(
                    TextView(this).apply {
                        val target = if (profile.user.isNotBlank()) "${profile.user}@${profile.host}" else profile.host
                        text = "${profile.name} ($target)"
                        setTextColor(0xFFD4D4D4.toInt())
                        textSize = 13f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    },
                )
                row.addView(
                    pillButton().apply {
                        text = "Connect"
                        setOnClickListener {
                            hideSettingsSheet()
                            tabs.getOrNull(activeTabIndex)?.lastSshCommand = profile.connectCommand()
                            runShortcutCommand(profile.connectCommand())
                        }
                    },
                )
                row.addView(
                    pillButton().apply {
                        text = "✕"
                        setOnClickListener { SshProfiles.remove(activity, profile); refreshSshList() }
                    },
                )
                sshListContainer.addView(row)
            }
        }
        refreshSshList()
        panel.addView(
            pillButton().apply {
                text = "Add SSH profile"
                setOnClickListener {
                    val nameInput = android.widget.EditText(activity).apply { hint = "Name (e.g. \"home server\")" }
                    val hostInput = android.widget.EditText(activity).apply { hint = "Host or IP" }
                    val portInput = android.widget.EditText(activity).apply { hint = "Port (default 22)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
                    val userInput = android.widget.EditText(activity).apply { hint = "Username" }
                    val form = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), 0)
                        addView(nameInput); addView(hostInput); addView(portInput); addView(userInput)
                    }
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                        .setTitle("Add SSH profile")
                        .setView(form)
                        .setPositiveButton("Save") { _, _ ->
                            val host = hostInput.text.toString().trim()
                            if (host.isEmpty()) return@setPositiveButton
                            val name = nameInput.text.toString().trim().ifEmpty { host }
                            SshProfiles.add(activity, SshProfile(name, host, portInput.text.toString().trim(), userInput.text.toString().trim()))
                            refreshSshList()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
        )

        panel.addView(sectionLabel("Local web preview"))
        panel.addView(
            TextView(this).apply {
                text = "Dev servers in a tab are reachable at 127.0.0.1 — no forwarding needed."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, 0, 0, dp(6))
            },
        )
        val portInput = android.widget.EditText(this).apply { hint = "Port"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        panel.addView(portInput)
        panel.addView(
            pillButton().apply {
                text = "Open in browser"
                setOnClickListener {
                    val port = portInput.text.toString().toIntOrNull()
                    if (port == null) {
                        android.widget.Toast.makeText(activity, "Enter a port number", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        openLocalPort(port)
                    }
                }
            },
        )
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(3000, 5173, 8080, 5000).forEach { port ->
            presetRow.addView(
                pillButton().apply {
                    text = "$port"
                    // Plain Button doesn't force single-line by default — four of these packed
                    // into a 280dp settings drawer left the last one's measured width too tight
                    // for its own text, wrapping "5000" onto two lines instead of just staying
                    // one line and letting the row scroll horizontally past the drawer's edge.
                    setSingleLine(true)
                    setOnClickListener { openLocalPort(port) }
                },
            )
        }
        panel.addView(
            android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(presetRow)
            },
        )
}
