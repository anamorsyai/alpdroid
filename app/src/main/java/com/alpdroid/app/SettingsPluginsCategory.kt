package com.alpdroid.app

import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings -> Plugins. The category is a thin entry point and fillPlugins() builds the screen, so
 * both moved here together.
 */
internal fun MainActivity.buildPluginsCategory(panel: LinearLayout) {
 fillPlugins(panel)
}

internal fun MainActivity.fillPlugins(panel: LinearLayout) {
    // The Activity, captured so lambdas below can reach it.
    val activity = this
        panel.removeAllViews()
        if (!AlpineRootfs.isReady(this)) { panel.addView(devNote("Open a terminal tab once first so Alpine is set up.")); return }
        panel.addView(sectionLabel("Plugins"))
        panel.addView(devNote("Custom panels built from a plugin.json plus scripts, kept inside Alpine so backups include them. You review scripts before anything runs."))
        panel.addView(guideLink("Plugins"))
        panel.addView(guideLink("Scheduled & background scripts", "Guide: scheduled & background scripts"))
        pluginsPanelRef = panel
        panel.addView(pillButton().apply { text = "Rescan"; setOnClickListener { fillPlugins(panel) } })
        panel.addView(pillButton().apply { text = "Import plugin file (.ad)"; setOnClickListener { pickPluginFile() } })
        panel.addView(pillButton().apply {
            text = "Create sample plugin"
            setOnClickListener {
                android.widget.Toast.makeText(activity, if (Plugins.createSample(activity)) "Sample created" else "Couldn't create sample", android.widget.Toast.LENGTH_SHORT).show()
                fillPlugins(panel)
            }
        })
        val plugins = Plugins.list(this)
        if (plugins.isEmpty()) panel.addView(devNote("No plugins yet. Create the sample to see the format, or ask an agent to build one."))
        plugins.forEach { p ->
            panel.addView(devCard(p.title, chips = if (Plugins.isApproved(this, p)) listOf("approved" to 0xFF3ED0B8.toInt()) else listOf("needs review" to 0xFFE5A94B.toInt()),
                lines = listOfNotNull(p.description.takeIf { it.isNotBlank() }?.let { "About" to it }, "Folder" to "~/.alpdroid/plugins/${p.id}", "Buttons" to (p.buttons.joinToString { it.label }.ifEmpty { "none" }))))
            panel.addView(pillButton().apply { text = "Open ${p.title}"; setOnClickListener { showPlugin(panel, p) } })
            panel.addView(pillButton().apply { text = "Export as .ad"; setOnClickListener { exportPluginFile(p) } })
            panel.addView(pillButton().apply { text = "Delete"; setOnClickListener {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                    .setTitle("Delete plugin \"${p.title}\"?").setMessage("Removes its folder, scripts and saved values.")
                    .setPositiveButton("Delete") { _, _ -> Plugins.delete(activity, p); fillPlugins(panel) }
                    .setNegativeButton("Cancel", null).show()
            } })
        }
}
