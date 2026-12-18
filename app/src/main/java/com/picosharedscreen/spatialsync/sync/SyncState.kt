package com.picosharedscreen.spatialsync.sync

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.picosharedscreen.spatialsync.platform.LanCinemaDiscovery
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

const val SYNC_TAG = "SpatialSync"
const val CONTROL_WINDOW_ID = "ControlHubWindow"
const val STUDIO_HUB_WINDOW_ID = "StudioHubWindow"
const val SHARED_WINDOW_ID = "SharedAppWindow"
const val STAGE_ID = "RoomSyncStage"
const val DEFAULT_ROOM_UUID = "81e2a8eb-7c77-445c-92a3-058e611e77aa"
const val DEFAULT_HUB_HOST = "127.0.0.1"
const val DEFAULT_HUB_PORT = 48485
const val DEFAULT_EMBEDDED_HUB_PORT = 48486
const val BUNDLED_DEMO_URI = "bundled://cinema_demo"

const val ACTION_CONTROL = "com.picosharedscreen.spatialsync.COMMAND"

enum class SizePreset(val label: String, val widthMeters: Float) {
    COMPACT("小屏 1.15m", 1.15f),
    STANDARD("客厅 1.55m", 1.55f),
    WIDE("影院 1.85m", 1.85f),
    CINEMA("巨幕 2.15m", 2.15f)
}

data class LiveFramePacket(
    val seq: Long,
    val bitmap: Bitmap,
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val source: String,
    val timestampMs: Long = System.currentTimeMillis()
)

fun Vector3.toVec3(): Vec3 = Vec3(x, y, z)
fun Vec3.toSpatial(): Vector3 = Vector3(x, y, z)
fun Quat.toQuat4(): Quat4 = Quat4(x, y, z, w).normalized()
fun Quat4.toSpatial(): Quat = Quat(x, y, z, w)

data class AppCommand(
    val seq: Long,
    val name: String,
    val argStr: String = "",
    val argInt: Int = 0,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val dz: Float = 0f,
    val scale: Float = 1f
)

object SyncState {
    // Device identity & Zero-Config Living Room Networking
    val deviceId: String = "pico-${UUID.randomUUID().toString().take(8)}"
    var deviceDisplayName by mutableStateOf("放映设备")
    var role by mutableStateOf("sender")
        private set
    var roomId by mutableStateOf(UUID.randomUUID().toString())
    var roomCode by mutableStateOf(RoomCodeCodec.shortCodeFromRoomUuid(roomId))
    var roomName by mutableStateOf("客厅影院")

    // Networking: Consumer Host A runs EmbeddedCinemaHub by default (zero external server!);
    // External LAN/Loopback Hub is automatically used when configured via intent or manual connect.
    var useEmbeddedHub by mutableStateOf(true)
    var embeddedHubRunning by mutableStateOf(false)
    var embeddedHubPort by mutableIntStateOf(DEFAULT_EMBEDDED_HUB_PORT)
    var hubHost by mutableStateOf(DEFAULT_HUB_HOST)
    var hubPort by mutableIntStateOf(DEFAULT_HUB_PORT)
    var showDevDiagnostics by mutableStateOf(false)

    var autostart by mutableStateOf(false)
    var autoOpenSharedWindow by mutableStateOf(false)
    var controlHubMinimized by mutableStateOf(false)

    // Primary Living-Room Cinema Navigation
    var primaryTab by mutableStateOf(CinemaPrimaryTab.LIVING_CINEMA)

    // Room Presence, Discovery & Co-Watching Reactions
    var roomParticipants by mutableStateOf<List<RoomParticipant>>(emptyList())
    var viewerConnection by mutableStateOf(ViewerConnection.BROWSING)
        private set
    val hostAlive get() = viewerConnection == ViewerConnection.ONLINE
    var pickingFile by mutableStateOf(false)
    var sourceDrawerOpen by mutableStateOf(false)
    var nearbyScreenings by mutableStateOf<List<DiscoveredCinemaRoom>>(emptyList())
    var dismissed by mutableStateOf<Set<String>>(emptySet())
        private set
    var watchingKey by mutableStateOf<String?>(null)
        private set

    fun canAutoWatch() = role == "sender" && useEmbeddedHub &&
        primaryTab == CinemaPrimaryTab.LIVING_CINEMA && !hostScreenActive && !wallPickerActive &&
        !pickingFile && !sourceDrawerOpen && !nativeVideoUploading && !nativeVideoPrepared &&
        nativeVideoMediaId.isBlank() && nativeVideoRemoteUrl.isBlank() && nativeVideoRemotePath.isBlank() &&
        localVideoUri == null && !desktopCastStatus.active

    var sessionVersion by mutableIntStateOf(0)
        private set
    private var lastHostReplyMs: Long? = null
    private data class HostConfig(val id: String, val code: String, val name: String,
        val host: String, val port: Int, val embedded: Boolean, val displayName: String)
    private var ownRoom: HostConfig? = null
    var activeReaction by mutableStateOf<CinemaReactionEvent?>(null)
    var lanMediaLibrary by mutableStateOf<List<CinemaLibraryItem>>(emptyList())

    // Living-Room Cinema Experience Settings (Audio Anti-Echo, Ambience, Co-Control)
    var cinemaAudioMode by mutableStateOf(CinemaAudioMode.BOTH_HEADPHONES)
    var headphonesConnected by mutableStateOf(false)
    var localAudioMuted by mutableStateOf(false)
    var cinemaDimLevel by mutableStateOf(CinemaDimLevel.BRIGHT)
    var allowPartnerCoControl by mutableStateOf(true)
    var remoteAllowCoControl by mutableStateOf(true)

    // Stage & Room alignment
    var stageOpen by mutableStateOf(false)
    var spatialDataGranted by mutableStateOf(false)
    var viewerPersonalPinned by mutableStateOf(false)
    var manualWallId by mutableStateOf<String?>(null)
    var manualReferenceId by mutableStateOf<String?>(null)
    var roomFrame by mutableStateOf<RoomFrame?>(null)
    var detectedPlaneCount by mutableIntStateOf(0)
    var detectedWallCount by mutableIntStateOf(0)
    var detectedWalls by mutableStateOf<List<PlaneObservation>>(emptyList())
    var detectedNonWallObstacles by mutableStateOf<List<PlaneObservation>>(emptyList())
    var roomStatus by mutableStateOf("正在扫描客厅墙面...")
    /** Detail behind [roomStatus] while two room scans are being registered: mesh points, overlap, margin. */
    var scanStatus by mutableStateOf("")
    var syncStatus by mutableStateOf("选择一部影片，开启双人客厅巨幕")
    var toastMessage by mutableStateOf("")
    var viewerDisplayMode by mutableStateOf(ViewerDisplayMode.ROOM_ALIGNED)
    var viewerManualAlignActive by mutableStateOf(false)
    var offscreenDirectionHint by mutableStateOf("")

    // Live Head Pose (updated inside Stage via AnchorTarget.createCameraTarget)
    var headPosWorld by mutableStateOf(Vec3(0f, 1.65f, 0f))
    var headForwardWorld by mutableStateOf(Vec3(0f, 0f, -1f))

    // Active Source Route (Default = HEADSET_APPS + LOCAL_VIDEO for Living-Room Cinema!)
    var openSourceTab by mutableStateOf(OpenSourceTab.HEADSET_APPS)
    var preferredCastMode by mutableStateOf(PlacementMode.WALL)
    var preferredWallIndex by mutableIntStateOf(-1) // -1 = auto best living-room wall
    var showFineSpatialControls by mutableStateOf(false)

    // Route 2: Desktop / Phone Single-Window Cast State
    var desktopCastStatus by mutableStateOf(DesktopCastStatus())
    var desktopCastPreviewBitmap by mutableStateOf<Bitmap?>(null)
    @Volatile
    var latestDesktopCastPacket: LiveFramePacket? = null
    var desktopCastFrameSeq by mutableLongStateOf(0L)

    // Route 4: Living-Room Cinema (Native Synced Video) + Secondary Web/PDF
    var headsetContentMode by mutableStateOf(HeadsetContentMode.LOCAL_VIDEO)
    var headsetVdActive by mutableStateOf(false)
    var headsetVdModeLabel by mutableStateOf("独立渲染引擎已就绪")
    var webUrlInput by mutableStateOf("https://developer.picoxr.com")
    var webCurrentUrl by mutableStateOf("https://developer.picoxr.com")
    var webPageTitle by mutableStateOf("网页浏览")
    var webLoading by mutableStateOf(false)

    var localVideoUri by mutableStateOf<Uri?>(null)
    var localVideoName by mutableStateOf("")
    var localVideoPlaying by mutableStateOf(false)

    // Native Hardware Synced Video State (A & B decode same media natively, syncing clock only!)
    var nativeVideoUrlInput by mutableStateOf("")
    var nativeVideoMediaId by mutableStateOf("")
    var nativeVideoRemoteUrl by mutableStateOf("")
    var nativeVideoRemotePath by mutableStateOf("")
    var nativeVideoTitle by mutableStateOf("")
    var nativeVideoPrepared by mutableStateOf(false)
    var nativeVideoPlaying by mutableStateOf(false)
    var nativeVideoPositionMs by mutableLongStateOf(0L)
    var nativeVideoDurationMs by mutableLongStateOf(0L)
    var nativeVideoRate by mutableStateOf(1.0f)
    var nativeVideoSeekEpoch by mutableIntStateOf(0)
    var nativeVideoWidth by mutableIntStateOf(1280)
    var nativeVideoHeight by mutableIntStateOf(720)
    var nativeVideoUploading by mutableStateOf(false)
    var nativeVideoUploadPercent by mutableIntStateOf(-1)
    var nativeVideoStatus by mutableStateOf("点击下方样片、本机电影或手机推片立即开播")
    var nativeVideoDriftMs by mutableLongStateOf(0L)
    var nativeVideoPllLocked by mutableStateOf(false)
    var remoteMediaSync by mutableStateOf<MediaSyncState?>(null)

    var localDocUri by mutableStateOf<Uri?>(null)
    var localDocName by mutableStateOf("")
    var localDocPageIndex by mutableIntStateOf(0)
    var localDocPageCount by mutableIntStateOf(0)

    private var nextHeadsetSeq = 0L
    @Volatile
    var latestHeadsetPacket: LiveFramePacket? = null
    var headsetFrameSeq by mutableLongStateOf(0L)
    var headsetPreviewBitmap by mutableStateOf<Bitmap?>(null)

    private var nextCleanDocSeq = 0L
    @Volatile
    var latestCleanDocPacket: LiveFramePacket? = null
    var cleanDocSeq by mutableLongStateOf(0L)
    var docPreviewBitmap by mutableStateOf<Bitmap?>(null)

    // Route 1: PICO Enterprise ToBService Official VirtualDisplay State (hidden on consumer OS)
    var enterpriseVdState by mutableStateOf(EnterpriseVdState.CHECKING)
    var enterpriseVdDetail by mutableStateOf("正在检测企业版虚拟屏服务...")
    var appCategoryFilter by mutableStateOf(AppCategory.ALL)
    var appSearchQuery by mutableStateOf("")
    var installedApps by mutableStateOf<List<InstalledPicoApp>>(emptyList())
    var selectedApp by mutableStateOf<InstalledPicoApp?>(null)

    private var nextEnterpriseSeq = 0L
    @Volatile
    var latestEnterprisePacket: LiveFramePacket? = null
    var enterpriseFrameSeq by mutableLongStateOf(0L)
    var enterprisePreviewBitmap by mutableStateOf<Bitmap?>(null)

    // Host A 3D Shared Screen State (Wall-Mounted or Floating + Drag/Scale/Magnetic Snap)
    var hostScreenActive by mutableStateOf(false)
    var hostPlacementMode by mutableStateOf(PlacementMode.WALL)
    var hostMountedWallId by mutableStateOf<String?>(null)
    var hostScreenPoseWorld by mutableStateOf(Pose3D(Vec3(0f, 1.60f, -1.75f), Quat4.IDENTITY))
    var hostScreenSize by mutableStateOf(ScreenSizeMeters(1.65f, 1.65f / (16f / 9f)))
    var hostDragging by mutableStateOf(false)
    var wallPickerActive by mutableStateOf(false)
    var magneticSnapWallId by mutableStateOf<String?>(null)
    var hostScreenTween by mutableStateOf<ScreenPoseTween?>(null)
    var sizePreset by mutableStateOf(SizePreset.WIDE)

    // Viewer B Shared Screen + Personal Clone State (100% local clone drag/scale/freeze/restore)
    var remoteWindow by mutableStateOf<RemoteWindowState?>(null)
    var viewerSharedVisible by mutableStateOf(false)
    var viewerSharedPoseWorld by mutableStateOf(Pose3D(Vec3(0f, 1.60f, -1.75f), Quat4.IDENTITY))
    var viewerSharedSize by mutableStateOf(ScreenSizeMeters(1.65f, 1.65f / (16f / 9f)))
    var cloneLifecycle by mutableStateOf(CloneLifecycle.INACTIVE)
    var clonePoseWorld by mutableStateOf(Pose3D(Vec3(0f, 1.55f, -1.15f), Quat4.IDENTITY))
    var cloneSize by mutableStateOf(ScreenSizeMeters(0.84f, 0.84f / (16f / 9f)))
    var cloneDragging by mutableStateOf(false)
    var cloneFrozen by mutableStateOf(false)
    var cloneFreezeBusy by mutableStateOf(false)
    var dimSharedWhileCloned by mutableStateOf(true)
    var cloneTween by mutableStateOf<ScreenPoseTween?>(null)

    // Internal Diagnostics (kept out of normal user UI unless dev drawer toggled)
    var lastSentPoseSummary by mutableStateOf("尚未投放")
    var lastReceivedSummary by mutableStateOf("正在准备画面")
    var lastFrameSeq by mutableLongStateOf(0L)
    var lastFrameSource by mutableStateOf("")

    // Command Queue (thread-safe FIFO)
    private var nextCmdSeq = 0L
    private val commandQueue = ConcurrentLinkedQueue<AppCommand>()
    var commandCounter by mutableLongStateOf(0L)

    fun pollCommand(): AppCommand? = commandQueue.poll()

    fun effectiveHubHost(): String =
        if (role == "sender" && useEmbeddedHub && embeddedHubRunning) "127.0.0.1" else hubHost

    fun effectiveHubPort(): Int =
        if (role == "sender" && useEmbeddedHub && embeddedHubRunning) embeddedHubPort else hubPort

    fun hubClient(): HubClient = HubClient(effectiveHubHost(), effectiveHubPort(), roomId)

    /** Shareable LAN URL for Phone/PC companion movie pushing & remote control. */
    fun companionPushUrl(): String {
        val port = if (role == "sender" && useEmbeddedHub && embeddedHubRunning) embeddedHubPort else hubPort
        val host = if (role == "sender" && useEmbeddedHub && embeddedHubRunning) {
            LanCinemaDiscovery.detectLocalLanIpv4()
        } else {
            desktopCastStatus.castUrls.firstOrNull()
                ?.substringAfter("://")
                ?.substringBefore(':')
                ?.takeIf { it.isNotBlank() && it != "127.0.0.1" }
                ?: hubHost
        }
        return if (useEmbeddedHub) "http://$host:$port/" else "http://$host:$port/?room=$roomId"
    }

    fun isEnterpriseDevice(): Boolean =
        enterpriseVdState == EnterpriseVdState.READY ||
            enterpriseVdState == EnterpriseVdState.RUNNING ||
            enterpriseVdState == EnterpriseVdState.BINDING

    fun partnerCount(): Int = roomParticipants.count { it.deviceId != deviceId }

    fun partnerSummaryText(): String {
        if (role == "receiver" && !hostAlive) return viewerStatus()
        val others = roomParticipants.filter { it.deviceId != deviceId }
        if (others.isEmpty()) {
            return if (role == "sender") "同一 Wi-Fi 自动同看" else "已连接放映设备"
        }
        val first = others.first()
        val alignLabel = when {
            first.viewMode == ViewerDisplayMode.PERSONAL_THEATER.name -> "随身巨幕同看中"
            first.aligned -> "空间已对齐"
            else -> "正在扫描房间"
        }
        return if (others.size == 1) {
            "${first.name}已就座 · $alignLabel"
        } else {
            "${others.size + 1} 人同看中 · $alignLabel"
        }
    }

    fun showToast(msg: String) {
        toastMessage = msg
    }

    fun selectInstalledApp(app: InstalledPicoApp) {
        openSourceTab = OpenSourceTab.ENTERPRISE_VD
        selectedApp = app
    }

    fun viewerStatus(): String = when (viewerConnection) {
        ViewerConnection.BROWSING -> "正在发现附近放映"
        ViewerConnection.CONNECTING -> "正在连接放映设备"
        ViewerConnection.RECONNECTING -> "放映端已离线 · 正在重连"
        ViewerConnection.ONLINE -> "正在同看"
    }

    private fun clearViewerScreen() {
        viewerSharedVisible = false
        remoteWindow = null
        remoteMediaSync = null
        cloneLifecycle = CloneLifecycle.INACTIVE
        cloneTween = null
        cloneDragging = false
        cloneFrozen = false
        cloneFreezeBusy = false
        activeReaction = null
        roomParticipants = emptyList()
        offscreenDirectionHint = ""
    }

    private fun resetSession() {
        sessionVersion++
        commandQueue.clear()
        clearViewerScreen()
        roomFrame = null
        scanStatus = ""
        viewerPersonalPinned = false
        manualWallId = null
        manualReferenceId = null
        viewerManualAlignActive = false
        viewerDisplayMode = ViewerDisplayMode.ROOM_ALIGNED
        viewerConnection = ViewerConnection.BROWSING
        lastHostReplyMs = null
        watchingKey = null
        nearbyScreenings = emptyList()
        toastMessage = ""
        lanMediaLibrary = emptyList()
        endProjection()
        cinemaDimLevel = CinemaDimLevel.BRIGHT
    }

    /** Ending a screening releases the source but keeps our local identity and wall calibration. */
    fun endProjection() {
        hostScreenActive = false
        hostScreenTween = null
        hostDragging = false
        wallPickerActive = false
        magneticSnapWallId = null
        nativeVideoUrlInput = ""
        localVideoUri = null
        localVideoName = ""
        nativeVideoMediaId = ""
        nativeVideoRemoteUrl = ""
        nativeVideoRemotePath = ""
        nativeVideoTitle = ""
        nativeVideoPrepared = false
        nativeVideoPlaying = false
        nativeVideoDurationMs = 0L
        nativeVideoPositionMs = 0L
        nativeVideoUploading = false
        nativeVideoUploadPercent = -1
        nativeVideoStatus = "请选择影片"
    }

    fun enterViewer() {
        if (role == "receiver") return
        ownRoom = HostConfig(roomId, roomCode, roomName, hubHost, hubPort, useEmbeddedHub, deviceDisplayName)
        resetSession()
        role = "receiver"
        deviceDisplayName = "同看者"
        primaryTab = CinemaPrimaryTab.WATCHING
        roomStatus = "正在发现附近放映"
        syncStatus = "等待放映"
    }

    fun enterHost() {
        if (role == "sender") return
        resetSession()
        restoreHostConfig()
        ownRoom = null
        role = "sender"
        primaryTab = CinemaPrimaryTab.LIVING_CINEMA
        roomStatus = "正在扫描客厅墙面..."
        syncStatus = "选择一部影片，开启双人客厅巨幕"
    }

    private fun restoreHostConfig() {
        val config = checkNotNull(ownRoom)
        hubHost = config.host
        hubPort = config.port
        useEmbeddedHub = config.embedded
        roomId = config.id
        roomName = config.name
        roomCode = config.code
        deviceDisplayName = config.displayName
    }

    fun leaveRoom() {
        if (role != "receiver") return
        watchingKey?.let { dismissed = (dismissed + it).toList().takeLast(32).toSet() }
        enterHost()
        syncStatus = "已退出同看"
    }

    fun joinDiscoveredRoom(room: DiscoveredCinemaRoom) {
        if (role == "receiver") resetSession() else enterViewer()
        watchingKey = room.screeningKey
        useEmbeddedHub = false
        hubHost = room.hostIp
        hubPort = room.port
        roomId = room.roomId
        roomCode = room.roomCode
        roomName = room.roomName
        beginViewerConnection()
    }

    fun beginViewerConnection() {
        viewerConnection = ViewerConnection.CONNECTING
        roomStatus = "正在连接放映设备"
        syncStatus = "正在连接"
    }

    /** A missing HTTP reply may be a transient Wi-Fi stall. A negative host reply is definitive. */
    fun updateViewerPresence(snapshot: RoomPresenceSnapshot?, nowMs: Long) {
        if (role != "receiver" || viewerConnection == ViewerConnection.BROWSING) return
        val snap = snapshot?.takeIf { it.roomId == roomId }
        if (snap != null && snap.hostAlive) {
            lastHostReplyMs = nowMs
            roomParticipants = snap.participants
            if (snap.roomCode.isNotBlank()) roomCode = snap.roomCode
            if (snap.roomName.isNotBlank()) roomName = snap.roomName
            if (!hostAlive) {
                viewerConnection = ViewerConnection.ONLINE
                roomStatus = "正在校准客厅墙面"
                syncStatus = "正在准备画面"
            }
        } else if (snap != null || lastHostReplyMs == null || nowMs - lastHostReplyMs!! >= 6500L) {
            if (viewerConnection != ViewerConnection.RECONNECTING) {
                clearViewerScreen()
                viewerConnection = ViewerConnection.RECONNECTING
                roomFrame = null
                manualWallId = null
                manualReferenceId = null
                roomStatus = "连接中断"
                syncStatus = "正在自动重连"
            }
        }
    }

    fun offerDesktopCastFrame(bmp: Bitmap, jpeg: ByteArray, width: Int, height: Int, source: String, remoteSeq: Long) {
        val packet = LiveFramePacket(remoteSeq, bmp, jpeg, width, height, source)
        latestDesktopCastPacket = packet
        desktopCastFrameSeq = remoteSeq
        desktopCastPreviewBitmap = bmp
    }

    fun offerHeadsetFrame(bmp: Bitmap, jpeg: ByteArray, width: Int, height: Int, source: String) {
        val seq = ++nextHeadsetSeq
        val packet = LiveFramePacket(seq, bmp, jpeg, width, height, source)
        latestHeadsetPacket = packet
        headsetFrameSeq = seq
        headsetPreviewBitmap = bmp
    }

    fun offerCleanDocumentBitmap(bmp: Bitmap, source: String) {
        val out = ByteArrayOutputStream(64 * 1024)
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
        val seq = ++nextCleanDocSeq
        val packet = LiveFramePacket(seq, bmp, out.toByteArray(), bmp.width, bmp.height, source)
        latestCleanDocPacket = packet
        cleanDocSeq = seq
        docPreviewBitmap = bmp
    }

    fun offerEnterpriseFrame(bmp: Bitmap, jpeg: ByteArray, width: Int, height: Int, source: String) {
        val seq = ++nextEnterpriseSeq
        val packet = LiveFramePacket(seq, bmp, jpeg, width, height, source)
        latestEnterprisePacket = packet
        enterpriseFrameSeq = seq
        enterprisePreviewBitmap = bmp
    }

    fun currentActivePacket(): LiveFramePacket? = when (openSourceTab) {
        OpenSourceTab.DESKTOP_CAST -> latestDesktopCastPacket
        OpenSourceTab.HEADSET_APPS -> when (headsetContentMode) {
            HeadsetContentMode.LOCAL_DOCUMENT -> latestCleanDocPacket
            else -> latestHeadsetPacket
        }
        OpenSourceTab.ENTERPRISE_VD -> latestEnterprisePacket
    }

    fun isHostNativeVideoMode(): Boolean =
        role == "sender" && openSourceTab == OpenSourceTab.HEADSET_APPS && headsetContentMode == HeadsetContentMode.LOCAL_VIDEO

    fun isViewerNativeVideoMode(): Boolean =
        role == "receiver" && remoteWindow?.open == true && remoteWindow?.contentKind == "NATIVE_VIDEO"

    fun currentAspectRatio(): Float {
        if (isHostNativeVideoMode() && nativeVideoWidth > 32 && nativeVideoHeight > 32) {
            return (nativeVideoWidth.toFloat() / nativeVideoHeight.toFloat()).coerceIn(0.55f, 2.40f)
        }
        val p = currentActivePacket()
        if (p != null && p.width > 32 && p.height > 32) {
            return (p.width.toFloat() / p.height.toFloat()).coerceIn(0.60f, 2.35f)
        }
        return 16f / 9f
    }

    fun currentDefaultWidthMeters(): Float = when (openSourceTab) {
        OpenSourceTab.DESKTOP_CAST -> 1.52f
        OpenSourceTab.HEADSET_APPS -> if (headsetContentMode == HeadsetContentMode.LOCAL_VIDEO) sizePreset.widthMeters else 1.44f
        OpenSourceTab.ENTERPRISE_VD -> 1.44f
    }

    fun currentContentKind(): String = when (openSourceTab) {
        OpenSourceTab.DESKTOP_CAST -> "DESKTOP_CAST"
        OpenSourceTab.HEADSET_APPS -> when (headsetContentMode) {
            HeadsetContentMode.WEB_APP -> "HEADSET_WEB"
            HeadsetContentMode.LOCAL_VIDEO -> "NATIVE_VIDEO"
            HeadsetContentMode.LOCAL_DOCUMENT -> "HEADSET_DOC"
        }
        OpenSourceTab.ENTERPRISE_VD -> "ENTERPRISE_VD:${selectedApp?.packageName ?: "app"}"
    }

    fun currentContentLabel(): String = when (openSourceTab) {
        OpenSourceTab.DESKTOP_CAST -> {
            val st = desktopCastStatus
            if (st.active) {
                val sender = st.senderName.ifBlank { "电脑投屏" }
                val win = st.windowLabel.ifBlank { "应用窗口" }
                "$sender · $win"
            } else {
                "电脑投屏 · 等待连接"
            }
        }
        OpenSourceTab.HEADSET_APPS -> when (headsetContentMode) {
            HeadsetContentMode.WEB_APP -> "网页：${webPageTitle.ifBlank { webCurrentUrl }.take(28)}"
            HeadsetContentMode.LOCAL_VIDEO -> nativeVideoTitle.ifBlank { localVideoName }.ifBlank { "客厅影院" }.take(30)
            HeadsetContentMode.LOCAL_DOCUMENT -> {
                val pageInfo = if (localDocPageCount > 1) " (${localDocPageIndex + 1}/$localDocPageCount)" else ""
                "文档：${localDocName.ifBlank { "未选择" }.take(24)}$pageInfo"
            }
        }
        OpenSourceTab.ENTERPRISE_VD -> {
            val app = selectedApp
            if (app != null) "应用：${app.label}" else "企业虚拟屏"
        }
    }

    fun currentPlacementLabel(): String = when {
        !hostScreenActive -> "未放映"
        hostDragging && magneticSnapWallId != null -> "松手贴合墙面"
        hostDragging -> "调整巨幕位置中"
        hostPlacementMode == PlacementMode.WALL -> String.format("贴墙巨幕 %.1fm", hostScreenSize.width)
        else -> String.format("悬浮巨幕 %.1fm", hostScreenSize.width)
    }

    fun issueCommand(
        name: String,
        argStr: String = "",
        argInt: Int = 0,
        dx: Float = 0f,
        dy: Float = 0f,
        dz: Float = 0f,
        scale: Float = 1f
    ) {
        nextCmdSeq += 1L
        commandQueue.offer(
            AppCommand(
                seq = nextCmdSeq,
                name = name,
                argStr = argStr,
                argInt = argInt,
                dx = dx,
                dy = dy,
                dz = dz,
                scale = scale
            )
        )
        commandCounter = nextCmdSeq
    }
}
