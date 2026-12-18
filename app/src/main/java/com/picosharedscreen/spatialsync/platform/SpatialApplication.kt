package com.picosharedscreen.spatialsync.platform

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import com.pico.spatial.ui.foundation.dsl.launch
import com.picosharedscreen.spatialsync.mainApp
import com.picosharedscreen.spatialsync.sync.ACTION_CONTROL
import com.picosharedscreen.spatialsync.sync.CinemaAudioMode
import com.picosharedscreen.spatialsync.sync.CinemaDimLevel
import com.picosharedscreen.spatialsync.sync.CinemaPrimaryTab
import com.picosharedscreen.spatialsync.sync.CinemaReactionKind
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.InstalledAppCatalog
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SizePreset
import com.picosharedscreen.spatialsync.sync.SyncState
import com.picosharedscreen.spatialsync.sync.ViewerDisplayMode

class SpatialApplication : Application() {
    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val cmd = intent.getStringExtra("cmd")?.trim() ?: return
            val ctx = context ?: this@SpatialApplication
            Log.i(SYNC_TAG, "CONTROL_BROADCAST cmd=$cmd")
            when (cmd) {
                "switch_tab" -> {
                    when (intent.getStringExtra("tab")?.lowercase()) {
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

                // Living-Room Cinema core commands
                "play_demo" -> {
                    val wallIndex = intent.getIntExtra("wall_index", -1)
                    val autoCast = intent.getBooleanExtra("cast", true)
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.LIVING_CINEMA
                    NativeVideoSyncPlayer.loadBundledDemoAsHost(ctx)
                    if (autoCast) {
                        SyncState.issueCommand("minimize_hub")
                        SyncState.issueCommand("cast_wall", argInt = wallIndex)
                    }
                }
                "set_dim" -> {
                    val level = when (intent.getStringExtra("level")?.lowercase()) {
                        "soft", "cinema" -> CinemaDimLevel.CINEMA_SOFT
                        "dark", "theater" -> CinemaDimLevel.THEATER_DARK
                        else -> CinemaDimLevel.BRIGHT
                    }
                    SyncState.cinemaDimLevel = level
                }
                "cycle_dim" -> {
                    val vals = CinemaDimLevel.entries
                    SyncState.cinemaDimLevel = vals[(vals.indexOf(SyncState.cinemaDimLevel) + 1) % vals.size]
                }
                "set_audio_mode" -> {
                    val mode = when (intent.getStringExtra("mode")?.lowercase()) {
                        "anti_echo", "host_only" -> CinemaAudioMode.HOST_SPEAKER_ONLY
                        "muted" -> CinemaAudioMode.LOCAL_MUTED
                        else -> CinemaAudioMode.BOTH_HEADPHONES
                    }
                    NativeVideoSyncPlayer.setAudioMode(mode)
                }
                "toggle_mute" -> NativeVideoSyncPlayer.toggleLocalMute()
                "send_reaction" -> {
                    val kind = runCatching {
                        CinemaReactionKind.valueOf((intent.getStringExtra("kind") ?: "LOVE").uppercase())
                    }.getOrDefault(CinemaReactionKind.LOVE)
                    SyncState.issueCommand("send_reaction", argStr = kind.name)
                }
                "partner_co_control" -> {
                    val action = intent.getStringExtra("action") ?: "toggle"
                    val deltaMs = intent.getIntExtra("delta_ms", 0)
                    SyncState.issueCommand("partner_co_control", argStr = action, argInt = deltaMs)
                }
                "viewer_personal_theater" -> {
                    val enable = intent.getBooleanExtra("enable", true)
                    SyncState.viewerPersonalPinned = enable
                    SyncState.viewerDisplayMode = if (enable) ViewerDisplayMode.PERSONAL_THEATER else ViewerDisplayMode.ROOM_ALIGNED
                }
                "viewer_manual_align" -> {
                    val enable = intent.getBooleanExtra("enable", !SyncState.viewerManualAlignActive)
                    SyncState.viewerManualAlignActive = enable
                }
                "leave_room" -> CinemaSession.leave()
                // Secondary casting routes (Desktop / Web / Local Doc / Enterprise)
                "cast_desktop_wall" -> {
                    val wallIndex = intent.getIntExtra("wall_index", -1)
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                    SyncState.openSourceTab = OpenSourceTab.DESKTOP_CAST
                    SyncState.issueCommand("minimize_hub")
                    SyncState.issueCommand("cast_wall", argInt = wallIndex)
                }
                "open_url" -> {
                    val url = intent.getStringExtra("url") ?: "https://developer.picoxr.com"
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                    SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
                    OwnVirtualDisplayHost.loadUrl(url)
                }
                "cast_web_wall" -> {
                    val url = intent.getStringExtra("url")
                    val wallIndex = intent.getIntExtra("wall_index", -1)
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                    SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
                    if (!url.isNullOrBlank()) OwnVirtualDisplayHost.loadUrl(url)
                    SyncState.issueCommand("minimize_hub")
                    SyncState.issueCommand("cast_wall", argInt = wallIndex)
                }
                "web_scroll" -> OwnVirtualDisplayHost.scrollWebBy(intent.getIntExtra("dy", 260))
                "web_action" -> OwnVirtualDisplayHost.navigateAction(intent.getStringExtra("action") ?: "reload")
                "pick_document" -> DocumentPickActivity.openPicker(ctx, intent.getStringExtra("filter") ?: "all")
                "play_video_url" -> {
                    val url = intent.getStringExtra("url") ?: SyncState.nativeVideoUrlInput
                    val title = intent.getStringExtra("title")
                    val wallIndex = intent.getIntExtra("wall_index", -1)
                    val autoCast = intent.getBooleanExtra("cast", true)
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.LIVING_CINEMA
                    NativeVideoSyncPlayer.loadNetworkUrlAsHost(ctx, url, title)
                    if (autoCast) {
                        SyncState.issueCommand("minimize_hub")
                        SyncState.issueCommand("cast_wall", argInt = wallIndex)
                    }
                }
                "video_toggle" -> NativeVideoSyncPlayer.togglePlayPause()
                "video_play" -> NativeVideoSyncPlayer.play()
                "video_pause" -> NativeVideoSyncPlayer.pause()
                "video_restart" -> NativeVideoSyncPlayer.restart()
                "video_seek" -> NativeVideoSyncPlayer.seekTo(intent.getLongExtra("pos_ms", 0L), bumpEpoch = true)
                "video_seek_by" -> NativeVideoSyncPlayer.seekBy(intent.getLongExtra("delta_ms", 10_000L))
                "video_rate" -> NativeVideoSyncPlayer.setPlaybackRate(intent.getFloatExtra("rate", 1.0f))

                "refresh_apps" -> {
                    val apps = InstalledAppCatalog.loadInstalledApps(ctx)
                    SyncState.installedApps = apps
                    if (SyncState.selectedApp == null && apps.isNotEmpty()) SyncState.selectedApp = apps.first()
                    EnterpriseVirtualDisplayManager.probeAndBind(ctx)
                    SyncState.showToast("已刷新状态")
                }
                "share_enterprise_wall" -> {
                    val pkg = intent.getStringExtra("pkg") ?: SyncState.selectedApp?.packageName
                    val wallIndex = intent.getIntExtra("wall_index", -1)
                    if (SyncState.installedApps.isEmpty()) SyncState.installedApps = InstalledAppCatalog.loadInstalledApps(ctx)
                    val app = if (!pkg.isNullOrBlank()) {
                        SyncState.installedApps.firstOrNull { it.packageName == pkg }
                    } else SyncState.selectedApp
                    if (app != null) {
                        SyncState.selectInstalledApp(app)
                        if (EnterpriseVirtualDisplayManager.startAppInVirtualDisplay(ctx, app)) {
                            SyncState.issueCommand("minimize_hub")
                            SyncState.issueCommand("cast_wall", argInt = wallIndex)
                        }
                    }
                }
                "enterprise_back" -> EnterpriseVirtualDisplayManager.injectBackKey()

                // Spatial casting, wall placement, drag & scale (Host A)
                "cast_wall" -> SyncState.issueCommand("cast_wall", argInt = intent.getIntExtra("wall_index", -1))
                "cast_floating" -> SyncState.issueCommand("cast_floating")
                "wall_picker" -> {
                    val enable = intent.getBooleanExtra("enable", !SyncState.wallPickerActive)
                    SyncState.issueCommand("wall_picker", argInt = if (enable) 1 else 0)
                }
                "drag_host" -> {
                    val dx = intent.getFloatExtra("dx", 0f)
                    val dy = intent.getFloatExtra("dy", 0f)
                    val dz = intent.getFloatExtra("dz", 0f)
                    val release = intent.getBooleanExtra("release", true)
                    SyncState.issueCommand("drag_host", argInt = if (release) 1 else 0, dx = dx, dy = dy, dz = dz)
                }
                "scale_host" -> {
                    val factor = intent.getFloatExtra("scale", 1f)
                    val widthM = intent.getFloatExtra("width_m", 0f)
                    SyncState.issueCommand("scale_host", dx = widthM, scale = factor)
                }
                "detach_wall" -> SyncState.issueCommand("detach_wall")
                "stop_share" -> SyncState.issueCommand("stop_share")
                "doc_page" -> SyncState.issueCommand("doc_page", argInt = intent.getIntExtra("delta", 1))

                // Viewer B personal clone
                "clone_create" -> SyncState.issueCommand("clone_create")
                "clone_drag" -> SyncState.issueCommand(
                    "clone_drag",
                    dx = intent.getFloatExtra("dx", 0f),
                    dy = intent.getFloatExtra("dy", 0f),
                    dz = intent.getFloatExtra("dz", 0f)
                )
                "clone_scale" -> SyncState.issueCommand(
                    "clone_scale",
                    dx = intent.getFloatExtra("width_m", 0f),
                    scale = intent.getFloatExtra("scale", 1f)
                )
                "clone_freeze" -> SyncState.issueCommand("clone_freeze")
                "clone_recenter" -> SyncState.issueCommand("clone_recenter")
                "clone_restore" -> SyncState.issueCommand("clone_restore")

                "mesh_probe" -> if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    SyncState.issueCommand("mesh_probe", argInt = intent.getIntExtra("seconds", 10))
                }
                "show_hub" -> SyncState.issueCommand("show_hub")
                "minimize_hub" -> SyncState.issueCommand("minimize_hub")
                "role_sender" -> {
                    CinemaSession.host()
                    SyncState.primaryTab = CinemaPrimaryTab.LIVING_CINEMA
                }
                "role_receiver" -> {
                    CinemaSession.browse()
                    SyncState.primaryTab = CinemaPrimaryTab.WATCHING
                }
                "resize_compact" -> {
                    SyncState.sizePreset = SizePreset.COMPACT
                    SyncState.issueCommand("scale_host", dx = SizePreset.COMPACT.widthMeters)
                }
                "resize_standard" -> {
                    SyncState.sizePreset = SizePreset.STANDARD
                    SyncState.issueCommand("scale_host", dx = SizePreset.STANDARD.widthMeters)
                }
                "resize_wide" -> {
                    SyncState.sizePreset = SizePreset.WIDE
                    SyncState.issueCommand("scale_host", dx = SizePreset.WIDE.widthMeters)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val isDebuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) {
            registerReceiver(
                controlReceiver,
                IntentFilter(ACTION_CONTROL),
                Context.RECEIVER_EXPORTED
            )
        } else {
            registerReceiver(
                controlReceiver,
                IntentFilter(ACTION_CONTROL),
                Context.RECEIVER_NOT_EXPORTED
            )
        }
        launch(::mainApp)
    }
}
