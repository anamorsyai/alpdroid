package com.alpdroid.app

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ActivityCompat

/**
 * Settings -> Devices. The category entry point, the scan, the model it produces and the screen
 * that renders it all live here; only the Activity members they touch are `internal`.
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

internal data class DevicesData(
    val summary: List<Pair<String, String>>,
    val net: DeviceInfo.ActiveNet?,
    val link: DeviceInfo.WifiLink?,
    val ifaces: List<DeviceInfo.Iface>,
    val drives: List<DeviceInfo.Drive>,
    val guestPaths: Map<DeviceInfo.Drive, String>,
    val storageGranted: Boolean,
    val usb: List<DeviceInfo.Usb>,
    val hasLocation: Boolean,
    val locationEnabled: Boolean,
    val wifi: List<DeviceInfo.Wifi>,
)

internal var devicesTicket = 0


internal fun renderDevices(panel: LinearLayout, data: DevicesData) {
    panel.removeAllViews()
    val ok = 0xFF3ED0B8.toInt()
    val warn = 0xFFE5A94B.toInt()
    val bad = 0xFFE5534B.toInt()

    panel.addView(pillButton().apply { text = "Refresh"; setOnClickListener { fillDevices(panel, rescan = true) } })
    panel.addView(guideLink("Devices"))


    panel.addView(sectionLabel("This phone"))
    panel.addView(devCard("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}", lines = data.summary))

    panel.addView(sectionLabel("Active connection"))
    val net = data.net
    if (net == null) {
        panel.addView(devCard("Offline", chips = listOf("no network" to bad)))
    } else {
        val link = if (net.transport == "Wi-Fi") data.link else null
        panel.addView(
            devCard(
                net.transport,
                chips = listOf(
                    (if (net.validated) "internet OK" else "no internet") to (if (net.validated) ok else warn),
                ) + (if (net.metered) listOf("metered" to warn) else emptyList()),
                lines = buildList {
                    link?.let {
                        add("Network" to it.ssid)
                        add("Signal" to "${it.rssi} dBm (${signalLabel(it.rssi)})")
                        add("Link speed" to "${it.speedMbps} Mbps • ${it.band}")
                    }
                    net.gateway?.let { add("Gateway" to it) }
                    if (net.dns.isNotEmpty()) add("DNS" to net.dns.joinToString("\n"))
                    if (net.downKbps > 0) add("Est. speed" to "↓ ${net.downKbps / 1000} Mbps  ↑ ${net.upKbps / 1000} Mbps")
                },
            ),
        )
    }

    panel.addView(sectionLabel("Network adapters"))
    val ifaces = data.ifaces
    if (ifaces.isEmpty()) panel.addView(devNote("No adapters reported."))
    ifaces.forEach { i ->
        panel.addView(
            devCard(
                "${i.name}  •  ${i.kind}",
                chips = listOf((if (i.up) "up" else "down") to (if (i.up) ok else 0xFF8B93A1.toInt())),
                lines = buildList {
                    i.addresses.forEach { a -> add((if (a.contains(':')) "IPv6" else "IPv4") to a) }
                    if (i.mtu > 0) add("MTU" to "${i.mtu}")
                    if (i.rxBytes >= 0) add("Traffic" to "↓ ${DeviceInfo.humanBytes(i.rxBytes)}   ↑ ${DeviceInfo.humanBytes(i.txBytes.coerceAtLeast(0))}")
                },
            ),
        )
    }

    panel.addView(sectionLabel("Drives (SD card / USB flash)"))
    val drives = data.drives
    val guestPaths = data.guestPaths
    if (drives.isEmpty()) panel.addView(devNote("None detected. Plug in an SD card or USB drive (OTG); only drives Android itself can mount appear here."))
    drives.forEach { d ->
        val used = d.totalBytes - d.freeBytes
        panel.addView(
            devCard(
                d.label,
                chips = listOf((if (d.mounted) "mounted" else "not mounted") to (if (d.mounted) ok else warn)),
                barPercent = if (d.mounted && d.totalBytes > 0) (used * 100 / d.totalBytes).toInt() else null,
                lines = buildList {
                    if (d.mounted) {
                        add("Space" to "${DeviceInfo.humanBytes(d.freeBytes)} free of ${DeviceInfo.humanBytes(d.totalBytes)}")
                        add("In terminal" to "${guestPaths[d] ?: "/mnt/${d.mountName}"}  (new tabs)")
                        add("Android path" to "${d.path}")
                    } else add("Status" to "Unavailable to the terminal")
                    d.uuid?.let { add("UUID" to it) }
                },
            ),
        )
    }
    if (drives.isNotEmpty() && !data.storageGranted) panel.addView(devNote("Grant all-files access (Backup & Storage) to use drives inside the terminal."))

    panel.addView(sectionLabel("USB devices"))
    val usb = data.usb
    if (usb.isEmpty()) panel.addView(devNote("None attached (needs an OTG cable/adapter)."))
    usb.forEach { u ->
        panel.addView(
            devCard(
                u.title,
                chips = listOf(u.kind to ok, (if (u.hasPermission) "access granted" else "no access") to (if (u.hasPermission) ok else warn)),
                lines = u.details,
            ),
        )
        if (!u.hasPermission) panel.addView(pillButton().apply { text = "Grant access to ${u.id}"; setOnClickListener { DeviceInfo.requestUsbPermission(this@MainActivity, u.device) } })
    }
    if (usb.isNotEmpty()) panel.addView(devNote("Lists devices and requests Android's per-device access. Formatting and flashing aren't supported yet."))

    panel.addView(sectionLabel("Wi-Fi networks nearby"))
    if (!data.hasLocation) {
        panel.addView(devNote("Android requires the location permission to list Wi-Fi networks."))
        panel.addView(pillButton().apply {
            text = "Allow & scan"
            setOnClickListener { ActivityCompat.requestPermissions(this@MainActivity, arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION), LOCATION_PERMISSION_REQUEST_CODE) }
        })
    } else {
        val wifi = data.wifi
        if (wifi.isEmpty()) {
            panel.addView(
                devNote(
                    if (!data.locationEnabled) "Location services are switched off — Android returns no Wi-Fi results until they're on (Settings → Location)."
                    else "No results yet — Android throttles scans to a few every couple of minutes. This refreshes on its own.",
                ),
            )
        }
        wifi.take(20).forEach { w ->
            panel.addView(
                devCard(
                    w.ssid,
                    chips = (if (w.connected) listOf("connected" to ok) else emptyList()) +
                        listOf(w.security to (if (w.security == "Open") warn else 0xFF8B93A1.toInt())),
                    lines = listOf(
                        "Signal" to "${w.level} dBm (${signalLabel(w.level)})",
                        "Band" to "${w.band}${if (w.channel > 0) " • channel ${w.channel}" else ""}",
                    ),
                ),
            )
        }
        panel.addView(pillButton().apply { text = "Connect… (Android Wi-Fi settings)"; setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } })
        panel.addView(devNote("Connections are made in Android's Wi-Fi settings."))
    }
}

internal fun MainActivity.renderDevices(panel: LinearLayout, data: DevicesData) {
    panel.removeAllViews()
    val ok = 0xFF3ED0B8.toInt()
    val warn = 0xFFE5A94B.toInt()
    val bad = 0xFFE5534B.toInt()

    panel.addView(pillButton().apply { text = "Refresh"; setOnClickListener { fillDevices(panel, rescan = true) } })
    panel.addView(guideLink("Devices"))


    panel.addView(sectionLabel("This phone"))
    panel.addView(devCard("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}", lines = data.summary))

    panel.addView(sectionLabel("Active connection"))
    val net = data.net
    if (net == null) {
        panel.addView(devCard("Offline", chips = listOf("no network" to bad)))
    } else {
        val link = if (net.transport == "Wi-Fi") data.link else null
        panel.addView(
            devCard(
                net.transport,
                chips = listOf(
                    (if (net.validated) "internet OK" else "no internet") to (if (net.validated) ok else warn),
                ) + (if (net.metered) listOf("metered" to warn) else emptyList()),
                lines = buildList {
                    link?.let {
                        add("Network" to it.ssid)
                        add("Signal" to "${it.rssi} dBm (${signalLabel(it.rssi)})")
                        add("Link speed" to "${it.speedMbps} Mbps • ${it.band}")
                    }
                    net.gateway?.let { add("Gateway" to it) }
                    if (net.dns.isNotEmpty()) add("DNS" to net.dns.joinToString("\n"))
                    if (net.downKbps > 0) add("Est. speed" to "↓ ${net.downKbps / 1000} Mbps  ↑ ${net.upKbps / 1000} Mbps")
                },
            ),
        )
    }

    panel.addView(sectionLabel("Network adapters"))
    val ifaces = data.ifaces
    if (ifaces.isEmpty()) panel.addView(devNote("No adapters reported."))
    ifaces.forEach { i ->
        panel.addView(
            devCard(
                "${i.name}  •  ${i.kind}",
                chips = listOf((if (i.up) "up" else "down") to (if (i.up) ok else 0xFF8B93A1.toInt())),
                lines = buildList {
                    i.addresses.forEach { a -> add((if (a.contains(':')) "IPv6" else "IPv4") to a) }
                    if (i.mtu > 0) add("MTU" to "${i.mtu}")
                    if (i.rxBytes >= 0) add("Traffic" to "↓ ${DeviceInfo.humanBytes(i.rxBytes)}   ↑ ${DeviceInfo.humanBytes(i.txBytes.coerceAtLeast(0))}")
                },
            ),
        )
    }

    panel.addView(sectionLabel("Drives (SD card / USB flash)"))
    val drives = data.drives
    val guestPaths = data.guestPaths
    if (drives.isEmpty()) panel.addView(devNote("None detected. Plug in an SD card or USB drive (OTG); only drives Android itself can mount appear here."))
    drives.forEach { d ->
        val used = d.totalBytes - d.freeBytes
        panel.addView(
            devCard(
                d.label,
                chips = listOf((if (d.mounted) "mounted" else "not mounted") to (if (d.mounted) ok else warn)),
                barPercent = if (d.mounted && d.totalBytes > 0) (used * 100 / d.totalBytes).toInt() else null,
                lines = buildList {
                    if (d.mounted) {
                        add("Space" to "${DeviceInfo.humanBytes(d.freeBytes)} free of ${DeviceInfo.humanBytes(d.totalBytes)}")
                        add("In terminal" to "${guestPaths[d] ?: "/mnt/${d.mountName}"}  (new tabs)")
                        add("Android path" to "${d.path}")
                    } else add("Status" to "Unavailable to the terminal")
                    d.uuid?.let { add("UUID" to it) }
                },
            ),
        )
    }
    if (drives.isNotEmpty() && !data.storageGranted) panel.addView(devNote("Grant all-files access (Backup & Storage) to use drives inside the terminal."))

    panel.addView(sectionLabel("USB devices"))
    val usb = data.usb
    if (usb.isEmpty()) panel.addView(devNote("None attached (needs an OTG cable/adapter)."))
    usb.forEach { u ->
        panel.addView(
            devCard(
                u.title,
                chips = listOf(u.kind to ok, (if (u.hasPermission) "access granted" else "no access") to (if (u.hasPermission) ok else warn)),
                lines = u.details,
            ),
        )
        if (!u.hasPermission) panel.addView(pillButton().apply { text = "Grant access to ${u.id}"; setOnClickListener { DeviceInfo.requestUsbPermission(this@MainActivity, u.device) } })
    }
    if (usb.isNotEmpty()) panel.addView(devNote("Lists devices and requests Android's per-device access. Formatting and flashing aren't supported yet."))

    panel.addView(sectionLabel("Wi-Fi networks nearby"))
    if (!data.hasLocation) {
        panel.addView(devNote("Android requires the location permission to list Wi-Fi networks."))
        panel.addView(pillButton().apply {
            text = "Allow & scan"
            setOnClickListener { ActivityCompat.requestPermissions(this@MainActivity, arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION), LOCATION_PERMISSION_REQUEST_CODE) }
        })
    } else {
        val wifi = data.wifi
        if (wifi.isEmpty()) {
            panel.addView(
                devNote(
                    if (!data.locationEnabled) "Location services are switched off — Android returns no Wi-Fi results until they're on (Settings → Location)."
                    else "No results yet — Android throttles scans to a few every couple of minutes. This refreshes on its own.",
                ),
            )
        }
        wifi.take(20).forEach { w ->
            panel.addView(
                devCard(
                    w.ssid,
                    chips = (if (w.connected) listOf("connected" to ok) else emptyList()) +
                        listOf(w.security to (if (w.security == "Open") warn else 0xFF8B93A1.toInt())),
                    lines = listOf(
                        "Signal" to "${w.level} dBm (${signalLabel(w.level)})",
                        "Band" to "${w.band}${if (w.channel > 0) " • channel ${w.channel}" else ""}",
                    ),
                ),
            )
        }
        panel.addView(pillButton().apply { text = "Connect… (Android Wi-Fi settings)"; setOnClickListener { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } })
        panel.addView(devNote("Connections are made in Android's Wi-Fi settings."))
    }
                }
