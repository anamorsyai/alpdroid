package com.alpdroid.app

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Settings -> Packages & Toolchains, moved out of MainActivity as part of splitting its settings UI into one file per
 * category. The seam is the category list's own `build*Category(panel)` shape; the Activity members
 * this needs are `internal` for that reason.
 */
internal fun MainActivity.buildPackagesCategory(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it (an extension function has no
    // `this@MainActivity` label, and inside `apply { }` `this` is the widget).
    val activity = this
        panel.addView(guideLink("Packages & Quick Install"))
        panel.addView(sectionLabel("Toolchains & packages"))
        panel.addView(
            TextView(this).apply {
                text = "One tap runs the install command in the active session, same as typing it — nothing " +
                    "downloads or executes until you tap. ★ marks the most commonly used ones."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, 0, 0, dp(6))
            },
        )
        val popularPackages = setOf(
            "Node.js + npm", "Python", "git + curl", "opencode (v1)", "opencode (v2)",
            "alphacode (musl)", "Claude Code CLI", "nano", "vim", "tmux", "nmap",
        )

        panel.addView(
            pillButton().apply {
                text = "Update package index (apk update)"
                setOnClickListener {
                    hideSettingsSheet()
                    runShortcutCommand("apk update\n")
                }
            },
        )

        panel.addView(
            pillButton().apply {
                text = "Repair tool dependencies (libstdc++, bash, curl)"
                setOnClickListener {
                    hideSettingsSheet()
                    runShortcutCommand("apk add --no-cache libstdc++ libgcc bash curl\n")
                }
            },
        )

        panel.addView(sectionLabel("Search Alpine's package index"))
        panel.addView(
            TextView(this).apply {
                text = "Searches all of Alpine's live package repositories."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 12f
                setPadding(0, 0, 0, dp(6))
            },
        )
        val searchInput = android.widget.EditText(this).apply {
            hint = "Package name, e.g. \"ffmpeg\""
            setTextColor(0xFFE7ECEF.toInt())
            setHintTextColor(0xFF8B93A1.toInt())
            background = null
            setPadding(0, 0, 0, 0)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setSingleLine()
        }
        val searchResults = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val searchStatus = TextView(this).apply {
            setTextColor(0xFF8B93A1.toInt())
            textSize = 12f
            setPadding(0, dp(6), 0, dp(4))
        }
        fun runPackageSearch(query: String) {
            searchResults.removeAllViews()
            searchStatus.text = "Searching…"
            val app = application as AlpineTermApp
            app.searchExecutor.execute {
                val names = runCatching { AlpineSession.searchPackages(activity, query) }.getOrDefault(emptyList())
                val parsed = names.mapNotNull { line ->
                    PKG_VERSION_RE.find(line)?.groupValues?.get(1) ?: line.takeIf { it.isNotBlank() }
                }.distinct().filter { it.matches(PKG_NAME_RE) }
                mainHandler.post {
                    searchStatus.text = if (parsed.isEmpty()) "No matches (or Alpine isn't set up yet)" else "${parsed.size} result(s)"
                    parsed.forEach { name ->
                        val row = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(2), dp(10), dp(2), dp(10))
                        }
                        if (name in popularPackages) {
                            row.addView(
                                ImageView(activity).apply {
                                    setImageResource(R.drawable.ic_star)
                                    imageTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.star))
                                    layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(6) }
                                },
                            )
                        }
                        row.addView(
                            TextView(activity).apply {
                                text = name
                                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                                textSize = 13.5f
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                            },
                        )
                        row.addView(
                            LinearLayout(activity).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                isClickable = true
                                isFocusable = true
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.RECTANGLE
                                    cornerRadius = dp(12).toFloat()
                                    setColor(ContextCompat.getColor(activity, R.color.accent_wash))
                                }
                                setPadding(dp(12), dp(7), dp(14), dp(7))
                                addView(
                                    ImageView(activity).apply {
                                        setImageResource(R.drawable.ic_download)
                                        imageTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.accent))
                                        layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(5) }
                                    },
                                )
                                addView(
                                    TextView(activity).apply {
                                        text = "Install"
                                        setTextColor(ContextCompat.getColor(activity, R.color.accent))
                                        textSize = 12.5f
                                        typeface = Typeface.DEFAULT_BOLD
                                    },
                                )
                                setOnClickListener {
                                    hideSettingsSheet()
                                    // Quoted: $name comes from the live network package index —
                                    // validated by PKG_NAME_RE above, quoted here as defense in depth.
                                    runShortcutCommand("apk add --no-cache '" + name.replace("'", "'\\''") + "'\n")
                                }
                            },
                        )
                        searchResults.addView(row)
                    }
                }
            }
        }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                val query = searchInput.text.toString().trim()
                if (query.isNotEmpty()) runPackageSearch(query)
                true
            } else {
                false
            }
        }
        panel.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(ContextCompat.getColor(activity, R.color.panel_2))
                }
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(
                    ImageView(activity).apply {
                        setImageResource(R.drawable.ic_search)
                        imageTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.text_dim))
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
                    },
                )
                addView(searchInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) },
        )
        panel.addView(searchStatus)
        panel.addView(searchResults)

        panel.addView(sectionLabel("Shortcuts"))
        fun packageGroup(title: String, entries: List<Pair<String, String>>) {
            panel.addView(
                TextView(this).apply {
                    text = title
                    setTextColor(0xFFD4D4D4.toInt())
                    textSize = 13f
                    setPadding(0, dp(8), 0, dp(4))
                },
            )
            entries.forEach { (label, cmd) ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(14).toFloat()
                        setColor(ContextCompat.getColor(activity, R.color.panel_2))
                    }
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                    if (label in popularPackages) {
                        addView(
                            ImageView(activity).apply {
                                setImageResource(R.drawable.ic_star)
                                imageTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.star))
                                layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(8) }
                            },
                        )
                    }
                    addView(
                        TextView(activity).apply {
                            text = label
                            setTextColor(0xFFE7ECEF.toInt())
                            textSize = 13.5f
                            typeface = Typeface.DEFAULT_BOLD
                        },
                    )
                    setOnClickListener {
                        hideSettingsSheet()
                        runShortcutCommand(cmd)
                    }
                }
                panel.addView(
                    row,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) },
                )
            }
        }
        packageGroup(
            "Runtimes",
            listOf(
                "Node.js + npm" to "apk add --no-cache nodejs npm\n",
                "Python" to "apk add --no-cache python3 py3-pip\n",
                "git + curl" to "apk add --no-cache git curl\n",
            ),
        )
        packageGroup(
            "AI coding agents",
            listOf(
                // Alpine's minirootfs ships neither curl nor bash by default (only busybox's own
                // wget/ash) — both installers pipe a script through curl, so curl has to be
                // installed first or the whole command is just "curl: not found". opencode's own
                // binary is a Bun build, dynamically linked against libstdc++/libgcc — libraries
                // Alpine's musl-based minirootfs doesn't ship at all (nothing else here needs
                // them), so without libstdc++ installed too, opencode itself runs but immediately
                // fails with "Error relocating ...: undefined symbol" / "cannot open shared
                // object file" the first time it's actually launched, long after the installer
                // itself already reported success.
                // alphacode ships a fully static musl binary built by CI (see its
                // build-alpine.yml): no libstdc++/gcompat needed at all.
                // The installer comes from the GitHub contents API (Accept: raw),
                // not raw.githubusercontent: the raw CDN serves stale blobs for
                // up to hours, which broke this button with phantom errors.
                // busybox wget fetches it — no apk add in the chain: apk index
                // fetches fail on some networks and the && then skipped the
                // install entirely (v1.7.31 bug). wget is always present here.
                "alphacode (musl)" to "wget -qO- --header=\"Accept: application/vnd.github.raw\" https://api.github.com/repos/anamorsyai/alphacode/contents/scripts/install-musl.sh | sh\n",
                "opencode (v1)" to "${apkAddRetry("curl libstdc++")}; if command -v curl >/dev/null 2>&1; then curl -fsSL https://opencode.ai/install | sh; else echo 'curl missing: apk could not install it — run Update package index and retry'; fi; export PATH=\"\$PATH:/root/.opencode/bin\"\n",
                "opencode (v2)" to "${apkAddRetry("bash curl libstdc++ gcompat")}; if command -v curl >/dev/null 2>&1 && command -v bash >/dev/null 2>&1; then curl -fsSL https://opencode.ai/v2/install | bash; else echo 'bash/curl missing: apk could not install them — run Update package index and retry'; fi; export PATH=\"\$PATH:/root/.opencode/bin\"\n",
                "Claude Code CLI" to "${apkAddRetry("nodejs npm")}; if command -v npm >/dev/null 2>&1; then npm install -g @anthropic-ai/claude-code; else echo 'npm missing: apk could not install it — run Update package index and retry'; fi\n",
            ),
        )
        panel.addView(
            TextView(this).apply {
                text = "opencode installs to /root/.opencode/bin (commands `opencode` and `opencode2`), which is added to PATH automatically. alphacode installs a fully static musl binary to /root/.local/bin with a symlink in /usr/local/bin."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 11f
                setPadding(0, 0, 0, dp(6))
            },
        )
        packageGroup(
            "Editors & shell tools",
            listOf(
                "nano" to "apk add --no-cache nano\n",
                "vim" to "apk add --no-cache vim\n",
                "micro" to "apk add --no-cache micro\n",
                "tmux" to "apk add --no-cache tmux\n",
                "htop" to "apk add --no-cache htop\n",
                "jq" to "apk add --no-cache jq\n",
                "ripgrep" to "apk add --no-cache ripgrep\n",
                "fzf" to "apk add --no-cache fzf\n",
            ),
        )
        packageGroup(
            "Security & networking",
            listOf(
                "nmap" to "apk add --no-cache nmap nmap-scripts\n",
                "tcpdump" to "apk add --no-cache tcpdump\n",
                "netcat" to "apk add --no-cache netcat-openbsd\n",
                "tshark" to "apk add --no-cache tshark\n",
                "john the ripper" to "apk add --no-cache john\n",
                "hydra" to "apk add --no-cache hydra\n",
                "aircrack-ng" to "apk add --no-cache aircrack-ng\n",
                "sqlmap" to "apk add --no-cache sqlmap\n",
            ),
        )
}
