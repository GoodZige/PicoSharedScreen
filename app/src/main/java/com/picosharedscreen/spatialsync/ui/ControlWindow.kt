package com.picosharedscreen.spatialsync.ui

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleableChip
import com.pico.spatial.ui.design.icons.PicoIcons
import com.pico.spatial.ui.design.icons.outlined.ArrowDown
import com.pico.spatial.ui.design.icons.outlined.ArrowEllipse
import com.pico.spatial.ui.design.icons.outlined.ArrowLeft
import com.pico.spatial.ui.design.icons.outlined.ArrowRight
import com.pico.spatial.ui.design.icons.outlined.ArrowUp
import com.pico.spatial.ui.design.icons.outlined.Check
import com.pico.spatial.ui.design.icons.outlined.Collapse
import com.pico.spatial.ui.design.icons.outlined.Computer
import com.pico.spatial.ui.design.icons.outlined.Cube
import com.pico.spatial.ui.design.icons.outlined.Expand
import com.pico.spatial.ui.design.icons.outlined.FolderPlus
import com.pico.spatial.ui.design.icons.outlined.Grid
import com.pico.spatial.ui.design.icons.outlined.Headphone
import com.pico.spatial.ui.design.icons.outlined.Hmd
import com.pico.spatial.ui.design.icons.outlined.Link
import com.pico.spatial.ui.design.icons.outlined.Lock
import com.pico.spatial.ui.design.icons.outlined.Minus
import com.pico.spatial.ui.design.icons.outlined.Parameter
import com.pico.spatial.ui.design.icons.outlined.PeopleCircle
import com.pico.spatial.ui.design.icons.outlined.Phone
import com.pico.spatial.ui.design.icons.outlined.Planet
import com.pico.spatial.ui.design.icons.outlined.PlayerNext
import com.pico.spatial.ui.design.icons.outlined.PlayerPause
import com.pico.spatial.ui.design.icons.outlined.PlayerPlay
import com.pico.spatial.ui.design.icons.outlined.PlayerPrevious
import com.pico.spatial.ui.design.icons.outlined.Plus
import com.pico.spatial.ui.design.icons.outlined.ShareScreen
import com.pico.spatial.ui.design.icons.outlined.ShareStop
import com.pico.spatial.ui.design.icons.outlined.Stack
import com.pico.spatial.ui.design.icons.outlined.Tv
import com.pico.spatial.ui.design.icons.outlined.Undo
import com.pico.spatial.ui.design.icons.outlined.Wifi
import com.pico.spatial.ui.design.windows.TabBar
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.picosharedscreen.spatialsync.platform.DocumentPickActivity
import com.picosharedscreen.spatialsync.platform.EnterpriseVirtualDisplayManager
import com.picosharedscreen.spatialsync.platform.NativeVideoSyncPlayer
import com.picosharedscreen.spatialsync.platform.OwnVirtualDisplayHost
import com.picosharedscreen.spatialsync.sync.AppCategory
import com.picosharedscreen.spatialsync.sync.CinemaAudioMode
import com.picosharedscreen.spatialsync.sync.CinemaDimLevel
import com.picosharedscreen.spatialsync.sync.CinemaPrimaryTab
import com.picosharedscreen.spatialsync.sync.CinemaReactionKind
import com.picosharedscreen.spatialsync.sync.CloneLifecycle
import com.picosharedscreen.spatialsync.platform.CinemaSession
import com.picosharedscreen.spatialsync.sync.EnterpriseVdState
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.InstalledAppCatalog
import com.picosharedscreen.spatialsync.sync.InstalledPicoApp
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.PlacementMode
import com.picosharedscreen.spatialsync.sync.STAGE_ID
import com.picosharedscreen.spatialsync.sync.STUDIO_HUB_WINDOW_ID
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SizePreset
import com.picosharedscreen.spatialsync.sync.SyncState
import com.picosharedscreen.spatialsync.sync.ViewerDisplayMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CinemaSourcePane { PLAYBACK, PHONE_PUSH, NETWORK_URL }
private enum class MoreCastSubTab(val label: String) {
    DESKTOP("电脑单窗口"),
    WEB("开放网页"),
    DOC("PDF / 图片")
}

/**
 * Lightweight launcher entry hosted in DefaultWindowContainer using native PICO Spatial theme.
 */
@Composable
fun LauncherBootstrapContent() {
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    LaunchedEffect(Unit) {
        EnterpriseVirtualDisplayManager.probeAndBind(context)
        delay(180)
        if (!SyncState.stageOpen) {
            val res = navigator.openStage(STAGE_ID, style = StageStyle.Mixed)
            Log.i(SYNC_TAG, "STAGE_OPEN_RESULT role=${SyncState.role} result=$res")
            SyncState.stageOpen = true
        }
        delay(240)
        if (SyncState.autostart && SyncState.role == "receiver") {
            navigator.minimizeWindowContainer()
            SyncState.controlHubMinimized = true
        } else {
            navigator.openWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1", null)
            SyncState.controlHubMinimized = false
            delay(200)
            navigator.minimizeWindowContainer()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(PicoIcons.Outlined.Tv, contentDescription = null, tint = cs.labelPrimary, modifier = Modifier.size(40.dp))
            Text("客厅影院", style = typo.headlineSmall, color = cs.labelPrimary)
            Text("正在准备双人同空间巨幕...", style = typo.bodyMedium, color = cs.labelSecondary)
            Button(
                onClick = {
                    navigator.openWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1", null)
                    SyncState.controlHubMinimized = false
                },
                size = ButtonDefaults.Regular,
                colors = SpatialUi.primaryButtonColors()
            ) {
                Text("进入影院")
            }
        }
    }
}

/**
 * Main PICO OS 6 Spatial Living-Room Cinema Hub Window (980x620dp, pure frosted alabaster design).
 */
@Composable
fun ControlWindowContent() {
    val navigator = LocalSpatialNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = PicoTheme.colorScheme

    LaunchedEffect(Unit) {
        EnterpriseVirtualDisplayManager.probeAndBind(context)
        NativeVideoSyncPlayer.refreshAudioRouting(context)
    }

    suspend fun ensureStageOpen() {
        if (!SyncState.stageOpen) {
            val res = navigator.openStage(STAGE_ID, style = StageStyle.Mixed)
            Log.i(SYNC_TAG, "STAGE_OPEN_RESULT role=${SyncState.role} result=$res")
            SyncState.stageOpen = true
        }
    }

    fun startCinemaOrCast(castMode: PlacementMode, wallIndex: Int) {
        scope.launch {
            ensureStageOpen()
            val castCmd = if (castMode == PlacementMode.WALL) "cast_wall" else "cast_floating"
            when (SyncState.primaryTab) {
                CinemaPrimaryTab.LIVING_CINEMA -> {
                    CinemaSession.host()
                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                    SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
                    // Guarantee 1-click zero-failure living-room screening: auto-load bundled demo if nothing chosen yet!
                    if (!SyncState.nativeVideoPrepared &&
                        SyncState.nativeVideoRemoteUrl.isBlank() &&
                        SyncState.nativeVideoRemotePath.isBlank() &&
                        SyncState.localVideoUri == null
                    ) {
                        if (SyncState.nativeVideoUrlInput.isNotBlank()) {
                            NativeVideoSyncPlayer.loadNetworkUrlAsHost(context, SyncState.nativeVideoUrlInput)
                        } else {
                            NativeVideoSyncPlayer.loadBundledDemoAsHost(context)
                        }
                    }
                    SyncState.issueCommand("minimize_hub")
                    SyncState.issueCommand(castCmd, argInt = wallIndex)
                    SyncState.showToast("已开始放映")
                }
                CinemaPrimaryTab.MORE_CAST -> {
                    when (SyncState.openSourceTab) {
                        OpenSourceTab.DESKTOP_CAST -> {
                            SyncState.issueCommand("minimize_hub")
                            SyncState.issueCommand(castCmd, argInt = wallIndex)
                            SyncState.showToast(
                                if (SyncState.desktopCastStatus.active) "电脑窗口已投上客厅墙面"
                                else "墙面已就绪，请在电脑浏览器选择应用窗口"
                            )
                        }
                        else -> {
                            SyncState.issueCommand("minimize_hub")
                            SyncState.issueCommand(castCmd, argInt = wallIndex)
                            SyncState.showToast("已投放到客厅空间墙面")
                        }
                    }
                }
                CinemaPrimaryTab.ENTERPRISE_VD -> {
                    val app = SyncState.selectedApp
                    if (app == null) {
                        SyncState.showToast("请先选择一个本机 2D 应用")
                        return@launch
                    }
                    if (EnterpriseVirtualDisplayManager.startAppInVirtualDisplay(context, app)) {
                        SyncState.issueCommand("minimize_hub")
                        SyncState.issueCommand(castCmd, argInt = wallIndex)
                        SyncState.showToast("已启动并投墙：${app.label}")
                    }
                }
                CinemaPrimaryTab.WATCHING -> {}
            }
        }
    }

    // Native PICO OS 6 Floating Side TabBar Ornament (Enterprise tab shown ONLY on Enterprise OS!)
    TabBar {
        item(
            selected = SyncState.primaryTab == CinemaPrimaryTab.LIVING_CINEMA || SyncState.role == "receiver",
            onClick = {
                if (SyncState.role == "receiver") return@item
                SyncState.primaryTab = CinemaPrimaryTab.LIVING_CINEMA
                SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
                scope.launch { ensureStageOpen() }
            },
            mainContent = { Icon(PicoIcons.Outlined.Tv, contentDescription = "客厅放映", modifier = Modifier.size(22.dp)) },
            supportContent = { Text("客厅放映") }
        )
        item(
            selected = SyncState.primaryTab == CinemaPrimaryTab.MORE_CAST,
            onClick = {
                if (SyncState.role == "receiver") CinemaSession.leave()
                SyncState.primaryTab = CinemaPrimaryTab.MORE_CAST
                if (SyncState.openSourceTab == OpenSourceTab.HEADSET_APPS &&
                    SyncState.headsetContentMode == HeadsetContentMode.LOCAL_VIDEO
                ) {
                    SyncState.openSourceTab = OpenSourceTab.DESKTOP_CAST
                }
                scope.launch { ensureStageOpen() }
            },
            mainContent = { Icon(PicoIcons.Outlined.Computer, contentDescription = "更多投屏", modifier = Modifier.size(22.dp)) },
            supportContent = { Text("更多投屏") }
        )
        if (SyncState.isEnterpriseDevice()) {
            item(
                selected = SyncState.primaryTab == CinemaPrimaryTab.ENTERPRISE_VD,
                onClick = {
                    if (SyncState.role == "receiver") CinemaSession.leave()
                    SyncState.primaryTab = CinemaPrimaryTab.ENTERPRISE_VD
                    SyncState.openSourceTab = OpenSourceTab.ENTERPRISE_VD
                    scope.launch {
                        if (SyncState.installedApps.isEmpty()) {
                            SyncState.installedApps = withContext(Dispatchers.IO) { InstalledAppCatalog.loadInstalledApps(context) }
                        }
                        ensureStageOpen()
                    }
                },
                mainContent = { Icon(PicoIcons.Outlined.Grid, contentDescription = "企业虚拟屏", modifier = Modifier.size(22.dp)) },
                supportContent = { Text("企业虚拟屏") }
            )
        }
    }

    // Main Frosted Glass Window Content
    Column(
        modifier = Modifier
            .size(980.dp, 620.dp)
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PicoTopHeader(
            onMinimize = { SyncState.issueCommand("minimize_hub") }
        )

        AnimatedVisibility(visible = SyncState.toastMessage.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.fillSecondary)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).background(cs.passable, CircleShape))
                    Text(text = SyncState.toastMessage, style = PicoTheme.typography.bodySmall, color = cs.labelPrimary)
                }
                Text(
                    text = "关闭",
                    style = PicoTheme.typography.labelSmall,
                    color = cs.labelSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { SyncState.toastMessage = "" }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }

        when (SyncState.primaryTab) {
            CinemaPrimaryTab.LIVING_CINEMA -> {
                LivingCinemaHostWorkspace(
                    onStartScreening = { mode, wallIdx -> startCinemaOrCast(mode, wallIdx) },
                    onToggleWallPicker = {
                        scope.launch {
                            ensureStageOpen()
                            SyncState.issueCommand("wall_picker", argInt = if (SyncState.wallPickerActive) 0 else 1)
                        }
                    },
                    onStopShare = { SyncState.issueCommand("stop_share") }
                )
            }
            CinemaPrimaryTab.WATCHING -> {
                WatchingWorkspace(onEnsureStage = { scope.launch { ensureStageOpen() } })
            }
            CinemaPrimaryTab.MORE_CAST -> {
                MoreCastWorkspace(
                    onStartCasting = { mode, wallIdx -> startCinemaOrCast(mode, wallIdx) },
                    onToggleWallPicker = {
                        scope.launch {
                            ensureStageOpen()
                            SyncState.issueCommand("wall_picker", argInt = if (SyncState.wallPickerActive) 0 else 1)
                        }
                    },
                    onStopShare = { SyncState.issueCommand("stop_share") }
                )
            }
            CinemaPrimaryTab.ENTERPRISE_VD -> {
                EnterpriseVirtualDisplayWorkspace(
                    onStartCasting = { mode, wallIdx -> startCinemaOrCast(mode, wallIdx) },
                    onStopShare = { SyncState.issueCommand("stop_share") }
                )
            }
        }
    }
}

@Composable
private fun PicoTopHeader(
    onMinimize: () -> Unit
) {
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    val title = when (SyncState.primaryTab) {
        CinemaPrimaryTab.LIVING_CINEMA -> "客厅影院"
        CinemaPrimaryTab.WATCHING -> "一起看"
        CinemaPrimaryTab.MORE_CAST -> "更多投屏"
        CinemaPrimaryTab.ENTERPRISE_VD -> "企业虚拟屏"
    }
    val subtitle = when (SyncState.primaryTab) {
        CinemaPrimaryTab.LIVING_CINEMA -> "同一 Wi-Fi 下的头显都能看到放映画面，请在可信网络下使用"
        CinemaPrimaryTab.WATCHING -> "退出只会关闭你的画面"
        CinemaPrimaryTab.MORE_CAST -> "电脑单窗口、开放网页与本地 PDF / 图片投屏"
        CinemaPrimaryTab.ENTERPRISE_VD -> "在独立虚拟屏运行本机 2D 应用"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = typo.headlineMedium, color = cs.labelPrimary)
            Text(subtitle, style = typo.bodySmall, color = cs.labelSecondary)
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val partnerOnline = SyncState.partnerCount() > 0
            val pillText = when {
                SyncState.role == "receiver" -> SyncState.viewerStatus()
                partnerOnline -> SyncState.partnerSummaryText()
                SyncState.hostScreenActive -> "正在放映"
                SyncState.primaryTab == CinemaPrimaryTab.LIVING_CINEMA && SyncState.nearbyScreenings.isNotEmpty() -> "附近有放映"
                SyncState.primaryTab == CinemaPrimaryTab.LIVING_CINEMA && SyncState.canAutoWatch() ->
                    if (SyncState.embeddedHubRunning) "自动发现中" else "正在准备"
                SyncState.roomFrame != null -> "客厅已就绪"
                else -> "正在扫描墙面"
            }
            PicoStatusPill(
                text = pillText,
                tone = if (SyncState.hostAlive || partnerOnline || SyncState.hostScreenActive || SyncState.roomFrame != null) StatusTone.LIVE else StatusTone.WAITING
            )

            IconButton(
                onClick = onMinimize,
                size = IconButtonDefaults.Small,
                colors = SpatialUi.neutralIconButtonColors()
            ) {
                Icon(PicoIcons.Outlined.Collapse, contentDescription = "收起面板", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CinemaHome(
    pane: CinemaSourcePane,
    select: (CinemaSourcePane) -> Unit,
    start: (PlacementMode, Int) -> Unit
) {
    val context = LocalContext.current
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    val nearby = SyncState.nearbyScreenings
    Column(
        modifier = Modifier.fillMaxSize().clip(SpatialUi.PanelShape).background(cs.fillSecondary).padding(26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        if (pane != CinemaSourcePane.PLAYBACK) {
            Text(if (pane == CinemaSourcePane.PHONE_PUSH) "手机推片" else "网络影片",
                style = typo.headlineSmall, color = cs.labelPrimary)
            CinemaSourceDrawer(pane) { select(CinemaSourcePane.PLAYBACK) }
            Button(onClick = { select(CinemaSourcePane.PLAYBACK) },
                colors = SpatialUi.secondaryButtonColors(), shape = CircleShape) { Text("返回选片") }
        } else {
            if (nearby.isEmpty()) {
                Icon(PicoIcons.Outlined.PeopleCircle, contentDescription = null,
                    modifier = Modifier.size(64.dp), tint = cs.labelPrimary)
                Text("一起看电影", style = typo.headlineMedium, color = cs.labelPrimary)
                Text("对方开始放映后，画面会自动出现在这里。", style = typo.bodyMedium, color = cs.labelSecondary)
            } else {
                Text(if (nearby.size == 1) "附近正在放映" else "想一起看哪一部？",
                    style = typo.headlineSmall, color = cs.labelPrimary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(nearby, key = { it.screeningKey }) { film ->
                        Button(
                            onClick = {
                                if (SyncState.canAutoWatch() && SyncState.nearbyScreenings.any { it.screeningKey == film.screeningKey && it.endpointKey == film.endpointKey }) CinemaSession.join(film)
                            },
                            size = ButtonDefaults.Regular, shape = CircleShape,
                            colors = SpatialUi.primaryButtonColors()
                        ) {
                            val action = if (film.screeningKey in SyncState.dismissed) "继续同看" else "一起看"
                            Text("$action · ${film.movieTitle.take(18)}", maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { DocumentPickActivity.openPicker(context, "video") },
                    shape = CircleShape, size = ButtonDefaults.Regular,
                    colors = if (nearby.isEmpty()) SpatialUi.primaryButtonColors() else SpatialUi.secondaryButtonColors()
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PicoIcons.Outlined.FolderPlus, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text("选本机影片")
                    }
                }
                Button(
                    onClick = {
                        SyncState.nativeVideoUrlInput = ""
                        start(SyncState.preferredCastMode, SyncState.preferredWallIndex)
                    },
                    shape = CircleShape, size = ButtonDefaults.Regular, colors = SpatialUi.secondaryButtonColors()
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PicoIcons.Outlined.PlayerPlay, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text("试播 18 秒样片")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { select(CinemaSourcePane.PHONE_PUSH) }, size = ButtonDefaults.Small,
                    shape = CircleShape, colors = SpatialUi.secondaryButtonColors()) { Text("手机推片") }
                Button(onClick = { select(CinemaSourcePane.NETWORK_URL) }, size = ButtonDefaults.Small,
                    shape = CircleShape, colors = SpatialUi.secondaryButtonColors()) { Text("网络链接") }
            }
        }
    }
}

@Composable
private fun CinemaSourceDrawer(sourcePane: CinemaSourcePane, onSelected: () -> Unit) {
    val context = LocalContext.current
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    // Conditional inline drawer for Phone Push or NAS/Network URL
    AnimatedVisibility(visible = sourcePane == CinemaSourcePane.PHONE_PUSH) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SpatialUi.CardShape)
                .background(cs.fillTertiary)
                .border(1.dp, cs.dividerLine, SpatialUi.CardShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(PicoIcons.Outlined.Phone, contentDescription = null, tint = cs.labelPrimary, modifier = Modifier.size(16.dp))
                    Text("在手机或电脑浏览器中打开以下地址", style = typo.titleSmall, color = cs.labelPrimary)
                }
            }
            Text(
                "仅在可信 Wi-Fi 下使用。同一网络的设备可访问片单、推片和控制播放。",
                style = typo.bodySmall,
                color = cs.labelSecondary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(cs.fillLight)
                    .border(1.dp, cs.dividerLine, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(PicoIcons.Outlined.Wifi, contentDescription = null, tint = cs.labelSecondary, modifier = Modifier.size(14.dp))
                Text(
                    text = SyncState.companionPushUrl(),
                    style = typo.labelMedium,
                    color = cs.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (SyncState.lanMediaLibrary.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SyncState.lanMediaLibrary, key = { it.id }) { item ->
                        ToggleableChip(
                            label = { Text(item.title.take(16)) },
                            isToggleOn = SyncState.nativeVideoMediaId == item.id,
                            onClick = {
                                onSelected()
                                if (item.isBundledDemo) {
                                    NativeVideoSyncPlayer.loadBundledDemoAsHost(context, item.title)
                                } else {
                                    NativeVideoSyncPlayer.loadNetworkUrlAsHost(context, item.url, item.title, item.mediaPath)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    AnimatedVisibility(visible = sourcePane == CinemaSourcePane.NETWORK_URL) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .background(cs.fillTertiary)
                .border(1.dp, cs.dividerLine, CircleShape)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(cs.fillLight)
                    .border(1.dp, cs.dividerLine, CircleShape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(PicoIcons.Outlined.Link, contentDescription = null, tint = cs.labelTertiary, modifier = Modifier.size(14.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (SyncState.nativeVideoUrlInput.isBlank()) {
                        Text("输入局域网 NAS / MP4 / HLS 影片地址", style = typo.bodySmall, color = cs.labelTertiary)
                    }
                    BasicTextField(
                        value = SyncState.nativeVideoUrlInput,
                        onValueChange = { SyncState.nativeVideoUrlInput = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.labelPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(cs.labelPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Button(
                onClick = {
                    if (SyncState.nativeVideoUrlInput.isNotBlank()) {
                        onSelected()
                        NativeVideoSyncPlayer.loadNetworkUrlAsHost(context, SyncState.nativeVideoUrlInput)
                    }
                },
                size = ButtonDefaults.Small,
                shape = CircleShape,
                colors = SpatialUi.primaryButtonColors()
            ) {
                Text("加载影片")
            }
        }
    }
}

@Composable
private fun LivingCinemaHostWorkspace(
    onStartScreening: (PlacementMode, Int) -> Unit,
    onToggleWallPicker: () -> Unit,
    onStopShare: () -> Unit
) {
    val context = LocalContext.current
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    var sourcePane by remember { mutableStateOf(CinemaSourcePane.PLAYBACK) }
    LaunchedEffect(SyncState.hostScreenActive, SyncState.nativeVideoMediaId) {
        if (SyncState.hostScreenActive || SyncState.nativeVideoMediaId.isNotBlank()) sourcePane = CinemaSourcePane.PLAYBACK
    }
    DisposableEffect(sourcePane) {
        SyncState.sourceDrawerOpen = sourcePane != CinemaSourcePane.PLAYBACK
        onDispose { SyncState.sourceDrawerOpen = false }
    }

    if (!SyncState.hostScreenActive && SyncState.nativeVideoMediaId.isBlank() && !SyncState.nativeVideoPrepared) {
        CinemaHome(sourcePane, { sourcePane = it }, onStartScreening)
        return
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Left: Curated Movie Picker + Playback Console + Living-Room Audio/Ambience Bar
        Column(
            modifier = Modifier
                .weight(1.44f)
                .fillMaxHeight()
                .clip(SpatialUi.PanelShape)
                .background(cs.fillSecondary)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Quick Source Picker Chips (Consumer-friendly, zero URL typing required!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToggleableChip(
                    label = { Text("内置样片") },
                    isToggleOn = SyncState.nativeVideoMediaId == "bundled-cinema-demo" && sourcePane == CinemaSourcePane.PLAYBACK,
                    onClick = {
                        sourcePane = CinemaSourcePane.PLAYBACK
                        NativeVideoSyncPlayer.loadBundledDemoAsHost(context)
                    }
                )
                Button(
                    onClick = {
                        sourcePane = CinemaSourcePane.PLAYBACK
                        DocumentPickActivity.openPicker(context, "video")
                    },
                    size = ButtonDefaults.Small,
                    shape = CircleShape,
                    colors = SpatialUi.secondaryButtonColors()
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PicoIcons.Outlined.FolderPlus, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text("本机电影")
                    }
                }
                ToggleableChip(
                    label = { Text("手机推片") },
                    isToggleOn = sourcePane == CinemaSourcePane.PHONE_PUSH,
                    onClick = {
                        sourcePane = if (sourcePane == CinemaSourcePane.PHONE_PUSH) CinemaSourcePane.PLAYBACK else CinemaSourcePane.PHONE_PUSH
                    }
                )
                ToggleableChip(
                    label = { Text("NAS / 链接") },
                    isToggleOn = sourcePane == CinemaSourcePane.NETWORK_URL,
                    onClick = {
                        sourcePane = if (sourcePane == CinemaSourcePane.NETWORK_URL) CinemaSourcePane.PLAYBACK else CinemaSourcePane.NETWORK_URL
                    }
                )
            }

            CinemaSourceDrawer(sourcePane) { sourcePane = CinemaSourcePane.PLAYBACK }

            // Cinema Playback Console Card (pure PICO OS 6 frosted glass well)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(SpatialUi.CardShape)
                    .background(cs.fillTertiary)
                    .border(1.dp, cs.dividerLine, SpatialUi.CardShape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = SyncState.nativeVideoTitle.ifBlank { "请选择影片" },
                            style = typo.titleSmall,
                            color = cs.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .background(if (SyncState.nativeVideoPrepared) cs.passable else cs.alert, CircleShape)
                            )
                            Text(
                                text = SyncState.nativeVideoStatus,
                                style = typo.labelSmall,
                                color = cs.labelSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (SyncState.nativeVideoPrepared) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.fillLight)
                                .border(1.dp, cs.dividerLine, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${SyncState.nativeVideoWidth}×${SyncState.nativeVideoHeight} · 同步放映",
                                style = typo.labelSmall,
                                color = cs.labelPrimary
                            )
                        }
                    }
                }

                // Upload progress bar (only when streaming to external LAN relay)
                if (SyncState.nativeVideoUploading && SyncState.nativeVideoUploadPercent >= 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(cs.fillSecondary)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((SyncState.nativeVideoUploadPercent / 100f).coerceIn(0.02f, 1f))
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(cs.fillPrimary)
                            )
                        }
                        Text("正在同步影片 (${SyncState.nativeVideoUploadPercent}%)", style = typo.labelSmall, color = cs.labelSecondary)
                    }
                }

                // Interactive Timeline Progress Bar
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val dur = SyncState.nativeVideoDurationMs.coerceAtLeast(1L)
                    val frac = (SyncState.nativeVideoPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .pointerInput(SyncState.nativeVideoDurationMs) {
                                detectTapGestures { offset ->
                                    if (SyncState.nativeVideoDurationMs > 0L && size.width > 0) {
                                        val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        NativeVideoSyncPlayer.seekTo((SyncState.nativeVideoDurationMs * ratio).toLong())
                                    }
                                }
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(cs.fillSecondary))
                        Box(Modifier.fillMaxWidth(frac.coerceAtLeast(0.01f)).height(6.dp).clip(CircleShape).background(cs.fillPrimary))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatHubClock(SyncState.nativeVideoPositionMs), style = typo.labelSmall, color = cs.labelPrimary)
                        Text(
                            if (SyncState.headphonesConnected) "已检测到耳机 · 双人独立高清音频" else "外放时可开启防回声静音",
                            style = typo.labelSmall,
                            color = cs.labelTertiary
                        )
                        Text(formatHubClock(SyncState.nativeVideoDurationMs), style = typo.labelSmall, color = cs.labelSecondary)
                    }
                }

                // Transport Controls Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { NativeVideoSyncPlayer.seekBy(-10_000L) },
                            size = IconButtonDefaults.Small,
                            colors = SpatialUi.neutralIconButtonColors()
                        ) { Icon(PicoIcons.Outlined.PlayerPrevious, contentDescription = "快退 10 秒", modifier = Modifier.size(17.dp)) }

                        Button(
                            onClick = {
                                if (!SyncState.nativeVideoPrepared) NativeVideoSyncPlayer.loadBundledDemoAsHost(context)
                                else NativeVideoSyncPlayer.togglePlayPause()
                            },
                            size = ButtonDefaults.Small,
                            shape = CircleShape,
                            colors = SpatialUi.primaryButtonColors()
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (SyncState.nativeVideoPlaying) PicoIcons.Outlined.PlayerPause else PicoIcons.Outlined.PlayerPlay,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(if (SyncState.nativeVideoPlaying) "暂停" else "播放")
                            }
                        }

                        IconButton(
                            onClick = { NativeVideoSyncPlayer.seekBy(10_000L) },
                            size = IconButtonDefaults.Small,
                            colors = SpatialUi.neutralIconButtonColors()
                        ) { Icon(PicoIcons.Outlined.PlayerNext, contentDescription = "快进 10 秒", modifier = Modifier.size(17.dp)) }

                        IconButton(
                            onClick = { NativeVideoSyncPlayer.restart() },
                            size = IconButtonDefaults.Small,
                            colors = SpatialUi.neutralIconButtonColors()
                        ) { Icon(PicoIcons.Outlined.ArrowEllipse, contentDescription = "重播", modifier = Modifier.size(17.dp)) }
                    }

                    Button(
                        onClick = { NativeVideoSyncPlayer.cyclePlaybackRate() },
                        size = ButtonDefaults.Small,
                        shape = CircleShape,
                        colors = SpatialUi.secondaryButtonColors()
                    ) {
                        Text(String.format("倍速 %.2gx", SyncState.nativeVideoRate))
                    }
                }
            }

            // Living-Room Co-Watching Comfort Bar (Acoustic Anti-Echo + Co-Control + Theater Dimming)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToggleableChip(
                    label = { Text(SyncState.cinemaAudioMode.shortLabel) },
                    isToggleOn = SyncState.cinemaAudioMode != CinemaAudioMode.BOTH_HEADPHONES,
                    onClick = { SyncState.issueCommand("toggle_audio_anti_echo") }
                )
                ToggleableChip(
                    label = { Text(if (SyncState.allowPartnerCoControl) "一起控制" else "仅我控制") },
                    isToggleOn = SyncState.allowPartnerCoControl,
                    onClick = {
                        SyncState.allowPartnerCoControl = !SyncState.allowPartnerCoControl
                        SyncState.showToast(
                            if (SyncState.allowPartnerCoControl) "对方可以暂停或快进"
                            else "只有你能控制播放"
                        )
                    }
                )
                Spacer(modifier = Modifier.weight(1f))
                CinemaDimLevel.entries.forEach { level ->
                    ToggleableChip(
                        label = { Text(level.shortLabel) },
                        isToggleOn = SyncState.cinemaDimLevel == level,
                        onClick = { SyncState.cinemaDimLevel = level }
                    )
                }
            }
        }

        // Right: Living-Room Wall & Size Placement Rail
        SpatialWallControlRail(
            modifier = Modifier.weight(0.95f).fillMaxHeight(),
            cardTitle = "巨幕位置",
            cardSubtitle = SyncState.partnerSummaryText(),
            cardIcon = PicoIcons.Outlined.Tv,
            primaryCtaLabel = when {
                SyncState.hostScreenActive && SyncState.preferredCastMode == PlacementMode.WALL -> "更新客厅墙面"
                SyncState.preferredCastMode == PlacementMode.WALL -> "开始客厅放映"
                else -> "眼前悬浮放映"
            },
            stopLabel = "结束放映",
            onStartCasting = onStartScreening,
            onToggleWallPicker = onToggleWallPicker,
            onStopShare = onStopShare
        )
    }
}

@Composable
private fun WatchingWorkspace(onEnsureStage: () -> Unit) {
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    val remote = SyncState.remoteWindow
    val isCloned = SyncState.cloneLifecycle == CloneLifecycle.ACTIVE || SyncState.cloneLifecycle == CloneLifecycle.ANIMATING_IN

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1.32f)
                .fillMaxHeight()
                .clip(SpatialUi.PanelShape)
                .background(cs.fillSecondary)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                remote?.contentLabel?.takeIf { it.isNotBlank() } ?: SyncState.viewerStatus(),
                style = typo.titleMedium, color = cs.labelPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (SyncState.isViewerNativeVideoMode() && SyncState.nativeVideoPrepared) {
                Text(
                    "${formatHubClock(SyncState.nativeVideoPositionMs)} / ${formatHubClock(SyncState.nativeVideoDurationMs)}",
                    style = typo.bodySmall, color = cs.labelSecondary
                )
                if (SyncState.remoteAllowCoControl) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(-10000, 0, 10000).forEach { delta ->
                            Button(
                                onClick = {
                                    SyncState.issueCommand("partner_co_control",
                                        argStr = if (delta == 0) "toggle" else "seek_by", argInt = delta)
                                },
                                size = ButtonDefaults.Small, shape = CircleShape,
                                colors = if (delta == 0) SpatialUi.primaryButtonColors() else SpatialUi.secondaryButtonColors()
                            ) {
                                Text(when (delta) {
                                    -10000 -> "倒退 10 秒"
                                    10000 -> "快进 10 秒"
                                    else -> if (SyncState.nativeVideoPlaying) "暂停" else "播放"
                                })
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER)
                    "画面在你眼前" else SyncState.roomStatus, style = typo.bodySmall, color = cs.labelSecondary)
                // Graceful Fallback + Anti-Echo Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToggleableChip(
                        label = { Text(SyncState.cinemaAudioMode.shortLabel) },
                        isToggleOn = SyncState.cinemaAudioMode != CinemaAudioMode.BOTH_HEADPHONES,
                        onClick = { SyncState.issueCommand("toggle_audio_anti_echo") }
                    )
                    ToggleableChip(
                        label = { Text(if (SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER) "随身巨幕中" else "随身巨幕") },
                        isToggleOn = SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER,
                        onClick = {
                            val next = if (SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER) {
                                ViewerDisplayMode.ROOM_ALIGNED
                            } else ViewerDisplayMode.PERSONAL_THEATER
                            SyncState.viewerPersonalPinned = next == ViewerDisplayMode.PERSONAL_THEATER
                            SyncState.viewerDisplayMode = next
                            SyncState.showToast(
                                if (next == ViewerDisplayMode.PERSONAL_THEATER) "已切换至眼前随身巨幕"
                                else if (SyncState.roomFrame == null) "正在扫描房间以对齐" else "已切回空间同步模式"
                            )
                        }
                    )
                    ToggleableChip(
                        label = { Text(if (SyncState.viewerManualAlignActive) "取消点墙" else "手动点墙对齐") },
                        isToggleOn = SyncState.viewerManualAlignActive,
                        onClick = {
                            onEnsureStage()
                            if (!SyncState.viewerManualAlignActive && SyncState.detectedWalls.isEmpty()) {
                                SyncState.showToast(if (SyncState.spatialDataGranted) "请环顾四周，让头显识别墙面" else "请在系统设置中允许空间数据访问")
                                return@ToggleableChip
                            }
                            SyncState.viewerManualAlignActive = !SyncState.viewerManualAlignActive
                            if (SyncState.viewerManualAlignActive) {
                                SyncState.showToast("点选放映画面所在的墙面")
                                SyncState.issueCommand("minimize_hub")
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = { CinemaSession.leave() }, shape = CircleShape,
                colors = SpatialUi.secondaryButtonColors(), modifier = Modifier.fillMaxWidth()
            ) { Text("退出同看") }
        }

        // Right: Co-Watching Reactions & Personal 3D Clone Controls
        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .clip(SpatialUi.PanelShape)
                .background(cs.fillSecondary)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("同看互动", style = typo.titleSmall, color = cs.labelPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CinemaReactionKind.entries.forEach { kind ->
                    Button(
                        enabled = SyncState.hostAlive,
                        onClick = { SyncState.issueCommand("send_reaction", argStr = kind.name) },
                        size = ButtonDefaults.Small,
                        shape = CircleShape,
                        colors = SpatialUi.secondaryButtonColors(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(kind.label, maxLines = 1)
                    }
                }
            }

            HorizontalDivider()

            Text("个人 3D 克隆屏", style = typo.titleMedium, color = cs.labelPrimary)
            Text(
                "把画面拉到眼前，单独缩放或冻结。对方的画面保持不变。",
                style = typo.bodySmall,
                color = cs.labelSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("克隆时柔化墙面主屏", style = typo.bodySmall, color = cs.labelPrimary)
                ToggleableChip(
                    label = { Text(if (SyncState.dimSharedWhileCloned) "已开启" else "已关闭") },
                    isToggleOn = SyncState.dimSharedWhileCloned,
                    onClick = { SyncState.dimSharedWhileCloned = !SyncState.dimSharedWhileCloned }
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (!isCloned) {
                Button(
                    onClick = {
                        onEnsureStage()
                        SyncState.issueCommand("clone_create")
                    },
                    enabled = SyncState.viewerSharedVisible,
                    size = ButtonDefaults.Regular,
                    colors = SpatialUi.primaryButtonColors(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PicoIcons.Outlined.Stack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("克隆屏幕到眼前")
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { SyncState.issueCommand("clone_freeze") },
                        size = ButtonDefaults.Small,
                        colors = if (SyncState.cloneFrozen) SpatialUi.primaryButtonColors() else SpatialUi.secondaryButtonColors(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(PicoIcons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text(if (SyncState.cloneFrozen) "恢复实时" else "冻结画面")
                        }
                    }
                    Button(
                        onClick = { SyncState.issueCommand("clone_recenter") },
                        size = ButtonDefaults.Small,
                        colors = SpatialUi.secondaryButtonColors(),
                        modifier = Modifier.weight(1f)
                    ) { Text("居中眼前") }
                }
                Button(
                    onClick = { SyncState.issueCommand("clone_restore") },
                    size = ButtonDefaults.Regular,
                    colors = SpatialUi.primaryButtonColors(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(PicoIcons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("平滑还原至客厅巨幕")
                    }
                }
            }

            Button(
                onClick = { SyncState.issueCommand("minimize_hub") },
                size = ButtonDefaults.Small,
                colors = SpatialUi.secondaryButtonColors(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(PicoIcons.Outlined.Expand, contentDescription = null, modifier = Modifier.size(15.dp))
                    Text("收起面板 · 沉浸观影")
                }
            }
        }
    }
}

/**
 * TAB 3 (SECONDARY): Desktop Single-Window Cast + Open Web + Local PDF/Images
 */
@Composable
private fun MoreCastWorkspace(
    onStartCasting: (PlacementMode, Int) -> Unit,
    onToggleWallPicker: () -> Unit,
    onStopShare: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    val activeSub = when {
        SyncState.openSourceTab == OpenSourceTab.DESKTOP_CAST -> MoreCastSubTab.DESKTOP
        SyncState.headsetContentMode == HeadsetContentMode.LOCAL_DOCUMENT -> MoreCastSubTab.DOC
        else -> MoreCastSubTab.WEB
    }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1.42f)
                .fillMaxHeight()
                .clip(SpatialUi.PanelShape)
                .background(cs.fillSecondary)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SegmentControl(modifier = Modifier.fillMaxWidth()) {
                MoreCastSubTab.entries.forEach { tab ->
                    SegmentItem(
                        selected = activeSub == tab,
                        onClick = {
                            when (tab) {
                                MoreCastSubTab.DESKTOP -> SyncState.openSourceTab = OpenSourceTab.DESKTOP_CAST
                                MoreCastSubTab.WEB -> {
                                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                                    SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
                                }
                                MoreCastSubTab.DOC -> {
                                    SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
                                    SyncState.headsetContentMode = HeadsetContentMode.LOCAL_DOCUMENT
                                }
                            }
                        },
                        title = { Text(tab.label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            when (activeSub) {
                MoreCastSubTab.DESKTOP -> {
                    val st = SyncState.desktopCastStatus
                    val castUrl = st.castUrls.firstOrNull() ?: SyncState.companionPushUrl()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(SpatialUi.CardShape)
                            .background(cs.fillTertiary)
                            .border(1.dp, cs.dividerLine, SpatialUi.CardShape),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = SyncState.desktopCastPreviewBitmap
                        if (st.active && bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "电脑单窗口画面",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(PicoIcons.Outlined.Computer, contentDescription = null, tint = cs.labelPrimary, modifier = Modifier.size(34.dp))
                                Text("电脑免安装单窗口投屏", style = typo.titleMedium, color = cs.labelPrimary)
                                Text(
                                    "在同 Wi-Fi 电脑浏览器打开下方地址，可推送本地影片或选择单个软件窗口直投墙面。",
                                    style = typo.bodySmall,
                                    color = cs.labelSecondary,
                                    textAlign = TextAlign.Center
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(cs.fillLight)
                                        .border(1.dp, cs.dividerLine, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text(castUrl, style = typo.labelMedium, color = cs.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                MoreCastSubTab.WEB -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(CircleShape)
                            .background(cs.fillTertiary)
                            .border(1.dp, cs.dividerLine, CircleShape)
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { OwnVirtualDisplayHost.navigateAction("back") }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                            Icon(PicoIcons.Outlined.ArrowLeft, contentDescription = "后退", modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = { OwnVirtualDisplayHost.navigateAction("reload") }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                            Icon(PicoIcons.Outlined.ArrowEllipse, contentDescription = "刷新", modifier = Modifier.size(16.dp))
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(CircleShape)
                                .background(cs.fillLight)
                                .border(1.dp, cs.dividerLine, CircleShape)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicTextField(
                                value = SyncState.webUrlInput,
                                onValueChange = { SyncState.webUrlInput = it },
                                singleLine = true,
                                textStyle = TextStyle(color = cs.labelPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(cs.labelPrimary),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            onClick = { OwnVirtualDisplayHost.loadUrl(SyncState.webUrlInput) },
                            size = ButtonDefaults.Small,
                            shape = CircleShape,
                            colors = SpatialUi.primaryButtonColors()
                        ) { Text("前往") }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(InstalledAppCatalog.OPEN_WEB_BOOKMARKS, key = { it.id }) { bm ->
                            ToggleableChip(
                                label = { Text(bm.title) },
                                isToggleOn = SyncState.webCurrentUrl.contains(bm.url.removePrefix("https://").substringBefore('/'), ignoreCase = true),
                                onClick = { OwnVirtualDisplayHost.loadUrl(bm.url) }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(SpatialUi.CardShape)
                            .background(cs.fillTertiary)
                            .border(1.dp, cs.dividerLine, SpatialUi.CardShape),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = SyncState.headsetPreviewBitmap
                        if (bmp != null && !bmp.isRecycled) {
                            Image(bitmap = bmp.asImageBitmap(), contentDescription = "网页预览", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("正在加载网页预览...", style = typo.bodySmall, color = cs.labelSecondary)
                        }
                    }
                }
                MoreCastSubTab.DOC -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { DocumentPickActivity.openPicker(context, "doc") },
                            size = ButtonDefaults.Small,
                            shape = CircleShape,
                            colors = SpatialUi.primaryButtonColors()
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(PicoIcons.Outlined.FolderPlus, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(if (SyncState.localDocUri == null) "选择 PDF / 图片" else "更换文件")
                            }
                        }
                        if (SyncState.localDocPageCount > 1 && SyncState.localDocUri != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        val uri = SyncState.localDocUri ?: return@IconButton
                                        val prev = (SyncState.localDocPageIndex - 1).coerceAtLeast(0)
                                        scope.launch {
                                            val r = withContext(Dispatchers.IO) { DocumentPickActivity.renderDocumentPage(context, uri, prev) }
                                            if (r != null) {
                                                SyncState.localDocPageIndex = prev
                                                SyncState.localDocPageCount = r.second
                                                SyncState.offerCleanDocumentBitmap(r.first, "LocalDoc:${SyncState.localDocName}")
                                            }
                                        }
                                    },
                                    size = IconButtonDefaults.Small,
                                    colors = SpatialUi.neutralIconButtonColors()
                                ) { Icon(PicoIcons.Outlined.PlayerPrevious, contentDescription = "上一页", modifier = Modifier.size(16.dp)) }
                                Text("${SyncState.localDocPageIndex + 1} / ${SyncState.localDocPageCount}", style = typo.labelMedium, color = cs.labelPrimary)
                                IconButton(
                                    onClick = {
                                        val uri = SyncState.localDocUri ?: return@IconButton
                                        val next = (SyncState.localDocPageIndex + 1).coerceAtMost(SyncState.localDocPageCount - 1)
                                        scope.launch {
                                            val r = withContext(Dispatchers.IO) { DocumentPickActivity.renderDocumentPage(context, uri, next) }
                                            if (r != null) {
                                                SyncState.localDocPageIndex = next
                                                SyncState.localDocPageCount = r.second
                                                SyncState.offerCleanDocumentBitmap(r.first, "LocalDoc:${SyncState.localDocName}")
                                            }
                                        }
                                    },
                                    size = IconButtonDefaults.Small,
                                    colors = SpatialUi.neutralIconButtonColors()
                                ) { Icon(PicoIcons.Outlined.PlayerNext, contentDescription = "下一页", modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(SpatialUi.CardShape)
                            .background(cs.fillTertiary)
                            .border(1.dp, cs.dividerLine, SpatialUi.CardShape),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = SyncState.docPreviewBitmap
                        if (bmp != null && !bmp.isRecycled) {
                            Image(bitmap = bmp.asImageBitmap(), contentDescription = "文档预览", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        } else {
                            Text("选择本机 PDF 或图片后即可投放到客厅墙面翻阅", style = typo.bodySmall, color = cs.labelSecondary)
                        }
                    }
                }
            }
        }

        SpatialWallControlRail(
            modifier = Modifier.weight(0.95f).fillMaxHeight(),
            cardTitle = activeSub.label,
            cardSubtitle = SyncState.currentContentLabel(),
            cardIcon = if (activeSub == MoreCastSubTab.DESKTOP) PicoIcons.Outlined.Computer else PicoIcons.Outlined.Planet,
            primaryCtaLabel = if (SyncState.preferredCastMode == PlacementMode.WALL) "投放到空间墙面" else "眼前悬浮投放",
            stopLabel = "停止共享",
            onStartCasting = onStartCasting,
            onToggleWallPicker = onToggleWallPicker,
            onStopShare = onStopShare
        )
    }
}

/**
 * TAB 4 (ENTERPRISE OS ONLY): Official PICO ToBService VirtualDisplay for arbitrary 2D APKs.
 */
@Composable
private fun EnterpriseVirtualDisplayWorkspace(
    onStartCasting: (PlacementMode, Int) -> Unit,
    onStopShare: () -> Unit
) {
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    val filteredApps = remember(SyncState.installedApps, SyncState.appCategoryFilter, SyncState.appSearchQuery) {
        val q = SyncState.appSearchQuery.trim().lowercase()
        SyncState.installedApps.filter { app ->
            (SyncState.appCategoryFilter == AppCategory.ALL || app.category == SyncState.appCategoryFilter) &&
                (q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q))
        }
    }
    val rows = remember(filteredApps) { filteredApps.chunked(3) }

    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(
            modifier = Modifier.weight(1.42f).fillMaxHeight().clip(SpatialUi.PanelShape).background(cs.fillSecondary).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    SearchField(
                        value = SyncState.appSearchQuery,
                        onValueChange = { SyncState.appSearchQuery = it },
                        onSearch = {},
                        placeholder = { Text("搜索本机 2D 应用") }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppCategory.entries.forEach { cat ->
                        ToggleableChip(
                            label = { Text(cat.label) },
                            isToggleOn = SyncState.appCategoryFilter == cat,
                            onClick = { SyncState.appCategoryFilter = cat }
                        )
                    }
                }
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(rows) { rowApps ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowApps.forEach { app ->
                            PicoCircularAppTile(
                                app = app,
                                selected = SyncState.selectedApp?.packageName == app.packageName,
                                onClick = { SyncState.selectInstalledApp(app) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowApps.size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                }
            }
        }
        Column(
            modifier = Modifier.weight(0.95f).fillMaxHeight().clip(SpatialUi.PanelShape).background(cs.fillSecondary).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(SyncState.enterpriseVdState.label, style = typo.titleSmall, color = cs.labelPrimary)
            Text(SyncState.enterpriseVdDetail, style = typo.bodySmall, color = cs.labelSecondary)
            Spacer(modifier = Modifier.weight(1f))
            Button(
                onClick = { onStartCasting(SyncState.preferredCastMode, SyncState.preferredWallIndex) },
                size = ButtonDefaults.Regular,
                colors = SpatialUi.primaryButtonColors(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("启动应用并投墙") }
            if (SyncState.hostScreenActive || SyncState.enterpriseVdState == EnterpriseVdState.RUNNING) {
                Button(
                    onClick = onStopShare,
                    size = ButtonDefaults.Small,
                    colors = SpatialUi.destructiveButtonColors(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("停止共享") }
            }
        }
    }
}

/**
 * Shared right-hand native PICO OS 6 wall placement & cinema size control rail.
 */
@Composable
private fun SpatialWallControlRail(
    modifier: Modifier,
    cardTitle: String,
    cardSubtitle: String,
    cardIcon: ImageVector,
    primaryCtaLabel: String,
    stopLabel: String,
    onStartCasting: (PlacementMode, Int) -> Unit,
    onToggleWallPicker: () -> Unit,
    onStopShare: () -> Unit
) {
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    Column(
        modifier = modifier
            .clip(SpatialUi.PanelShape)
            .background(cs.fillSecondary)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active room / source summary card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SpatialUi.CardShape)
                .background(cs.fillTertiary)
                .border(1.dp, cs.dividerLine, SpatialUi.CardShape)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(cs.fillLight)
                    .border(1.dp, cs.dividerLine, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(cardIcon, contentDescription = null, tint = cs.labelPrimary, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(cardTitle, style = typo.titleSmall, color = cs.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(cardSubtitle, style = typo.labelSmall, color = cs.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        // Placement Mode Segment
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("巨幕摆放方式", style = typo.labelMedium, color = cs.labelSecondary)
            SegmentControl(modifier = Modifier.fillMaxWidth()) {
                SegmentItem(
                    selected = SyncState.preferredCastMode == PlacementMode.WALL,
                    onClick = { SyncState.preferredCastMode = PlacementMode.WALL },
                    title = { Text("磁吸贴墙") },
                    modifier = Modifier.weight(1f)
                )
                SegmentItem(
                    selected = SyncState.preferredCastMode == PlacementMode.FLOATING,
                    onClick = { SyncState.preferredCastMode = PlacementMode.FLOATING },
                    title = { Text("眼前悬浮") },
                    modifier = Modifier.weight(1f)
                )
            }

            if (SyncState.preferredCastMode == PlacementMode.WALL) {
                val wallCount = SyncState.detectedWalls.size
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    ToggleableChip(
                        label = { Text("客厅主墙") },
                        isToggleOn = SyncState.preferredWallIndex == -1,
                        onClick = { SyncState.preferredWallIndex = -1 }
                    )
                    if (wallCount >= 1) {
                        ToggleableChip(
                            label = { Text("墙面 1") },
                            isToggleOn = SyncState.preferredWallIndex == 0,
                            onClick = { SyncState.preferredWallIndex = 0 }
                        )
                    }
                    if (wallCount >= 2) {
                        ToggleableChip(
                            label = { Text("墙面 2") },
                            isToggleOn = SyncState.preferredWallIndex == 1,
                            onClick = { SyncState.preferredWallIndex = 1 }
                        )
                    }
                }
            }
        }

        // Cinema Screen Size Presets
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("观影尺寸", style = typo.labelMedium, color = cs.labelSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                SizePreset.entries.forEach { preset ->
                    ToggleableChip(
                        label = { Text(preset.label.substringBefore(' ')) },
                        isToggleOn = SyncState.sizePreset == preset,
                        onClick = {
                            SyncState.sizePreset = preset
                            SyncState.issueCommand("scale_host", dx = preset.widthMeters)
                        }
                    )
                }
            }
        }

        // Progressive disclosure fine position adjustments
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(cs.fillTertiary)
                .clickable { SyncState.showFineSpatialControls = !SyncState.showFineSpatialControls }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(PicoIcons.Outlined.Parameter, contentDescription = null, tint = cs.labelSecondary, modifier = Modifier.size(16.dp))
                Text("位置微调", style = typo.labelMedium, color = cs.labelPrimary)
            }
            Icon(
                if (SyncState.showFineSpatialControls) PicoIcons.Outlined.ArrowUp else PicoIcons.Outlined.ArrowDown,
                contentDescription = null,
                tint = cs.labelSecondary,
                modifier = Modifier.size(16.dp)
            )
        }

        AnimatedVisibility(visible = SyncState.showFineSpatialControls) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { SyncState.issueCommand("drag_host", argInt = 1, dx = -0.22f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.ArrowLeft, contentDescription = "左移", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { SyncState.issueCommand("drag_host", argInt = 1, dx = 0.22f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.ArrowRight, contentDescription = "右移", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { SyncState.issueCommand("drag_host", argInt = 1, dy = 0.14f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.ArrowUp, contentDescription = "上移", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { SyncState.issueCommand("drag_host", argInt = 1, dy = -0.14f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.ArrowDown, contentDescription = "下移", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { SyncState.issueCommand("scale_host", scale = 0.88f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.Minus, contentDescription = "缩小", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { SyncState.issueCommand("scale_host", scale = 1.14f) }, size = IconButtonDefaults.Small, colors = SpatialUi.neutralIconButtonColors()) {
                    Icon(PicoIcons.Outlined.Plus, contentDescription = "放大", modifier = Modifier.size(16.dp))
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onStartCasting(SyncState.preferredCastMode, SyncState.preferredWallIndex) },
                size = ButtonDefaults.Regular,
                colors = SpatialUi.primaryButtonColors(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (SyncState.preferredCastMode == PlacementMode.WALL) PicoIcons.Outlined.Tv else PicoIcons.Outlined.Cube,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(primaryCtaLabel)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onToggleWallPicker,
                    size = ButtonDefaults.Small,
                    colors = if (SyncState.wallPickerActive) SpatialUi.primaryButtonColors() else SpatialUi.secondaryButtonColors(),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (SyncState.wallPickerActive) "取消选墙" else "空间点选墙面")
                }
                if (SyncState.hostScreenActive) {
                    Button(
                        onClick = onStopShare,
                        size = ButtonDefaults.Small,
                        colors = SpatialUi.destructiveButtonColors(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(PicoIcons.Outlined.ShareStop, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text(stopLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PicoCircularAppTile(
    app: InstalledPicoApp,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = PicoTheme.colorScheme
    val typo = PicoTheme.typography
    val cardBg = if (selected) cs.fillLight else cs.fillTertiary
    val borderColor = if (selected) cs.fillPrimary else cs.dividerLine

    Column(
        modifier = modifier
            .clip(SpatialUi.CardShape)
            .background(cardBg)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, SpatialUi.CardShape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(
                modifier = Modifier.size(54.dp).clip(CircleShape).background(cs.fillSecondary),
                contentAlignment = Alignment.Center
            ) {
                val bmp = app.iconBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = app.label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
                } else {
                    Text(app.label.take(1), style = typo.titleMedium, color = cs.labelPrimary)
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier.size(20.dp).clip(CircleShape).background(cs.fillPrimary).border(1.5.dp, cs.fillLight, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(PicoIcons.Outlined.Check, contentDescription = null, tint = cs.labelPrimaryLight, modifier = Modifier.size(12.dp))
                }
            }
        }
        Text(text = app.label, style = typo.labelMedium, color = cs.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(text = app.badge, style = typo.labelSmall, color = cs.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatHubClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}
