package com.alpdroid.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Settings -> Agent access & GitHub. The category itself is a thin entry point; the screen is built
 * by fillAgent(), so both moved here together — moving only the three-line category would have left
 * the real code in MainActivity.
 */
internal fun MainActivity.buildAgentCategory(panel: LinearLayout) {
 fillAgent(panel)
}

internal fun MainActivity.fillAgent(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it.
    val activity = this
        panel.removeAllViews()
        panel.addView(sectionLabel("Agent access (local control API)"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Let programs in the terminal control AlpDroid"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.agentAccessEnabled
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.agentAccessEnabled = checked
                    syncAgentBridge()
                }
            },
        )
        panel.addView(devNote("Off by default. When on, programs in the terminal can use `alpctl` to control the app — anything running there, including installed packages, gets that power: tabs, screen content, clipboard, browser, and your GitHub token if enabled. Only switch on for sessions you trust."))
        panel.addView(guideLink("Agent access"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Tell coding agents about AlpDroid (AGENTS.md note)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.agentContextFiles
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.agentContextFiles = checked
                    val root = AlpineRootfs.rootDir(activity)
                    if (root.isDirectory) (application as AlpineTermApp).backgroundExecutor.execute {
                        AgentContext.sync(root, AgentContext.appVersion(activity), settingsStore.agentAccessEnabled, checked, settingsStore.agentBrowserAware)
                    }
                }
            },
        )
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Let agents use AlpBrowser (browserctl)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.agentBrowserAware
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.agentBrowserAware = checked
                    val root = AlpineRootfs.rootDir(activity)
                    if (root.isDirectory) (application as AlpineTermApp).backgroundExecutor.execute {
                        // One pass does both halves: sync rewrites (or strips the browser section from) the
                        // agent note, and writeAgentFiles installs or removes browserctl + its env file.
                        AlpineSession.writeAgentFiles(activity, root)
                    }
                }
            },
        )
        panel.addView(devNote("Off by default: switch on and agents are told a browser exists and get the `browserctl` command to drive it. Off, AlpBrowser is hidden completely: the AGENTS.md note has no browser section, `browserctl` and its token file are not in the terminal, and agents only find the browser if you tell them yourself."))
        panel.addView(pillButton().apply { text = "Copy access token"; setOnClickListener {
            val clip = android.content.ClipData.newPlainText("token", settingsStore.agentToken)
            // A long-lived bearer token on the system clipboard is readable by any app —
            // mark it sensitive (API 33+) so the system hides it from clipboard history.
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                clip.description.extras = android.os.PersistableBundle().apply {
                    putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
                }
            }
            (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
            android.widget.Toast.makeText(activity, "Token copied", android.widget.Toast.LENGTH_SHORT).show()
        } })
        panel.addView(pillButton().apply { text = "Regenerate token (locks out old ones)"; setOnClickListener {
            val t = settingsStore.regenerateAgentToken()
            agentBridge.updateToken(t)
            syncAgentBridge()
            android.widget.Toast.makeText(activity, "New token issued", android.widget.Toast.LENGTH_SHORT).show()
        } })

        panel.addView(sectionLabel("GitHub"))
        panel.addView(guideLink("GitHub sign-in"))
        val login = GitHubAuth.login(this)
        val signedIn = GitHubAuth.token(this) != null
        panel.addView(devNote(if (signedIn) "Signed in as ${login ?: "(unknown)"}. Token is stored encrypted in the Android Keystore." else (if (hasBuiltInGithubClient()) "Not signed in. Tap the button — GitHub opens in your browser and asks you to authorize." else "Not signed in. This build has no GitHub OAuth App built in yet, so paste one's Client ID below (see the guide). Once one is built in, sign-in is a single tap.")))
        if (!signedIn) {
            val input = if (hasBuiltInGithubClient()) null else android.widget.EditText(this).apply {
                hint = "OAuth App Client ID (Ov23li…)"
                setText(settingsStore.githubClientId)
                setTextColor(0xFFD4D4D4.toInt())
                setHintTextColor(0xFF5A6270.toInt())
                isSingleLine = true
            }
            input?.let { panel.addView(it) }
            panel.addView(pillButton().apply { text = "Sign in with GitHub"; setOnClickListener {
                input?.let { settingsStore.githubClientId = it.text.toString() }
                startGithubSignIn(panel)
            } })
        } else {
            panel.addView(
                MaterialSwitch(this).apply {
                    text = "Let agents use my GitHub token (git push/pull, gh)"
                    setTextColor(0xFFD4D4D4.toInt())
                    isChecked = settingsStore.agentGithubToken
                    setOnCheckedChangeListener { _, checked -> settingsStore.agentGithubToken = checked }
                },
            )
            panel.addView(devNote("With this on (and Agent access on), git in the terminal signs in to github.com automatically."))
            panel.addView(pillButton().apply { text = "Sign out"; setOnClickListener {
                GitHubAuth.signOut(activity)
                settingsStore.agentGithubToken = false
                fillAgent(panel)
            } })
        }
}
