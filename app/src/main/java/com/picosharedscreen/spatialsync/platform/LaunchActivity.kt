package com.picosharedscreen.spatialsync.platform

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.picosharedscreen.spatialsync.sync.CinemaAudioMode
import com.picosharedscreen.spatialsync.sync.CinemaDimLevel
import com.picosharedscreen.spatialsync.sync.CinemaPrimaryTab
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.InstalledAppCatalog
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.RoomCodeCodec
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState

class LaunchActivity : SpatialLaunchActivity() {
    private val spatialData = "com.picovr.permission.SPATIAL_DATA"

    private fun refreshPermission() {
        SyncState.spatialDataGranted = checkSelfPermission(spatialData) == PackageManager.PERMISSION_GRANTED
    }

    override fun onResume() {
        super.onResume()
        refreshPermission()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 6202) {
            refreshPermission()
            if (!SyncState.spatialDataGranted) SyncState.showToast("未授权空间数据，将使用眼前巨幕")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyLaunchIntent(intent)
        super.onCreate(savedInstanceState)
        refreshPermission()
        if (!SyncState.spatialDataGranted && savedInstanceState == null &&
            !shouldShowRequestPermissionRationale(spatialData)) {
            requestPermissions(arrayOf(spatialData), 6202)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyLaunchIntent(intent)
    }

    private fun applyLaunchIntent(intent: Intent?) {
        // Command-line overrides are for the debug verification harness only.
        if (intent == null || applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        intent.getStringExtra("role")?.lowercase()?.let {
            if (it == "sender" || it == "receiver") {
                if (it == "receiver") CinemaSession.browse() else CinemaSession.host()
                SyncState.primaryTab = if (it == "receiver") CinemaPrimaryTab.WATCHING else CinemaPrimaryTab.LIVING_CINEMA
                SyncState.deviceDisplayName = if (it == "receiver") "同看者" else "放映设备"
            }
        }
        if (intent.getStringExtra("tab")?.lowercase() in listOf("join", "viewer", "receiver")) {
            CinemaSession.browse()
        }
        intent.getStringExtra("display_name")?.takeIf { it.isNotBlank() }?.let {
            SyncState.deviceDisplayName = it.take(24)
        }
        intent.getStringExtra("room_name")?.takeIf { it.isNotBlank() }?.let {
            SyncState.roomName = it.take(24)
        }
        intent.getStringExtra("room")?.takeIf { it.length == 36 }?.let {
            SyncState.roomId = it
            SyncState.roomCode = RoomCodeCodec.shortCodeFromRoomUuid(it)
        }
        intent.getStringExtra("room_code")?.filter { it.isDigit() }?.takeIf { it.length in 4..6 }?.let {
            SyncState.roomCode = it
            if (intent.getStringExtra("room").isNullOrBlank()) {
                SyncState.roomId = RoomCodeCodec.roomUuidFromCode(it)
            }
        }
        val explicitHost = intent.getStringExtra("hub_host") ?: intent.getStringExtra("host")
        if (!explicitHost.isNullOrBlank()) {
            SyncState.hubHost = explicitHost
            SyncState.useEmbeddedHub = false
        }
        val port = intent.getIntExtra("hub_port", intent.getIntExtra("port", 0))
        if (port in 1..65535) {
            SyncState.hubPort = port
            SyncState.useEmbeddedHub = false
        }
        if (intent.hasExtra("embedded_hub")) {
            SyncState.useEmbeddedHub = intent.getBooleanExtra("embedded_hub", true)
        }
        if (intent.hasExtra("autostart")) {
            SyncState.autostart = intent.getBooleanExtra("autostart", false)
        }
        if (intent.hasExtra("open_window")) {
            SyncState.autoOpenSharedWindow = intent.getBooleanExtra("open_window", false)
        }
        intent.getStringExtra("tab")?.lowercase()?.let { t ->
            when (t) {
                "cinema", "living", "movie" -> {
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.LIVING_CINEMA
                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                    SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
                }
                "join", "viewer", "receiver" -> {
                    CinemaSession.browse()
                    SyncState.primaryTab = CinemaPrimaryTab.WATCHING
                }
                "desktop", "cast", "pc" -> {
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                    SyncState.openSourceTab = OpenSourceTab.DESKTOP_CAST
                }
                "headset", "web", "media" -> {
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                    SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
                }
                "enterprise", "vd", "tob" -> {
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.ENTERPRISE_VD
                    SyncState.openSourceTab = OpenSourceTab.ENTERPRISE_VD
                }
            }
        }
        if (SyncState.role == "receiver" && (intent.hasExtra("room") || intent.hasExtra("room_code"))) {
            SyncState.beginViewerConnection()
        }
        intent.getStringExtra("dim")?.lowercase()?.let { d ->
            SyncState.cinemaDimLevel = when (d) {
                "soft", "cinema" -> CinemaDimLevel.CINEMA_SOFT
                "dark", "theater" -> CinemaDimLevel.THEATER_DARK
                else -> CinemaDimLevel.BRIGHT
            }
        }
        intent.getStringExtra("audio_mode")?.lowercase()?.let { m ->
            SyncState.cinemaAudioMode = when (m) {
                "anti_echo", "host_only" -> CinemaAudioMode.HOST_SPEAKER_ONLY
                "muted" -> CinemaAudioMode.LOCAL_MUTED
                else -> CinemaAudioMode.BOTH_HEADPHONES
            }
        }
        intent.getStringExtra("pkg")?.takeIf { it.isNotBlank() }?.let { pkg ->
            if (SyncState.installedApps.isEmpty()) {
                SyncState.installedApps = InstalledAppCatalog.loadInstalledApps(applicationContext)
            }
            SyncState.installedApps.firstOrNull { it.packageName == pkg }?.let {
                SyncState.selectInstalledApp(it)
            }
        }
        intent.getStringExtra("url")?.takeIf { it.isNotBlank() }?.let { url ->
            SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
            SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
            SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
            SyncState.webUrlInput = url
            SyncState.webCurrentUrl = url
        }
        intent.getStringExtra("cmd")?.takeIf { it.isNotBlank() }?.let {
            SyncState.issueCommand(it)
        }
        Log.i(
            SYNC_TAG,
            "LAUNCH_CONFIG role=${SyncState.role} tab=${SyncState.primaryTab} room=${SyncState.roomId} code=${SyncState.roomCode} " +
                "embedded=${SyncState.useEmbeddedHub} hub=${SyncState.hubHost}:${SyncState.hubPort} autostart=${SyncState.autostart}"
        )
    }
}
