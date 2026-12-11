package com.alpdroid.app

import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings -> About, the first category moved out of MainActivity (5,476 lines, ~2,500 of them
 * settings UI built imperatively). The seam is the one the category list already had: every entry
 * is a `build*Category(panel)` that fills a LinearLayout, so a category can become a file of its
 * own without touching how the sheet hosts it. The members it needs from the Activity are
 * `internal` rather than `private` for exactly that reason.
 */
internal fun MainActivity.buildAboutCategory(panel: LinearLayout) {
        panel.addView(sectionLabel("About"))
        panel.addView(
            TextView(this).apply {
                text = "AlpDroid $appVersionLabel"
                textSize = 12f
                setTextColor(0xFF5A6270.toInt())
            },
        )
        updateStatusText = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF8B93A1.toInt())
            text = lastUpdateStatus()
        }
        panel.addView(updateStatusText)
        // Opening About re-checks when stale — opening Settings is exactly when a
        // user wonders about updates, so don't make them hunt the manual button.
        if (System.currentTimeMillis() - settingsStore.lastUpdateCheckMs > updateCheckThrottleMs) {
            checkForAppUpdate(manual = false)
        }
        panel.addView(
            pillButton().apply {
                text = "Check for updates"
                setOnClickListener { checkForAppUpdate(manual = true) }
            },
        )

        // AlpBrowser — the companion app, installed/opened/updated from here with the same flow.
        panel.addView(sectionLabel("AlpBrowser"))
        browserStatusText = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF8B93A1.toInt())
            text = browserStatusLine()
        }
        panel.addView(browserStatusText)
        if (BrowserInstall.isInstalled(this)) {
            panel.addView(
                pillButton().apply {
                    text = "Open AlpBrowser"
                    setOnClickListener { openBrowserApp() }
                },
            )
            panel.addView(
                pillButton().apply {
                    text = "Update AlpBrowser"
                    setOnClickListener { checkForBrowserUpdate(manual = true) }
                },
            )
            // Surface a waiting browser update when opening About, just like the app's own check.
            if (System.currentTimeMillis() - settingsStore.lastBrowserCheckMs > updateCheckThrottleMs) {
                checkForBrowserUpdate(manual = false)
            }
        } else {
            panel.addView(
                pillButton().apply {
                    text = "Install AlpBrowser"
                    setOnClickListener { checkForBrowserUpdate(manual = true) }
                },
            )
            panel.addView(devNote("Downloads the latest signed AlpBrowser release and installs it as a separate app."))
        }
    
}
