package com.alpdroid.app

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.alpdroid.app.terminal.TerminalColors
import com.alpdroid.app.terminal.TerminalView
import com.alpdroid.app.terminal.Themes
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * Settings -> Display & Theme, moved out of MainActivity as part of splitting its settings UI into one file per
 * category. The seam is the category list's own `build*Category(panel)` shape; the Activity members
 * this needs are `internal` for that reason.
 */
internal fun MainActivity.buildDisplayCategory(panel: LinearLayout) {
    // The Activity, captured so the lambdas below can still reach it (inside `apply { }` `this` is
    // the widget, and an extension function has no `this@MainActivity` label).
    val activity = this
        panel.addView(guideLink("Display, themes & keys"))
        panel.addView(sectionLabel("Theme"))
        val radioGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        Themes.ALL.forEach { theme ->
            radioGroup.addView(
                RadioButton(this).apply {
                    text = theme.label
                    setTextColor(0xFFD4D4D4.toInt())
                    buttonTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.accent))
                    id = View.generateViewId()
                    isChecked = theme.id == settingsStore.themeId
                    setOnClickListener {
                        settingsStore.themeId = theme.id
                        TerminalColors.applyTheme(theme)
                        // TerminalColors.applyTheme() only swaps the *palette* (DEFAULT_FG/BG,
                        // ANSI16) — every cell already on screen or in scrollback had its color
                        // resolved to a concrete RGB at write time, so without this, only text
                        // written from this point on picked up the new theme, leaving old output
                        // stuck in whatever theme was active when it was printed (a visibly
                        // "mixed themes" screen). applyPalette() re-resolves every tab's cells
                        // (not just the active one — switching tabs later must show the new
                        // theme too) against the palette that was just swapped in.
                        tabs.forEach { it.emulator.applyPalette() }
                        applyChromeColors()
                        // Every chrome view above just redrew itself as a side effect of
                        // setBackgroundColor(), but TerminalView only repaints when something
                        // actually calls invalidate() on it — nothing here did, so the terminal
                        // kept showing the old theme's colors until some unrelated event (the
                        // keyboard closing, a resize) forced it to redraw anyway.
                        terminalView.invalidate()
                        hideSettingsSheet()
                    }
                },
            )
        }
        panel.addView(radioGroup)

        panel.addView(sectionLabel("Font size"))
        val sizeLabel = TextView(this).apply {
            text = "${settingsStore.fontSizeSp.toInt()}sp"
            setTextColor(0xFFD4D4D4.toInt())
        }
        panel.addView(sizeLabel)
        panel.addView(
            SeekBar(this).apply {
                max = 16 // maps to 10sp..26sp
                progress = (settingsStore.fontSizeSp.toInt() - 10).coerceIn(0, 16)
                val accent = ContextCompat.getColor(activity, R.color.accent)
                progressTintList = ColorStateList.valueOf(accent)
                thumbTintList = ColorStateList.valueOf(accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        val sp = (10 + value).toFloat()
                        sizeLabel.text = "${sp.toInt()}sp"
                        if (fromUser) {
                            settingsStore.fontSizeSp = sp
                            terminalView.setTextSizePx(spToPx(sp))
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            },
        )

        panel.addView(sectionLabel("Font"))
        val fontOptions = listOf("monospace" to "System monospace", "jetbrains_mono" to "JetBrains Mono", "fira_code" to "Fira Code")
        val fontGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        fontOptions.forEach { (id, label) ->
            fontGroup.addView(
                RadioButton(this).apply {
                    text = label
                    setTextColor(0xFFD4D4D4.toInt())
                    buttonTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.accent))
                    this.id = View.generateViewId()
                    isChecked = id == settingsStore.fontFamily
                    setOnClickListener {
                        settingsStore.fontFamily = id
                        terminalView.setTypeface(typefaceFor(id))
                    }
                },
            )
        }
        panel.addView(fontGroup)
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Ligatures (e.g. Fira Code's -> and ==)"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.ligaturesEnabled
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.ligaturesEnabled = checked
                    terminalView.setLigaturesEnabled(checked)
                }
            },
        )

        panel.addView(sectionLabel("Extra keys row"))
        panel.addView(
            MaterialSwitch(this).apply {
                text = "Show ESC / TAB / CTRL / ALT / SHIFT / DEL / arrow row"
                setTextColor(0xFFD4D4D4.toInt())
                isChecked = settingsStore.showExtraKeys
                setOnCheckedChangeListener { _, checked ->
                    settingsStore.showExtraKeys = checked
                    extraKeysScroll.visibility = if (checked) View.VISIBLE else View.GONE
                }
            },
        )

        panel.addView(sectionLabel("Custom shortcuts"))
        panel.addView(
            TextView(this).apply {
                text = "Add your own one-tap command buttons to the key row."
                setTextColor(0xFF8B93A1.toInt())
                textSize = 11f
                setPadding(0, 0, 0, dp(6))
            },
        )
        val snippetListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(snippetListContainer)
        fun refreshSnippetList() {
            snippetListContainer.removeAllViews()
            settingsStore.customSnippets.forEachIndexed { index, (label, cmd) ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(
                    TextView(this).apply {
                        text = "$label  ·  $cmd"
                        setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                        textSize = 13f
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    },
                )
                row.addView(
                    pillButton().apply {
                        text = "✕"
                        setOnClickListener {
                            val updated = settingsStore.customSnippets.toMutableList()
                            updated.removeAt(index)
                            settingsStore.customSnippets = updated
                            refreshSnippetList()
                            buildExtraKeysRow(extraKeysRow)
                        }
                    },
                )
                snippetListContainer.addView(row)
            }
        }
        refreshSnippetList()
        panel.addView(
            pillButton().apply {
                text = "Add shortcut"
                setOnClickListener {
                    val labelInput = android.widget.EditText(activity).apply { hint = "Button label, e.g. \"status\"" }
                    val cmdInput = android.widget.EditText(activity).apply { hint = "Command, e.g. \"git status\"" }
                    val form = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), 0)
                        addView(labelInput); addView(cmdInput)
                    }
                    com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                        .setTitle("Add shortcut")
                        .setView(form)
                        .setPositiveButton("Save") { _, _ ->
                            val label = labelInput.text.toString().trim()
                            val cmd = cmdInput.text.toString().trim()
                            if (label.isEmpty() || cmd.isEmpty()) return@setPositiveButton
                            settingsStore.customSnippets = settingsStore.customSnippets + (label to "$cmd\n")
                            refreshSnippetList()
                            buildExtraKeysRow(extraKeysRow)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            },
        )
}
