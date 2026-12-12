package com.alpdroid.app

import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings -> Devices. The category is a thin entry point and fillDevices() builds the screen, so
 * both moved here together.
 */
internal fun MainActivity.buildDevicesCategory(panel: LinearLayout) {
    devicesPanel = panel
    fillDevices(panel, rescan = true)
}

internal fun MainActivity.fillDevices(panel: LinearLayout, rescan: Boolean = false) {
    // The Activity, captured so lambdas below can reach it.
    val activity = this
    panel.removeAllViews()
    panel.addView(pillButton().apply { text = "Refresh"; setOnClickListener { fillDevices(panel, rescan = true) } })
    panel.addView(guideLink("Devices"))
    panel.addView(devNote("Scanning hardware…"))
    val ticket = ++devicesTicket
    val appCtx = applicationContext
    (application as AlpineTermApp).backgroundExecutor.execute {
        val drives = runCatching { DeviceInfo.removableDrives(appCtx) }.getOrDefault(emptyList())
        val data = DevicesData(
            summary = DeviceInfo.deviceSummary(appCtx),
            net = DeviceInfo.activeNetwork(appCtx),
            link = DeviceInfo.wifiLink(appCtx),
            ifaces = DeviceInfo.interfaces(),
            drives = drives,
            guestPaths = DeviceInfo.guestPaths(drives),
            storageGranted = StorageAccess.isGranted(appCtx),
            usb = DeviceInfo.usbDevices(appCtx),
            hasLocation = DeviceInfo.hasLocationPermission(activity),
            locationEnabled = DeviceInfo.locationEnabled(appCtx),
            wifi = if (DeviceInfo.hasLocationPermission(activity)) DeviceInfo.wifiScan(appCtx, rescan) else emptyList(),
        )
        mainHandler.post {
            // The panel may have been rebuilt (another Refresh, category switch) while the
            // scan was in flight — never render into a panel that isn't current anymore.
            if (isFinishing || isDestroyed || devicesPanel !== panel || ticket != devicesTicket) return@post
            renderDevices(panel, data)
        }
    }
}
