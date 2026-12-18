package com.picosharedscreen.spatialsync.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.text.TextPaint
import android.text.TextUtils
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import android.os.SystemClock
import com.picosharedscreen.spatialsync.platform.CinemaSession
import com.picosharedscreen.spatialsync.sync.ViewerConnection
import com.picosharedscreen.spatialsync.sync.autoWatch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.TextureUsageFlag
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneOrientation
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.icons.PicoIcons
import com.pico.spatial.ui.design.icons.outlined.ArrowDown
import com.pico.spatial.ui.design.icons.outlined.ArrowEllipse
import com.pico.spatial.ui.design.icons.outlined.ArrowLeft
import com.pico.spatial.ui.design.icons.outlined.ArrowUp
import com.pico.spatial.ui.design.icons.outlined.Computer
import com.pico.spatial.ui.design.icons.outlined.Cube
import com.pico.spatial.ui.design.icons.outlined.Eye
import com.pico.spatial.ui.design.icons.outlined.EyeSlash
import com.pico.spatial.ui.design.icons.outlined.Grid
import com.pico.spatial.ui.design.icons.outlined.Headphone
import com.pico.spatial.ui.design.icons.outlined.Hmd
import com.pico.spatial.ui.design.icons.outlined.Lock
import com.pico.spatial.ui.design.icons.outlined.Minus
import com.pico.spatial.ui.design.icons.outlined.PlayerNext
import com.pico.spatial.ui.design.icons.outlined.PlayerPause
import com.pico.spatial.ui.design.icons.outlined.PlayerPlay
import com.pico.spatial.ui.design.icons.outlined.PlayerPrevious
import com.pico.spatial.ui.design.icons.outlined.Plus
import com.pico.spatial.ui.design.icons.outlined.ShareScreen
import com.pico.spatial.ui.design.icons.outlined.ShareStop
import com.pico.spatial.ui.design.icons.outlined.Stack
import com.pico.spatial.ui.design.icons.outlined.ThumbUp
import com.pico.spatial.ui.design.icons.outlined.Tv
import com.pico.spatial.ui.design.icons.outlined.Undo
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.picosharedscreen.spatialsync.platform.DocumentPickActivity
import com.picosharedscreen.spatialsync.platform.EmbeddedCinemaHub
import com.picosharedscreen.spatialsync.platform.EnterpriseVirtualDisplayManager
import com.picosharedscreen.spatialsync.platform.MeshScanProbe
import com.picosharedscreen.spatialsync.platform.MeshScanSource
import com.picosharedscreen.spatialsync.platform.LanCinemaDiscovery
import com.picosharedscreen.spatialsync.platform.NativeVideoSyncPlayer
import com.picosharedscreen.spatialsync.platform.OwnVirtualDisplayHost
import com.picosharedscreen.spatialsync.sync.CinemaAudioMode
import com.picosharedscreen.spatialsync.sync.CinemaDimLevel
import com.picosharedscreen.spatialsync.sync.CinemaReactionEvent
import com.picosharedscreen.spatialsync.sync.CinemaReactionKind
import com.picosharedscreen.spatialsync.sync.CloneLifecycle
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.PlacementMode
import com.picosharedscreen.spatialsync.sync.PlaneObservation
import com.picosharedscreen.spatialsync.sync.Pose3D
import com.picosharedscreen.spatialsync.sync.Quat4
import com.picosharedscreen.spatialsync.sync.RemoteScan
import com.picosharedscreen.spatialsync.sync.HostScanSession
import com.picosharedscreen.spatialsync.sync.ViewerRegistration
import com.picosharedscreen.spatialsync.sync.ScanCloud
import com.picosharedscreen.spatialsync.sync.AlignmentTracker
import com.picosharedscreen.spatialsync.sync.RoomFrame
import com.picosharedscreen.spatialsync.sync.RoomFrameSolver
import com.picosharedscreen.spatialsync.sync.ScanFrame
import com.picosharedscreen.spatialsync.sync.ScanLock
import com.picosharedscreen.spatialsync.sync.ScanRegistration
import com.picosharedscreen.spatialsync.sync.SHARED_WINDOW_ID
import com.picosharedscreen.spatialsync.sync.STUDIO_HUB_WINDOW_ID
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.ScreenPoseTween
import com.picosharedscreen.spatialsync.sync.ScreenSizeMeters
import com.picosharedscreen.spatialsync.sync.SyncState
import com.picosharedscreen.spatialsync.sync.Vec3
import com.picosharedscreen.spatialsync.sync.ViewerDisplayMode
import com.picosharedscreen.spatialsync.sync.WallSignature
import com.picosharedscreen.spatialsync.sync.WallSnapSolver
import com.picosharedscreen.spatialsync.sync.lerpVec3
import com.picosharedscreen.spatialsync.sync.quatFromYawRadians
import com.picosharedscreen.spatialsync.sync.slerpQuat
import com.picosharedscreen.spatialsync.sync.toQuat4
import com.picosharedscreen.spatialsync.sync.toSpatial
import com.picosharedscreen.spatialsync.sync.toVec3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

private const val MAX_WALL_HIGHLIGHTS = 6
private const val SHARED_BAR_ATTACHMENT_ID = "shared_toolbar"
private const val CLONE_BAR_ATTACHMENT_ID = "clone_toolbar"
private const val REACTION_BANNER_ATTACHMENT_ID = "reaction_banner"
private const val DOCK_PILL_ATTACHMENT_ID = "dock_pill"
private const val REACTION_TTL_MS = 3400L
/** Room scans smaller than this carry too little of the room to register against. */
private const val MIN_HOST_SCAN_VOXELS = 400
private const val MIN_VIEWER_SCAN_VOXELS = 200
private const val SCAN_PUBLISH_GAP_MS = 8000L
private const val CONFIRMATION_HOLD_MS = 15_000L

private data class WallHighlightSlot(
    val entity: Entity,
    val model: ModelComponent,
    val material: UnlitMaterial,
    @Volatile var boundWallId: String? = null
)

@Composable
fun RoomSyncStageContent() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val stageScope = rememberCoroutineScope()

    // Core 3D entities inside Stage(Mixed)
    val stageReference = remember { Entity() }
    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val sharedScreenEntity = remember { Entity() }
    val sharedVideoEntity = remember { Entity() }
    val sharedBezelEntity = remember { Entity() }
    val sharedBackdropEntity = remember { Entity() }
    val cloneScreenEntity = remember { Entity() }
    val cloneVideoEntity = remember { Entity() }
    val cloneBezelEntity = remember { Entity() }
    val wallHighlightSlots = remember { mutableListOf<WallHighlightSlot>() }

    var spatialContentRef by remember { mutableStateOf<SpatialViewContent?>(null) }
    var sharedBarEntity by remember { mutableStateOf<Entity?>(null) }
    var cloneBarEntity by remember { mutableStateOf<Entity?>(null) }
    var reactionBannerEntity by remember { mutableStateOf<Entity?>(null) }
    var dockPillEntity by remember { mutableStateOf<Entity?>(null) }
    var sharedScreenMat by remember { mutableStateOf<UnlitMaterial?>(null) }
    var sharedScreenModel by remember { mutableStateOf<ModelComponent?>(null) }
    var sharedBezelMat by remember { mutableStateOf<UnlitMaterial?>(null) }
    var sharedBezelModel by remember { mutableStateOf<ModelComponent?>(null) }
    var sharedBackdropMat by remember { mutableStateOf<UnlitMaterial?>(null) }
    var sharedBackdropModel by remember { mutableStateOf<ModelComponent?>(null) }
    var cloneScreenMat by remember { mutableStateOf<UnlitMaterial?>(null) }
    var cloneScreenModel by remember { mutableStateOf<ModelComponent?>(null) }
    var cloneBezelMat by remember { mutableStateOf<UnlitMaterial?>(null) }
    var cloneBezelModel by remember { mutableStateOf<ModelComponent?>(null) }
    val nativeVideoSrtHolder = remember { arrayOfNulls<SurfaceRenderTexture>(1) }
    val nativeVideoSurfaceHolder = remember { arrayOfNulls<android.view.Surface>(1) }
    var stageReady by remember { mutableStateOf(false) }

    val liveTextureHolder = remember { arrayOfNulls<TextureResource>(1) }
    val frozenCloneTextureHolder = remember { arrayOfNulls<TextureResource>(1) }
    val lastLiveJpegHolder = remember { arrayOfNulls<ByteArray>(1) }
    val planeMap = remember { ConcurrentHashMap<UUID, PlaneObservation>() }
    var viewerTransition by remember { mutableStateOf<ScreenPoseTween?>(null) }

    fun sampleHeadPose(): Pair<Vec3, Vec3> {
        val fallbackEyeY = (SyncState.roomFrame?.signature?.floorY ?: 0.40f) + 1.25f
        return try {
            val origin = cameraAnchor.convertPositionTo(Vector3.ZERO, null).toVec3()
            val forwardPt = cameraAnchor.convertPositionTo(Vector3(0f, 0f, -1f), null).toVec3()
            val fwd = (forwardPt - origin).let { if (it.length() > 0.1f) it.normalized() else Vec3(0f, 0f, -1f) }
            val eyeY = if (origin.y > 0.90f) origin.y else fallbackEyeY
            val eyeZ = if (abs(origin.z - 0.256f) < 0.03f && abs(origin.x) < 0.02f && origin.y < 0.2f) 0f else origin.z
            Vec3(origin.x, eyeY, eyeZ) to fwd
        } catch (_: Throwable) {
            Vec3(0f, fallbackEyeY, 0f) to Vec3(0f, 0f, -1f)
        }
    }

    val lastTransformKey = remember { HashMap<Entity, String>() }
    fun applyWorldTransform(entity: Entity, worldPose: Pose3D, scale: Vec3) {
        val localPos = stageReference.convertPositionFrom(worldPose.position.toSpatial(), null)
        val localRot = stageReference.convertRotationFrom(worldPose.rotation.toSpatial(), null)
        val key = String.format(
            "%.4f,%.4f,%.4f|%.4f,%.4f,%.4f,%.4f|%.4f,%.4f,%.4f",
            localPos.x, localPos.y, localPos.z,
            localRot.x, localRot.y, localRot.z, localRot.w,
            scale.x, scale.y, scale.z
        )
        if (lastTransformKey[entity] == key) return
        lastTransformKey[entity] = key
        entity.components.set(TransformComponent(localPos, localRot, scale.toSpatial()))
    }

    val lastEnabledState = remember { HashMap<Entity, Boolean>() }
    fun setEntityVisible(entity: Entity?, visible: Boolean) {
        if (entity == null) return
        if (lastEnabledState[entity] == visible) return
        lastEnabledState[entity] = visible
        try {
            entity.enabled = visible
        } catch (_: Throwable) {
        }
        if (!visible) {
            lastTransformKey.remove(entity)
            entity.components.set(TransformComponent(Vector3(0f, -60f, 0f), Quat.identity(), Vector3.ONE))
        }
    }

    // --- HOST A SPATIAL ACTIONS ---
    fun hostCastToWall(wall: PlaneObservation) {
        val (headPos, _) = sampleHeadPose()
        val aspect = SyncState.currentAspectRatio()
        val desiredSize = if (SyncState.hostScreenActive) {
            ScreenSizeMeters(SyncState.hostScreenSize.width, SyncState.hostScreenSize.width / aspect)
        } else {
            val w = SyncState.currentDefaultWidthMeters().coerceAtLeast(1.45f)
            ScreenSizeMeters(w, w / aspect)
        }
        val preferredTarget = Vec3(wall.center.x, headPos.y + 0.16f, wall.center.z)
        val snapped = WallSnapSolver.snapToWall(wall, headPos, preferredTarget, desiredSize)
        val now = System.currentTimeMillis()
        if (SyncState.hostScreenActive) {
            SyncState.hostScreenTween = ScreenPoseTween(
                fromPose = SyncState.hostScreenPoseWorld,
                fromSize = SyncState.hostScreenSize,
                toPose = snapped.pose,
                toSize = snapped.size,
                startMs = now,
                durationMs = 420L
            )
        } else {
            val (_, headFwd) = sampleHeadPose()
            val launchPose = WallSnapSolver.computePoseInFrontOfUser(headPos, headFwd, 1.15f, -0.05f)
            val startSize = ScreenSizeMeters(snapped.size.width * 0.65f, snapped.size.height * 0.65f)
            SyncState.hostScreenPoseWorld = launchPose
            SyncState.hostScreenSize = startSize
            SyncState.hostScreenTween = ScreenPoseTween(
                fromPose = launchPose,
                fromSize = startSize,
                toPose = snapped.pose,
                toSize = snapped.size,
                startMs = now,
                durationMs = 450L
            )
        }
        SyncState.hostScreenActive = true
        SyncState.hostPlacementMode = PlacementMode.WALL
        SyncState.hostMountedWallId = wall.id
        SyncState.wallPickerActive = false
        SyncState.magneticSnapWallId = null
        SyncState.showToast(String.format("巨幕已贴墙 (%.2f×%.2fm)", snapped.size.width, snapped.size.height))
        Log.i(
            SYNC_TAG,
            "HOST_CAST_WALL wall=${wall.id} pose=${snapped.pose.position} size=${snapped.size.width}x${snapped.size.height}m"
        )
    }

    fun hostCastFloating() {
        val (headPos, headFwd) = sampleHeadPose()
        val targetPose = WallSnapSolver.computePoseInFrontOfUser(headPos, headFwd, 1.55f, -0.04f)
        val aspect = SyncState.currentAspectRatio()
        val targetSize = if (SyncState.hostScreenActive) {
            ScreenSizeMeters(SyncState.hostScreenSize.width, SyncState.hostScreenSize.width / aspect)
        } else {
            val w = SyncState.currentDefaultWidthMeters().coerceIn(1.15f, 1.65f)
            ScreenSizeMeters(w, w / aspect)
        }
        val now = System.currentTimeMillis()
        if (SyncState.hostScreenActive) {
            SyncState.hostScreenTween = ScreenPoseTween(
                fromPose = SyncState.hostScreenPoseWorld,
                fromSize = SyncState.hostScreenSize,
                toPose = targetPose,
                toSize = targetSize,
                startMs = now,
                durationMs = 380L
            )
        } else {
            SyncState.hostScreenPoseWorld = targetPose
            SyncState.hostScreenSize = targetSize
            SyncState.hostScreenTween = null
        }
        SyncState.hostScreenActive = true
        SyncState.hostPlacementMode = PlacementMode.FLOATING
        SyncState.hostMountedWallId = null
        SyncState.wallPickerActive = false
        SyncState.magneticSnapWallId = null
        SyncState.showToast("已在眼前悬浮展开，可拖拉拽或靠近墙面磁吸")
        Log.i(SYNC_TAG, "HOST_CAST_FLOATING pose=${targetPose.position} size=${targetSize.width}x${targetSize.height}m")
    }

    fun hostDetachFromWall() {
        if (!SyncState.hostScreenActive) return
        val (headPos, _) = sampleHeadPose()
        val normal = SyncState.hostScreenPoseWorld.rotation.rotate(Vec3(0f, 0f, 1f)).normalized()
        val detachedPos = SyncState.hostScreenPoseWorld.position + normal * 0.55f
        val toHead = Vec3(headPos.x - detachedPos.x, 0f, headPos.z - detachedPos.z)
        val faceZ = if (toHead.length() > 0.1f) toHead.normalized() else normal
        val xAxis = Vec3(0f, 1f, 0f).cross(faceZ).normalized()
        val targetPose = Pose3D(detachedPos, Quat4.fromBasis(xAxis, Vec3(0f, 1f, 0f), faceZ))
        SyncState.hostScreenTween = ScreenPoseTween(
            fromPose = SyncState.hostScreenPoseWorld,
            fromSize = SyncState.hostScreenSize,
            toPose = targetPose,
            toSize = SyncState.hostScreenSize,
            startMs = System.currentTimeMillis(),
            durationMs = 360L
        )
        SyncState.hostPlacementMode = PlacementMode.FLOATING
        SyncState.hostMountedWallId = null
        SyncState.magneticSnapWallId = null
        SyncState.showToast("已脱离墙面，进入自由悬浮模式")
    }

    // --- VIEWER B PERSONAL CLONE & ASYNC FREEZE ACTIONS ---
    fun computeSafeClonePose(headPos: Vec3, headFwd: Vec3, lateralOffsetMeters: Float, yOffsetMeters: Float): Pair<Pose3D, Float> {
        val toShared = SyncState.viewerSharedPoseWorld.position - headPos
        val distToShared = kotlin.math.sqrt(toShared.x * toShared.x + toShared.z * toShared.z)
        val cloneDist = if (distToShared > 0.62f) {
            kotlin.math.min(1.04f, (distToShared - 0.34f).coerceAtLeast(0.54f))
        } else 0.56f
        val basePose = WallSnapSolver.computePoseInFrontOfUser(headPos, headFwd, cloneDist, yOffsetMeters)
        val rightAxis = basePose.rotation.rotate(Vec3(1f, 0f, 0f)).normalized()
        val finalPos = basePose.position + rightAxis * lateralOffsetMeters
        val toUser = Vec3(headPos.x - finalPos.x, 0f, headPos.z - finalPos.z)
        val faceZ = if (toUser.length() > 0.1f) toUser.normalized() else basePose.rotation.rotate(Vec3(0f, 0f, 1f))
        val xAxis = Vec3(0f, 1f, 0f).cross(faceZ).normalized()
        return Pose3D(finalPos, Quat4.fromBasis(xAxis, Vec3(0f, 1f, 0f), faceZ)) to cloneDist
    }

    fun viewerStartClone() {
        if (!SyncState.viewerSharedVisible) {
            SyncState.showToast("当前暂无放映巨幕可克隆")
            return
        }
        val (headPos, headFwd) = sampleHeadPose()
        val (targetPose, cloneDist) = computeSafeClonePose(headPos, headFwd, lateralOffsetMeters = 0.24f, yOffsetMeters = -0.10f)
        val aspect = if (SyncState.viewerSharedSize.height > 1e-4f) {
            SyncState.viewerSharedSize.width / SyncState.viewerSharedSize.height
        } else 16f / 9f
        val cloneW = (cloneDist * 0.86f).coerceIn(0.52f, 0.86f)
        val targetSize = ScreenSizeMeters(cloneW, cloneW / aspect)

        SyncState.cloneFrozen = false
        frozenCloneTextureHolder[0]?.close()
        frozenCloneTextureHolder[0] = null
        liveTextureHolder[0]?.let { liveTex -> cloneScreenMat?.setBaseColorTexture(liveTex) }

        SyncState.clonePoseWorld = SyncState.viewerSharedPoseWorld
        SyncState.cloneSize = SyncState.viewerSharedSize
        SyncState.cloneLifecycle = CloneLifecycle.ANIMATING_IN
        SyncState.cloneTween = ScreenPoseTween(
            fromPose = SyncState.viewerSharedPoseWorld,
            fromSize = SyncState.viewerSharedSize,
            toPose = targetPose,
            toSize = targetSize,
            startMs = System.currentTimeMillis(),
            durationMs = 440L
        )
        SyncState.showToast("已克隆到眼前，可独立缩放或冻结细看，不影响墙面巨幕")
        if (!SyncState.controlHubMinimized) {
            SyncState.issueCommand("minimize_hub")
        }
        Log.i(SYNC_TAG, "VIEWER_CLONE_START to=${targetPose.position} size=${targetSize.width}x${targetSize.height}m")
    }

    fun viewerRestoreClone() {
        if (SyncState.cloneLifecycle == CloneLifecycle.INACTIVE ||
            SyncState.cloneLifecycle == CloneLifecycle.ANIMATING_RESTORE
        ) return
        SyncState.cloneDragging = false
        SyncState.cloneLifecycle = CloneLifecycle.ANIMATING_RESTORE
        SyncState.cloneTween = ScreenPoseTween(
            fromPose = SyncState.clonePoseWorld,
            fromSize = SyncState.cloneSize,
            toPose = SyncState.viewerSharedPoseWorld,
            toSize = SyncState.viewerSharedSize,
            startMs = System.currentTimeMillis(),
            durationMs = 420L
        )
        SyncState.showToast("正在平滑还原至客厅巨幕...")
        Log.i(SYNC_TAG, "VIEWER_CLONE_RESTORE_START")
    }

    fun viewerToggleFreezeClone() {
        if (SyncState.cloneLifecycle != CloneLifecycle.ACTIVE || SyncState.cloneFreezeBusy) return
        val nextFrozen = !SyncState.cloneFrozen
        if (nextFrozen) {
            SyncState.cloneFreezeBusy = true
            val version = SyncState.sessionVersion
            stageScope.launch {
                try {
                    val bmp = if (SyncState.isViewerNativeVideoMode()) {
                        NativeVideoSyncPlayer.extractCurrentFrameSnapshotAsync(context)
                    } else {
                        withContext(Dispatchers.IO) {
                            val jpeg = lastLiveJpegHolder[0]
                            if (jpeg != null) BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) else null
                        }
                    }
                    if (version != SyncState.sessionVersion || SyncState.cloneLifecycle != CloneLifecycle.ACTIVE) {
                        bmp?.recycle()
                        return@launch
                    }
                    if (bmp == null) {
                        SyncState.showToast("暂时无法定格，请稍后重试")
                        return@launch
                    }
                    try {
                        val snapTex = TextureResource.create(bmp)
                        cloneScreenMat?.setBaseColorTexture(snapTex)
                        frozenCloneTextureHolder[0]?.close()
                        frozenCloneTextureHolder[0] = snapTex
                    } finally {
                        bmp.recycle()
                    }
                    SyncState.cloneFrozen = true
                    SyncState.showToast("克隆屏已定格当前画面，客厅巨幕继续正常播放")
                    Log.i(SYNC_TAG, "VIEWER_CLONE_FREEZE frozen=true async=true")
                } finally {
                    if (version == SyncState.sessionVersion) SyncState.cloneFreezeBusy = false
                }
            }
        } else {
            SyncState.cloneFrozen = false
            liveTextureHolder[0]?.let { liveTex -> cloneScreenMat?.setBaseColorTexture(liveTex) }
            frozenCloneTextureHolder[0]?.close()
            frozenCloneTextureHolder[0] = null
            SyncState.showToast("克隆屏已恢复同步放映")
            Log.i(SYNC_TAG, "VIEWER_CLONE_FREEZE frozen=false")
        }
    }

    // 0. Unified FIFO Command Executor
    LaunchedEffect(SyncState.commandCounter) {
        while (true) {
            val cmd = SyncState.pollCommand() ?: break
            Log.i(SYNC_TAG, "STAGE_EXEC_CMD name=${cmd.name} role=${SyncState.role} argInt=${cmd.argInt}")
            when (cmd.name) {
                "mesh_probe" -> launch {
                    runCatching { MeshScanProbe.run(context, cmd.argInt.coerceIn(2, 120), this) }
                        .onFailure { Log.i(SYNC_TAG, "MESH_PROBE_FAILED ${it.message}") }
                }
                "cast_wall" -> {
                    val (headPos, headFwd) = sampleHeadPose()
                    val walls = SyncState.detectedWalls
                    val chosen = when {
                        walls.isEmpty() -> null
                        cmd.argInt in walls.indices -> walls[cmd.argInt]
                        else -> WallSnapSolver.rankWallsForCasting(
                            walls, headPos, headFwd, SyncState.detectedNonWallObstacles
                        ).firstOrNull()
                    }
                    if (chosen != null) hostCastToWall(chosen)
                    else {
                        SyncState.showToast("暂未识别到客厅墙面，已改为眼前巨幕悬浮")
                        hostCastFloating()
                    }
                }
                "cast_floating" -> hostCastFloating()
                "wall_picker" -> {
                    SyncState.wallPickerActive = cmd.argInt != 0
                    if (SyncState.wallPickerActive) SyncState.showToast("请直接点击空间中任意高亮墙面摆放巨幕")
                }
                "detach_wall" -> hostDetachFromWall()
                "drag_host" -> {
                    if (!SyncState.hostScreenActive) continue
                    SyncState.hostScreenTween = null
                    val (headPos, _) = sampleHeadPose()
                    val res = WallSnapSolver.applyDragDelta(
                        currentPose = SyncState.hostScreenPoseWorld,
                        currentSize = SyncState.hostScreenSize,
                        currentMode = SyncState.hostPlacementMode,
                        currentWallId = SyncState.hostMountedWallId,
                        worldDelta = Vec3(cmd.dx, cmd.dy, cmd.dz),
                        walls = SyncState.detectedWalls,
                        observerPos = headPos
                    )
                    val release = cmd.argInt != 0
                    if (release && res.magneticPreview != null) {
                        SyncState.hostScreenPoseWorld = res.magneticPreview.pose
                        SyncState.hostScreenSize = res.magneticPreview.size
                        SyncState.hostPlacementMode = PlacementMode.WALL
                        SyncState.hostMountedWallId = res.magneticPreview.wall.id
                        SyncState.magneticSnapWallId = null
                        SyncState.hostDragging = false
                    } else {
                        SyncState.hostScreenPoseWorld = res.pose
                        SyncState.hostScreenSize = res.size
                        SyncState.hostPlacementMode = res.mode
                        SyncState.hostMountedWallId = res.mountedWallId
                        SyncState.magneticSnapWallId = if (!release) res.magneticPreview?.wall?.id else null
                        SyncState.hostDragging = !release
                    }
                }
                "scale_host" -> {
                    if (!SyncState.hostScreenActive) continue
                    val aspect = SyncState.currentAspectRatio()
                    val newW = if (cmd.dx > 0.1f) cmd.dx else SyncState.hostScreenSize.width * cmd.scale
                    val newSize = ScreenSizeMeters(newW, newW / aspect).clamped()
                    if (SyncState.hostPlacementMode == PlacementMode.WALL && SyncState.hostMountedWallId != null) {
                        val wall = SyncState.detectedWalls.firstOrNull { it.id == SyncState.hostMountedWallId }
                        if (wall != null) {
                            val (headPos, _) = sampleHeadPose()
                            val res = WallSnapSolver.snapToWall(wall, headPos, SyncState.hostScreenPoseWorld.position, newSize)
                            SyncState.hostScreenPoseWorld = res.pose
                            SyncState.hostScreenSize = res.size
                        } else SyncState.hostScreenSize = newSize
                    } else SyncState.hostScreenSize = newSize
                }
                "stop_share" -> {
                    if (SyncState.role != "sender") continue
                    EnterpriseVirtualDisplayManager.stopSession()
                    OwnVirtualDisplayHost.pauseVideoIfNotActive()
                    NativeVideoSyncPlayer.stopAndRelease()
                    SyncState.endProjection()
                    if (SyncState.controlHubMinimized) SyncState.issueCommand("show_hub")
                    SyncState.showToast("已结束本次客厅放映")
                    Log.i(SYNC_TAG, "HOST_STOP_SHARE")
                }
                "doc_page" -> {
                    val uri = SyncState.localDocUri
                    if (uri != null && SyncState.localDocPageCount > 1) {
                        val nextPage = (SyncState.localDocPageIndex + cmd.argInt).coerceIn(0, SyncState.localDocPageCount - 1)
                        if (nextPage != SyncState.localDocPageIndex) {
                            val rendered = withContext(Dispatchers.IO) {
                                DocumentPickActivity.renderDocumentPage(context, uri, nextPage)
                            }
                            if (rendered != null) {
                                SyncState.localDocPageIndex = nextPage
                                SyncState.localDocPageCount = rendered.second
                                SyncState.offerCleanDocumentBitmap(rendered.first, "LocalDoc:${SyncState.localDocName}")
                            }
                        }
                    }
                }
                "web_action" -> OwnVirtualDisplayHost.navigateAction(cmd.argStr.ifBlank { "reload" })
                "web_scroll" -> OwnVirtualDisplayHost.scrollWebBy(cmd.argInt)
                "video_toggle" -> NativeVideoSyncPlayer.togglePlayPause()
                "video_restart" -> NativeVideoSyncPlayer.restart()
                "video_seek_by" -> NativeVideoSyncPlayer.seekBy(cmd.argInt.toLong())
                "video_rate_cycle" -> NativeVideoSyncPlayer.cyclePlaybackRate()
                "cycle_dim" -> {
                    val vals = CinemaDimLevel.entries
                    val next = vals[(vals.indexOf(SyncState.cinemaDimLevel) + 1) % vals.size]
                    SyncState.cinemaDimLevel = next
                    SyncState.showToast("观影氛围：${next.label}")
                }
                "toggle_audio_anti_echo" -> {
                    val next = when (SyncState.cinemaAudioMode) {
                        CinemaAudioMode.BOTH_HEADPHONES -> CinemaAudioMode.HOST_SPEAKER_ONLY
                        CinemaAudioMode.HOST_SPEAKER_ONLY -> CinemaAudioMode.LOCAL_MUTED
                        CinemaAudioMode.LOCAL_MUTED -> CinemaAudioMode.BOTH_HEADPHONES
                    }
                    NativeVideoSyncPlayer.setAudioMode(next)
                    SyncState.showToast("声音模式：${next.label}")
                }
                "send_reaction" -> {
                    if (SyncState.role == "receiver" && !SyncState.hostAlive) continue
                    val kind = runCatching { CinemaReactionKind.valueOf(cmd.argStr) }.getOrDefault(CinemaReactionKind.LOVE)
                    val hub = SyncState.hubClient()
                    stageScope.launch(Dispatchers.IO) {
                        hub.postReaction(kind, SyncState.deviceDisplayName, SyncState.role)
                    }
                    SyncState.activeReaction = CinemaReactionEvent(
                        seq = -System.currentTimeMillis(),
                        senderName = SyncState.deviceDisplayName,
                        role = SyncState.role,
                        kind = kind,
                        text = kind.label,
                        hubMs = 0L
                    )
                    Log.i(SYNC_TAG, "CINEMA_REACTION_SENT kind=$kind")
                }
                "partner_co_control" -> {
                    if (SyncState.role == "receiver" && SyncState.hostAlive && SyncState.remoteAllowCoControl) {
                        val hub = SyncState.hubClient()
                        stageScope.launch(Dispatchers.IO) {
                            hub.postMediaControl(
                                action = cmd.argStr.ifBlank { "toggle" },
                                deltaMs = cmd.argInt.toLong(),
                                senderName = SyncState.deviceDisplayName
                            )
                        }
                        Log.i(SYNC_TAG, "PARTNER_CO_CONTROL_SENT action=${cmd.argStr} delta=${cmd.argInt}")
                    }
                }
                "enterprise_back" -> EnterpriseVirtualDisplayManager.injectBackKey()
                "clone_create" -> viewerStartClone()
                "clone_drag" -> {
                    if (SyncState.cloneLifecycle != CloneLifecycle.ACTIVE) continue
                    SyncState.cloneTween = null
                    SyncState.clonePoseWorld = Pose3D(
                        SyncState.clonePoseWorld.position + Vec3(cmd.dx, cmd.dy, cmd.dz),
                        SyncState.clonePoseWorld.rotation
                    )
                }
                "clone_scale" -> {
                    if (SyncState.cloneLifecycle != CloneLifecycle.ACTIVE) continue
                    val aspect = if (SyncState.cloneSize.height > 1e-4f) SyncState.cloneSize.width / SyncState.cloneSize.height else 16f / 9f
                    val newW = if (cmd.dx > 0.1f) cmd.dx else SyncState.cloneSize.width * cmd.scale
                    SyncState.cloneSize = ScreenSizeMeters(newW, newW / aspect).clamped(0.42f, 1.65f)
                }
                "clone_recenter" -> {
                    if (SyncState.cloneLifecycle != CloneLifecycle.ACTIVE) continue
                    val (headPos, headFwd) = sampleHeadPose()
                    val (target, _) = computeSafeClonePose(headPos, headFwd, lateralOffsetMeters = 0f, yOffsetMeters = -0.06f)
                    SyncState.cloneTween = ScreenPoseTween(
                        fromPose = SyncState.clonePoseWorld,
                        fromSize = SyncState.cloneSize,
                        toPose = target,
                        toSize = SyncState.cloneSize,
                        startMs = System.currentTimeMillis(),
                        durationMs = 340L
                    )
                }
                "clone_freeze" -> viewerToggleFreezeClone()
                "clone_restore" -> viewerRestoreClone()
                "show_hub" -> {
                    runCatching {
                        val restored = navigator.restoreWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1")
                        if (!restored) navigator.openWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1", null)
                        SyncState.controlHubMinimized = false
                    }
                }
                "minimize_hub" -> {
                    runCatching {
                        val ok = navigator.minimizeWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1")
                        if (!ok) navigator.closeWindowContainer(STUDIO_HUB_WINDOW_ID, "hub-1")
                        SyncState.controlHubMinimized = true
                    }
                }
            }
        }
    }

    val localCinema = stageReady && SyncState.useEmbeddedHub && SyncState.role == "sender"
    val advertising = localCinema && SyncState.embeddedHubRunning && SyncState.hostScreenActive
    DisposableEffect(advertising, SyncState.embeddedHubPort) {
        if (advertising) LanCinemaDiscovery.startAdvertising(context, SyncState.embeddedHubPort)
        onDispose { if (advertising) LanCinemaDiscovery.stopAdvertising() }
    }

    val listening = localCinema && SyncState.embeddedHubRunning && SyncState.canAutoWatch()
    LaunchedEffect(listening, SyncState.sessionVersion) {
        SyncState.nearbyScreenings = emptyList()
        if (!listening) return@LaunchedEffect
        val version = SyncState.sessionVersion
        val self = SyncState.roomId
        var previous: String? = null
        var seen: List<String>? = null
        while (isActive && SyncState.canAutoWatch()) {
            val planes = planeMap.values.toList()
            val eye = SyncState.headPosWorld
            val (films, matches) = withContext(Dispatchers.IO) {
                LanCinemaDiscovery.checkNearby(self, planes, eye)
            }
            if (version != SyncState.sessionVersion || !SyncState.canAutoWatch()) return@LaunchedEffect
            val film = autoWatch(films, matches, SyncState.dismissed)
            // One line per change: which screenings are visible decides what auto-watch may join.
            val hints = LanCinemaDiscovery.hintAges()
            if (films.map { it.roomId } + matches != seen) {
                seen = films.map { it.roomId } + matches
                Log.i(SYNC_TAG, "AUTO_WATCH_CANDIDATES films=${films.map { it.roomId.take(8) }} " +
                    "matched=${matches.map { it.take(8) }} hints=$hints")
            }
            // Leave time for other broadcasters to arrive before committing to one.
            if (film != null && film.screeningKey == previous) {
                Log.i(SYNC_TAG, "AUTO_WATCH_START candidates=${films.size}")
                CinemaSession.join(film)
                return@LaunchedEffect
            }
            SyncState.nearbyScreenings = if (film == null) films else emptyList()
            previous = film?.screeningKey
            delay(if (film != null) 2100L else 1000L)
        }
    }

    LaunchedEffect(stageReady, SyncState.viewerConnection, SyncState.sessionVersion) {
        if (!stageReady || SyncState.watchingKey == null) return@LaunchedEffect
        when (SyncState.viewerConnection) {
            ViewerConnection.RECONNECTING -> {
                delay(15_000)
                CinemaSession.finishWatching("连接中断，正在重新发现附近放映")
            }
            else -> Unit
        }
    }

    // Opening the cinema must not allocate a WebView or navigate to a website.
    val webActive = stageReady && SyncState.role == "sender" &&
        SyncState.openSourceTab == OpenSourceTab.HEADSET_APPS &&
        SyncState.headsetContentMode == HeadsetContentMode.WEB_APP
    DisposableEffect(webActive) {
        if (webActive) OwnVirtualDisplayHost.ensureStarted(context)
        onDispose { if (webActive) OwnVirtualDisplayHost.shutdown() }
    }

    // 0b. Zero-Config Embedded Hub, LAN Discovery & Acoustic Headphone Monitor
    LaunchedEffect(stageReady, SyncState.role, SyncState.useEmbeddedHub, SyncState.roomId, SyncState.sessionVersion) {
        if (!stageReady) return@LaunchedEffect
        EnterpriseVirtualDisplayManager.probeAndBind(context)
        NativeVideoSyncPlayer.refreshAudioRouting(context)

        if (SyncState.role == "sender" && SyncState.useEmbeddedHub) {
            LanCinemaDiscovery.startBrowsing(context)
            val port = withContext(Dispatchers.IO) { EmbeddedCinemaHub.ensureStarted(context) }
            if (port <= 0) SyncState.showToast("放映服务启动失败，请重新打开应用")
        } else {
            LanCinemaDiscovery.stopBrowsing()
            EmbeddedCinemaHub.stop()
        }

        while (isActive) {
            NativeVideoSyncPlayer.refreshAudioRouting(context)
            delay(1600L)
        }
    }

    val sessionReady = stageReady && if (SyncState.role == "sender") {
        !SyncState.useEmbeddedHub || SyncState.embeddedHubRunning
    } else SyncState.viewerConnection != ViewerConnection.BROWSING
    val canSync = sessionReady && (SyncState.role == "sender" || SyncState.hostAlive)

    // Heartbeats run independently of media and reaction polling, even during recovery.
    LaunchedEffect(sessionReady, SyncState.sessionVersion, SyncState.role, SyncState.roomId, SyncState.hubHost, SyncState.hubPort, SyncState.useEmbeddedHub, SyncState.embeddedHubRunning) {
        if (!sessionReady) return@LaunchedEffect
        val hub = SyncState.hubClient()
        val role = SyncState.role
        val version = SyncState.sessionVersion
        while (isActive && version == SyncState.sessionVersion) {
            val snap = withContext(Dispatchers.IO) {
                hub.postPresence(
                    deviceId = SyncState.deviceId,
                    name = SyncState.deviceDisplayName,
                    role = role,
                    aligned = SyncState.roomFrame != null && (role == "sender" || SyncState.viewerDisplayMode == ViewerDisplayMode.ROOM_ALIGNED),
                    viewMode = SyncState.viewerDisplayMode.name,
                    audioMode = SyncState.cinemaAudioMode.name,
                    ready = if (role == "sender") SyncState.hostScreenActive else SyncState.viewerSharedVisible
                )
            }
            if (version != SyncState.sessionVersion) return@LaunchedEffect
            if (role == "receiver") {
                val before = SyncState.viewerConnection
                SyncState.updateViewerPresence(snap, SystemClock.elapsedRealtime())
                if (before != SyncState.viewerConnection) {
                    Log.i(SYNC_TAG, "CINEMA_CONNECTION ${SyncState.viewerConnection} room=${SyncState.roomId}")
                    if (!SyncState.hostAlive) NativeVideoSyncPlayer.stopAndRelease()
                }
            } else {
                SyncState.roomParticipants = snap?.participants.orEmpty()
            }
            delay(1800L)
        }
    }

    // Reaction feed, LAN library and host co-control consumer.
    LaunchedEffect(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId, SyncState.hubHost, SyncState.hubPort) {
        if (!canSync) return@LaunchedEffect
        val hub = SyncState.hubClient()
        var lastReactionSeq = 0L
        var reactionInitialized = false
        var lastControlSeq = 0L
        var controlInitialized = false
        var lastLibraryMs = 0L

        while (isActive) {
            val now = System.currentTimeMillis()
            // Clear expired reaction pill
            SyncState.activeReaction?.let { ev ->
                if ((now - ev.receivedAtLocalMs) > REACTION_TTL_MS) {
                    SyncState.activeReaction = null
                }
            }

            // Reaction poll (properly initializes even when seq starts at 0 so the very first reaction is never dropped!)
            val reacts = withContext(Dispatchers.IO) { hub.fetchReactions(lastReactionSeq) }
            if (reacts != null) {
                if (!reactionInitialized) {
                    lastReactionSeq = reacts.first
                    reactionInitialized = true
                } else if (reacts.second.isNotEmpty()) {
                    lastReactionSeq = reacts.first
                    val latestEv = reacts.second.last()
                    SyncState.activeReaction = latestEv
                    Log.i(SYNC_TAG, "CINEMA_REACTION_RECEIVED seq=${latestEv.seq} from=${latestEv.senderName} text=${latestEv.text}")
                }
            }

            // Host A consumes Partner B / Phone Remote co-control commands & refreshes LAN library
            if (SyncState.role == "sender") {
                val ctrls = withContext(Dispatchers.IO) { hub.fetchMediaControls(lastControlSeq) }
                if (ctrls != null) {
                    if (!controlInitialized) {
                        lastControlSeq = ctrls.first
                        controlInitialized = true
                    } else if (ctrls.second.isNotEmpty()) {
                        lastControlSeq = ctrls.first
                        for (c in ctrls.second) {
                            if (c.action == "load_media" || SyncState.allowPartnerCoControl) {
                                NativeVideoSyncPlayer.applyCoControlAsHost(context, c)
                            }
                        }
                    }
                }
                if ((now - lastLibraryMs) >= 4000L) {
                    lastLibraryMs = now
                    val lib = withContext(Dispatchers.IO) { hub.fetchMediaLibrary() }
                    if (lib.isNotEmpty()) SyncState.lanMediaLibrary = lib
                }
            }

            delay(280L)
        }
    }

    DisposableEffect(Unit) {
        Log.i(SYNC_TAG, "STAGE_MOUNTED role=${SyncState.role} room=${SyncState.roomId}")
        onDispose {
            runCatching { PlaneTrackingManager.stop() }
            LanCinemaDiscovery.stopAdvertising()
            LanCinemaDiscovery.stopBrowsing()
            EmbeddedCinemaHub.stop()
            EnterpriseVirtualDisplayManager.stopSession()
            OwnVirtualDisplayHost.pauseVideoIfNotActive()
            NativeVideoSyncPlayer.attachSurface(null)
            NativeVideoSyncPlayer.stopAndRelease()
            runCatching { nativeVideoSurfaceHolder[0]?.release() }
            nativeVideoSurfaceHolder[0] = null
            runCatching { nativeVideoSrtHolder[0]?.close() }
            nativeVideoSrtHolder[0] = null
            liveTextureHolder[0]?.close()
            frozenCloneTextureHolder[0]?.close()
            SyncState.stageOpen = false
        }
    }

    val dragStartHostPose = remember { arrayOfNulls<Pose3D>(1) }
    val dragStartHostSize = remember { arrayOfNulls<ScreenSizeMeters>(1) }
    val dragStartHostMode = remember { arrayOfNulls<PlacementMode>(1) }
    val dragStartHostWallId = remember { arrayOfNulls<String>(1) }
    val dragStartClonePose = remember { arrayOfNulls<Pose3D>(1) }
    val dragStartCloneSize = remember { arrayOfNulls<ScreenSizeMeters>(1) }
    val activeDragEntity = remember { arrayOfNulls<Entity>(1) }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectSpatialTransformGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { e ->
                        e == sharedScreenEntity || e == sharedVideoEntity ||
                            e == cloneScreenEntity || e == cloneVideoEntity
                    },
                    constraintsRotationAxis = RotationAxis3D.Y,
                    onTransformBegin = { activeDragEntity[0] = null },
                    onTransformEnd = {
                        val target = activeDragEntity[0]
                        if ((target == sharedScreenEntity || target == sharedVideoEntity) && SyncState.role == "sender") {
                            val snapId = SyncState.magneticSnapWallId
                            if (snapId != null) {
                                val wall = SyncState.detectedWalls.firstOrNull { it.id == snapId }
                                if (wall != null) {
                                    val (headPos, _) = sampleHeadPose()
                                    val snapped = WallSnapSolver.snapToWall(
                                        wall, headPos, SyncState.hostScreenPoseWorld.position, SyncState.hostScreenSize
                                    )
                                    SyncState.hostScreenTween = ScreenPoseTween(
                                        fromPose = SyncState.hostScreenPoseWorld,
                                        fromSize = SyncState.hostScreenSize,
                                        toPose = snapped.pose,
                                        toSize = snapped.size,
                                        startMs = System.currentTimeMillis(),
                                        durationMs = 240L
                                    )
                                    SyncState.hostPlacementMode = PlacementMode.WALL
                                    SyncState.hostMountedWallId = wall.id
                                }
                            }
                            SyncState.hostDragging = false
                            SyncState.magneticSnapWallId = null
                        } else if (target == cloneScreenEntity || target == cloneVideoEntity) {
                            SyncState.cloneDragging = false
                        }
                        activeDragEntity[0] = null
                    },
                    onTransformCancel = {
                        SyncState.hostDragging = false
                        SyncState.cloneDragging = false
                        SyncState.magneticSnapWallId = null
                        activeDragEntity[0] = null
                    },
                    onTransform = { value ->
                        val content = spatialContentRef ?: return@detectSpatialTransformGesture
                        val hit = value.targetEntity ?: activeDragEntity[0] ?: return@detectSpatialTransformGesture
                        if (activeDragEntity[0] == null) {
                            activeDragEntity[0] = hit
                            if ((hit == sharedScreenEntity || hit == sharedVideoEntity) && SyncState.role == "sender") {
                                SyncState.hostScreenTween = null
                                SyncState.hostDragging = true
                                dragStartHostPose[0] = SyncState.hostScreenPoseWorld
                                dragStartHostSize[0] = SyncState.hostScreenSize
                                dragStartHostMode[0] = SyncState.hostPlacementMode
                                dragStartHostWallId[0] = SyncState.hostMountedWallId
                            } else if ((hit == cloneScreenEntity || hit == cloneVideoEntity) && SyncState.cloneLifecycle == CloneLifecycle.ACTIVE) {
                                SyncState.cloneTween = null
                                SyncState.cloneDragging = true
                                dragStartClonePose[0] = SyncState.clonePoseWorld
                                dragStartCloneSize[0] = SyncState.cloneSize
                            } else if ((hit == sharedScreenEntity || hit == sharedVideoEntity) &&
                                SyncState.role == "receiver" &&
                                SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER
                            ) {
                                SyncState.viewerPersonalPinned = true
                                viewerTransition = null
                                dragStartHostPose[0] = SyncState.viewerSharedPoseWorld
                                dragStartHostSize[0] = SyncState.viewerSharedSize
                            }
                        }

                        val meterDelta = content.convertSize(
                            Vector3(value.dragAmount.x, -value.dragAmount.y, value.dragAmount.z),
                            ViewCoordinateSpace.Local,
                            content.localSpatialCoordinateSpace
                        )
                        val worldDelta = Vec3(meterDelta.x, meterDelta.y, meterDelta.z)
                        val scaleFactor = value.scaleValue.takeIf { it.isFinite() && it > 0.25f && it < 4f } ?: 1f
                        val yawDeltaRad = Math.toRadians(value.rotation.degree.toDouble()).toFloat()

                        if ((activeDragEntity[0] == sharedScreenEntity || activeDragEntity[0] == sharedVideoEntity) &&
                            SyncState.role == "sender" && SyncState.hostScreenActive
                        ) {
                            val basePose = dragStartHostPose[0] ?: SyncState.hostScreenPoseWorld
                            val baseSize = dragStartHostSize[0] ?: SyncState.hostScreenSize
                            val baseMode = dragStartHostMode[0] ?: SyncState.hostPlacementMode
                            val baseWallId = dragStartHostWallId[0]
                            val scaledSize = ScreenSizeMeters(baseSize.width * scaleFactor, baseSize.height * scaleFactor).clamped()
                            val rotatedBase = if (baseMode == PlacementMode.FLOATING && abs(yawDeltaRad) > 0.005f) {
                                Pose3D(basePose.position, (quatFromYawRadians(yawDeltaRad) * basePose.rotation).normalized())
                            } else basePose
                            val (headPos, _) = sampleHeadPose()
                            val res = WallSnapSolver.applyDragDelta(
                                currentPose = rotatedBase,
                                currentSize = scaledSize,
                                currentMode = baseMode,
                                currentWallId = baseWallId,
                                worldDelta = worldDelta,
                                walls = SyncState.detectedWalls,
                                observerPos = headPos
                            )
                            SyncState.hostScreenPoseWorld = res.pose
                            SyncState.hostScreenSize = res.size
                            SyncState.hostPlacementMode = res.mode
                            SyncState.hostMountedWallId = res.mountedWallId
                            SyncState.magneticSnapWallId = res.magneticPreview?.wall?.id
                        } else if ((activeDragEntity[0] == sharedScreenEntity || activeDragEntity[0] == sharedVideoEntity) &&
                            SyncState.role == "receiver" &&
                            SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER
                        ) {
                            val basePose = dragStartHostPose[0] ?: SyncState.viewerSharedPoseWorld
                            val baseSize = dragStartHostSize[0] ?: SyncState.viewerSharedSize
                            SyncState.viewerSharedPoseWorld = Pose3D(basePose.position + worldDelta, basePose.rotation)
                            SyncState.viewerSharedSize = ScreenSizeMeters(baseSize.width * scaleFactor, baseSize.height * scaleFactor).clamped()
                        } else if ((activeDragEntity[0] == cloneScreenEntity || activeDragEntity[0] == cloneVideoEntity) &&
                            SyncState.cloneLifecycle == CloneLifecycle.ACTIVE
                        ) {
                            val basePose = dragStartClonePose[0] ?: SyncState.clonePoseWorld
                            val baseSize = dragStartCloneSize[0] ?: SyncState.cloneSize
                            val scaledSize = ScreenSizeMeters(baseSize.width * scaleFactor, baseSize.height * scaleFactor).clamped(0.42f, 1.65f)
                            val newRot = if (abs(yawDeltaRad) > 0.005f) {
                                (quatFromYawRadians(yawDeltaRad) * basePose.rotation).normalized()
                            } else basePose.rotation
                            SyncState.clonePoseWorld = Pose3D(basePose.position + worldDelta, newRot)
                            SyncState.cloneSize = scaledSize
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectSpatialTapGesture(
                    context = context,
                    targetedToEntity = TargetEntity.any { e ->
                        e == sharedScreenEntity || e == sharedVideoEntity || wallHighlightSlots.any { it.entity == e }
                    },
                    onTap = { tap ->
                        // 1) Host A spatial wall picker
                        if (SyncState.role == "sender" && SyncState.wallPickerActive) {
                            val slot = wallHighlightSlots.firstOrNull { it.entity == tap.targetEntity }
                            val wall = SyncState.detectedWalls.firstOrNull { it.id == slot?.boundWallId }
                            if (wall != null) {
                                hostCastToWall(wall)
                                return@detectSpatialTapGesture
                            }
                        }
                        // 2) Viewer B manual 2-second wall alignment fallback!
                        if (SyncState.role == "receiver" && SyncState.viewerManualAlignActive) {
                            val slot = wallHighlightSlots.firstOrNull { it.entity == tap.targetEntity }
                            val wall = SyncState.detectedWalls.firstOrNull { it.id == slot?.boundWallId }
                            if (wall != null) {
                                val remote = SyncState.remoteWindow
                                if (remote == null || remote.placementMode != "WALL" ||
                                    (remote.hasReferenceField && remote.reference == null)) {
                                    SyncState.viewerManualAlignActive = false
                                    SyncState.showToast("请等待对方将银幕贴墙")
                                    return@detectSpatialTapGesture
                                }
                                SyncState.manualWallId = wall.id
                                SyncState.manualReferenceId = remote.reference?.referenceId ?: remote.mountedWallId
                                SyncState.viewerPersonalPinned = false
                                SyncState.viewerManualAlignActive = false
                                Log.i(SYNC_TAG, "VIEWER_MANUAL_WALL_ALIGN wall=${wall.id}")
                                return@detectSpatialTapGesture
                            }
                        }
                        // 3) Direct screen tap (Play/Pause for movie, touch forwarding for Web/Enterprise)
                        if (SyncState.role == "sender" && SyncState.hostScreenActive &&
                            (tap.targetEntity == sharedScreenEntity || tap.targetEntity == sharedVideoEntity)
                        ) {
                            val content = spatialContentRef
                            var nx = 0.5f
                            var ny = 0.5f
                            if (content != null) {
                                runCatching {
                                    val stageHit = content.convertPosition(
                                        Vector3(tap.position.x, tap.position.y, tap.position.z),
                                        ViewCoordinateSpace.Local,
                                        content.localSpatialCoordinateSpace
                                    )
                                    val localHit = (tap.targetEntity ?: sharedScreenEntity).convertPositionFrom(stageHit, stageReference)
                                    nx = (localHit.x + 0.5f).coerceIn(0f, 1f)
                                    ny = (0.5f - localHit.y).coerceIn(0f, 1f)
                                }
                            }
                            when {
                                SyncState.openSourceTab == OpenSourceTab.HEADSET_APPS &&
                                    SyncState.headsetContentMode == HeadsetContentMode.WEB_APP ->
                                    OwnVirtualDisplayHost.injectNormalizedTap(nx, ny)
                                SyncState.openSourceTab == OpenSourceTab.HEADSET_APPS &&
                                    SyncState.headsetContentMode == HeadsetContentMode.LOCAL_VIDEO ->
                                    NativeVideoSyncPlayer.togglePlayPause()
                                SyncState.openSourceTab == OpenSourceTab.ENTERPRISE_VD ->
                                    EnterpriseVirtualDisplayManager.injectNormalizedTap(nx, ny)
                            }
                        } else if (SyncState.role == "receiver" && SyncState.isViewerNativeVideoMode() &&
                            SyncState.remoteAllowCoControl &&
                            (tap.targetEntity == sharedScreenEntity || tap.targetEntity == sharedVideoEntity)
                        ) {
                            SyncState.issueCommand("partner_co_control", argStr = "toggle")
                        }
                    }
                )
            },
        attachments = {
            AttachmentPanel(
                id = SHARED_BAR_ATTACHMENT_ID,
                size = IntSize(1620, 114),
                alignment = AttachmentPanelComponent.Alignment.CENTER
            ) {
                PicoTheme {
                    SharedScreenFloatingBar()
                }
            }
            AttachmentPanel(
                id = CLONE_BAR_ATTACHMENT_ID,
                size = IntSize(1240, 114),
                alignment = AttachmentPanelComponent.Alignment.CENTER
            ) {
                PicoTheme {
                    CloneScreenFloatingBar()
                }
            }
            AttachmentPanel(
                id = REACTION_BANNER_ATTACHMENT_ID,
                size = IntSize(480, 86),
                alignment = AttachmentPanelComponent.Alignment.CENTER
            ) {
                PicoTheme {
                    CinemaReactionFloatingPill()
                }
            }
            AttachmentPanel(
                id = DOCK_PILL_ATTACHMENT_ID,
                size = IntSize(640, 96),
                alignment = AttachmentPanelComponent.Alignment.CENTER
            ) {
                PicoTheme {
                    PersistentSpatialDockPill()
                }
            }
        },
        initial = { content, attachments ->
            spatialContentRef = content
            content.addEntity(stageReference)
            content.addEntity(cameraAnchor)

            val panelMesh = MeshResource.createVideoPanel(1f, 1f, 0.02f)
            val bezelMesh = MeshResource.createVideoPanel(1f, 1f, 0.028f)
            val backdropMesh = MeshResource.createVideoPanel(1f, 1f, 0.045f)

            // 1. Shared Master Screen + Frosted Bezel + Ambient Cinema Dimming Backdrop
            val sMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(1f, 1f, 1f, 1f))
            }
            val sModel = ModelComponent(panelMesh, sMat).apply { isVisible = false }
            sharedScreenEntity.components.set(sModel)
            sharedScreenEntity.createCollisionShapes(false)
            sharedScreenEntity.components.set(InteractableComponent())
            sharedScreenEntity.components.set(HoverEffectComponent())
            sharedScreenEntity.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
            content.addEntity(sharedScreenEntity)

            val sbMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(0.93f, 0.94f, 0.96f, 1f))
                setOpacity(0.54f)
            }
            val sbModel = ModelComponent(bezelMesh, sbMat).apply { isVisible = false }
            sharedBezelEntity.components.set(sbModel)
            sharedBezelEntity.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
            content.addEntity(sharedBezelEntity)

            val bdMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(1f, 1f, 1f, 1f))
                setOpacity(0.0f)
                runCatching {
                    val softShadowBmp = createCinemaShadowBackdropBitmap()
                    try {
                        setBaseColorTexture(TextureResource.create(softShadowBmp))
                    } finally {
                        softShadowBmp.recycle()
                    }
                }
            }
            val bdModel = ModelComponent(backdropMesh, bdMat).apply { isVisible = false }
            sharedBackdropEntity.components.set(bdModel)
            sharedBackdropEntity.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
            content.addEntity(sharedBackdropEntity)

            // 2. Viewer B Personal Cloned Screen + Frosted Graphite-Silver Rim
            val cMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(1f, 1f, 1f, 1f))
            }
            val cModel = ModelComponent(panelMesh, cMat).apply { isVisible = false }
            cloneScreenEntity.components.set(cModel)
            cloneScreenEntity.createCollisionShapes(false)
            cloneScreenEntity.components.set(InteractableComponent())
            cloneScreenEntity.components.set(HoverEffectComponent())
            cloneScreenEntity.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
            content.addEntity(cloneScreenEntity)

            val cbMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setCullingMode(MaterialCullingMode.NONE)
                setBaseColor(Color4(0.84f, 0.86f, 0.90f, 1f))
                setOpacity(0.66f)
            }
            val cbModel = ModelComponent(bezelMesh, cbMat).apply { isVisible = false }
            cloneBezelEntity.components.set(cbModel)
            cloneBezelEntity.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
            content.addEntity(cloneBezelEntity)

            // 2b. Zero-Copy Hardware Native Video Entities
            try {
                val srt = SurfaceRenderTexture(1920, 1080, 3, TextureUsageFlag.TEXTURE_USAGE_NONE)
                val videoSurface = srt.acquireSurface()
                nativeVideoSrtHolder[0] = srt
                nativeVideoSurfaceHolder[0] = videoSurface

                val svMat = VideoMaterial(
                    BlendingMode.OPAQUE, VideoDimensionMode.MONO, MaterialCullingMode.NONE, Color4(1f, 1f, 1f, 1f)
                ).apply { bindSurfaceRenderTexture(srt) }
                sharedVideoEntity.components.set(VideoComponent(panelMesh, svMat))
                sharedVideoEntity.createCollisionShapes(false)
                sharedVideoEntity.components.set(InteractableComponent())
                sharedVideoEntity.components.set(HoverEffectComponent())
                content.addEntity(sharedVideoEntity)
                setEntityVisible(sharedVideoEntity, false)

                val cvMat = VideoMaterial(
                    BlendingMode.OPAQUE, VideoDimensionMode.MONO, MaterialCullingMode.NONE, Color4(1f, 1f, 1f, 1f)
                ).apply { bindSurfaceRenderTexture(srt) }
                cloneVideoEntity.components.set(VideoComponent(panelMesh, cvMat))
                cloneVideoEntity.createCollisionShapes(false)
                cloneVideoEntity.components.set(InteractableComponent())
                cloneVideoEntity.components.set(HoverEffectComponent())
                content.addEntity(cloneVideoEntity)
                setEntityVisible(cloneVideoEntity, false)

                NativeVideoSyncPlayer.attachSurface(videoSurface)
                Log.i(SYNC_TAG, "STAGE_NATIVE_VIDEO_SURFACE_READY 1920x1080 zeroCopy=true")
            } catch (t: Throwable) {
                Log.e(SYNC_TAG, "STAGE_NATIVE_VIDEO_INIT_ERR ${t.message}", t)
            }

            // 3. Wall Highlight Target Pool (neutral frosted silver-pearl when picking, subtle green when snapping)
            wallHighlightSlots.clear()
            repeat(MAX_WALL_HIGHLIGHTS) {
                val e = Entity()
                val wMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setCullingMode(MaterialCullingMode.NONE)
                    setBaseColor(Color4(0.88f, 0.91f, 0.96f, 1f))
                    setOpacity(0.28f)
                }
                val wModel = ModelComponent(bezelMesh, wMat).apply { isVisible = false }
                e.components.set(wModel)
                e.createCollisionShapes(false)
                e.components.set(InteractableComponent())
                e.components.set(HoverEffectComponent())
                e.components.set(TransformComponent(Vector3(0f, -50f, 0f), Quat.identity(), Vector3.ONE))
                content.addEntity(e)
                wallHighlightSlots.add(WallHighlightSlot(e, wModel, wMat))
            }

            // 4. Bind 3D Floating Attachment Panels
            val sBar = attachments.entity(SHARED_BAR_ATTACHMENT_ID)
            val cBar = attachments.entity(CLONE_BAR_ATTACHMENT_ID)
            val rBanner = attachments.entity(REACTION_BANNER_ATTACHMENT_ID)
            val dPill = attachments.entity(DOCK_PILL_ATTACHMENT_ID)
            listOf(sBar, cBar, rBanner, dPill).forEach { ent ->
                if (ent != null) {
                    content.addEntity(ent)
                    setEntityVisible(ent, false)
                }
            }

            sharedBarEntity = sBar
            cloneBarEntity = cBar
            reactionBannerEntity = rBanner
            dockPillEntity = dPill
            sharedScreenMat = sMat
            sharedScreenModel = sModel
            sharedBezelMat = sbMat
            sharedBezelModel = sbModel
            sharedBackdropMat = bdMat
            sharedBackdropModel = bdModel
            cloneScreenMat = cMat
            cloneScreenModel = cModel
            cloneBezelMat = cbMat
            cloneBezelModel = cbModel
            stageReady = true
            Log.i(SYNC_TAG, "STAGE_ENTITY_READY role=${SyncState.role}")
        }
    )

    // Permission can arrive after the stage opens, or be revoked in settings.
    LaunchedEffect(stageReady, SyncState.spatialDataGranted) {
        if (!stageReady) return@LaunchedEffect
        var loggedSampleCount = 0

        fun refreshWallsState() {
            val allPlanes = planeMap.values.toList()
            val usable = RoomFrameSolver.filterUsableWalls(allPlanes)
                .sortedByDescending { it.width * it.height }
            val obstacles = RoomFrameSolver.filterWallObstacles(allPlanes)
            SyncState.detectedPlaneCount = planeMap.size
            SyncState.detectedWallCount = usable.size
            SyncState.detectedWalls = usable
            SyncState.detectedNonWallObstacles = obstacles
        }

        if (!SyncState.spatialDataGranted) {
            planeMap.clear()
            refreshWallsState()
            SyncState.roomFrame = null
            SyncState.roomStatus = "未授权空间数据，可使用眼前巨幕"
            runCatching { PlaneTrackingManager.stop() }
            Log.i(SYNC_TAG, "PLANE_PERMISSION_PENDING")
            return@LaunchedEffect
        }

        fun ingestPlane(anchor: PlaneAnchor) {
            val obs = extractPlaneObservation(anchor, logDetail = loggedSampleCount < 6)
            if (loggedSampleCount < 6) loggedSampleCount += 1
            planeMap[anchor.anchorUUID] = obs
            refreshWallsState()
        }

        runCatching {
            PlaneTrackingManager.start()
            Log.i(SYNC_TAG, "PLANE_TRACKING_STARTED state=${PlaneTrackingManager.state}")
        }.onFailure {
            SyncState.roomStatus = "墙面识别暂不可用，可使用悬浮/随身巨幕"
        }

        launch {
            runCatching {
                PlaneTrackingManager.anchorUpdates().collect { update ->
                    val anchor = update.anchor as? PlaneAnchor ?: return@collect
                    when (update.event) {
                        AnchorUpdate.Event.REMOVED -> {
                            planeMap.remove(anchor.anchorUUID)
                            refreshWallsState()
                        }
                        else -> ingestPlane(anchor)
                    }
                }
            }
        }

        launch {
            while (isActive) {
                runCatching {
                    val snapshot = PlaneTrackingManager.loadAllAnchors()
                    val current = snapshot.mapTo(mutableSetOf()) { it.anchorUUID }
                    if (planeMap.keys.retainAll(current)) refreshWallsState()
                    for (a in snapshot) ingestPlane(a)
                }
                delay(if (SyncState.roomFrame == null) 900L else 2500L)
            }
        }
    }

    // 2. Publish the mounting wall, not an independently chosen room origin.
    // The legacy endpoint remains available for old peers and discovery probes.
    LaunchedEffect(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId,
        SyncState.hubHost, SyncState.hubPort, SyncState.useEmbeddedHub, SyncState.embeddedHubRunning) {
        if (!canSync || SyncState.role != "sender") return@LaunchedEffect
        val hub = SyncState.hubClient()
        var published: RoomFrame? = null
        var mount: RoomFrame? = null
        while (isActive) {
            val mounted = SyncState.hostMountedWallId.takeIf {
                SyncState.hostScreenActive && SyncState.hostPlacementMode == PlacementMode.WALL
            }
            val frame = RoomFrameSolver.projectionFrame(planeMap.values.toList(), sampleHeadPose().first, mounted)
            if (frame != null && frame.matchedPlaneId != SyncState.roomFrame?.matchedPlaneId) {
                Log.i(SYNC_TAG, "ROOM_FRAME_LOCKED role=sender plane=${frame.matchedPlaneId}")
            }
            if (mounted == null || SyncState.hostDragging || SyncState.hostScreenTween != null) {
                mount = null
            } else if (frame != null) {
                SyncState.hostScreenPoseWorld = RoomFrameSolver.followMount(
                    mount, frame, mounted, SyncState.hostScreenPoseWorld
                )
                mount = frame
            }
            SyncState.roomFrame = frame
            if (frame != null && published != frame) {
                SyncState.roomStatus = "已识别客厅墙面"
                if (withContext(Dispatchers.IO) { hub.publishAnchor(frame) }) {
                    published = frame
                    Log.i(SYNC_TAG, "ROOM_ANCHOR_PUBLISHED room=${SyncState.roomId}")
                }
            }
            delay(500L)
        }
    }

    // 3. 3D Scene Animation, Ambient Dimming, Reaction Banner & Persistent Dock Loop
    LaunchedEffect(stageReady) {
        if (!stageReady) return@LaunchedEffect
        while (isActive) {
            val now = System.currentTimeMillis()
            val (headPos, headFwd) = sampleHeadPose()
            SyncState.headPosWorld = headPos
            SyncState.headForwardWorld = headFwd

            SyncState.hostScreenTween?.let { tween ->
                val (p, s) = tween.sample(now)
                SyncState.hostScreenPoseWorld = p
                SyncState.hostScreenSize = s
                if (tween.isFinished(now)) SyncState.hostScreenTween = null
            }

            SyncState.cloneTween?.let { tween ->
                when (SyncState.cloneLifecycle) {
                    CloneLifecycle.ANIMATING_IN -> {
                        val (p, s) = tween.sample(now)
                        SyncState.clonePoseWorld = p
                        SyncState.cloneSize = s
                        if (tween.isFinished(now)) {
                            SyncState.cloneTween = null
                            SyncState.cloneLifecycle = CloneLifecycle.ACTIVE
                            Log.i(SYNC_TAG, "VIEWER_CLONE_ACTIVE pos=${p.position}")
                        }
                    }
                    CloneLifecycle.ANIMATING_RESTORE -> {
                        val (p, s) = tween.sample(
                            now,
                            dynamicToPose = SyncState.viewerSharedPoseWorld,
                            dynamicToSize = SyncState.viewerSharedSize
                        )
                        SyncState.clonePoseWorld = p
                        SyncState.cloneSize = s
                        if (tween.isFinished(now)) {
                            SyncState.cloneTween = null
                            SyncState.cloneLifecycle = CloneLifecycle.INACTIVE
                            SyncState.cloneFrozen = false
                            frozenCloneTextureHolder[0]?.close()
                            frozenCloneTextureHolder[0] = null
                            SyncState.showToast("已平滑还原至客厅巨幕")
                            Log.i(SYNC_TAG, "VIEWER_CLONE_RESTORED")
                        }
                    }
                    else -> {
                        val (p, s) = tween.sample(now)
                        SyncState.clonePoseWorld = p
                        SyncState.cloneSize = s
                        if (tween.isFinished(now)) SyncState.cloneTween = null
                    }
                }
            }

            val showShared = if (SyncState.role == "sender") SyncState.hostScreenActive else SyncState.viewerSharedVisible
            if (SyncState.role != "receiver" || !showShared || viewerTransition?.isFinished(now) == true) {
                viewerTransition = null
            }
            val transition = viewerTransition?.sample(now, SyncState.viewerSharedPoseWorld, SyncState.viewerSharedSize)
            val sharedPose = if (SyncState.role == "sender") SyncState.hostScreenPoseWorld
                else transition?.first ?: SyncState.viewerSharedPoseWorld
            val sharedSize = if (SyncState.role == "sender") SyncState.hostScreenSize
                else transition?.second ?: SyncState.viewerSharedSize
            val useNativeVideo = if (SyncState.role == "sender") {
                SyncState.isHostNativeVideoMode() && SyncState.nativeVideoPrepared
            } else {
                SyncState.isViewerNativeVideoMode() && SyncState.nativeVideoPrepared
            }

            sharedScreenModel?.isVisible = showShared && !useNativeVideo
            setEntityVisible(sharedVideoEntity, showShared && useNativeVideo)
            sharedBezelModel?.isVisible = showShared

            val dimLevel = SyncState.cinemaDimLevel
            val showBackdrop = showShared && dimLevel != CinemaDimLevel.BRIGHT
            sharedBackdropModel?.isVisible = showBackdrop

            if (showShared) {
                if (useNativeVideo) {
                    applyWorldTransform(sharedVideoEntity, sharedPose, Vec3(sharedSize.width, sharedSize.height, 1f))
                } else {
                    applyWorldTransform(sharedScreenEntity, sharedPose, Vec3(sharedSize.width, sharedSize.height, 1f))
                }
                val (bezelPose, bezelScale) = WallSnapSolver.bezelPoseAndScale(sharedPose, sharedSize, 0.014f)
                applyWorldTransform(sharedBezelEntity, bezelPose, bezelScale)

                if (showBackdrop) {
                    val (bdPose, bdScale) = WallSnapSolver.cinemaBackdropPoseAndScale(
                        sharedPose, sharedSize, darkTheater = dimLevel == CinemaDimLevel.THEATER_DARK
                    )
                    applyWorldTransform(sharedBackdropEntity, bdPose, bdScale)
                    sharedBackdropMat?.setBaseColor(Color4(1f, 1f, 1f, 1f))
                    sharedBackdropMat?.setOpacity(dimLevel.backdropOpacity)
                }

                val isClonedOnViewer = SyncState.role == "receiver" &&
                    (SyncState.cloneLifecycle == CloneLifecycle.ACTIVE || SyncState.cloneLifecycle == CloneLifecycle.ANIMATING_IN)
                val dimShared = isClonedOnViewer && SyncState.dimSharedWhileCloned
                sharedScreenMat?.setBaseColor(if (dimShared) Color4(0.68f, 0.71f, 0.78f, 1f) else Color4(1f, 1f, 1f, 1f))

                val bezelColor = when {
                    SyncState.role == "sender" && SyncState.magneticSnapWallId != null -> Color4(0.74f, 0.77f, 0.82f, 1f)
                    SyncState.role == "sender" && SyncState.hostDragging -> Color4(0.96f, 0.97f, 0.99f, 1f)
                    dimShared -> Color4(0.74f, 0.77f, 0.82f, 1f)
                    else -> Color4(0.93f, 0.94f, 0.96f, 1f)
                }
                sharedBezelMat?.setBaseColor(bezelColor)
                sharedBezelMat?.setOpacity(
                    if (SyncState.hostDragging || SyncState.magneticSnapWallId != null) 0.80f
                    else if (dimShared) 0.34f
                    else dimLevel.bezelOpacity
                )

                val barScale = if (SyncState.hostPlacementMode == PlacementMode.WALL ||
                    SyncState.remoteWindow?.placementMode == "WALL"
                ) 1.88f else 1.48f
                val barPose = WallSnapSolver.toolbarPoseBelow(sharedPose, sharedSize, gapMeters = 0.125f)
                sharedBarEntity?.let { bar ->
                    setEntityVisible(bar, true)
                    applyWorldTransform(bar, barPose, Vec3(barScale, barScale, 1f))
                }

                // Co-watching reaction frosted pill above the top edge of the cinema screen
                val hasReaction = SyncState.activeReaction != null
                reactionBannerEntity?.let { rEnt ->
                    setEntityVisible(rEnt, hasReaction)
                    if (hasReaction) {
                        val rPose = WallSnapSolver.reactionBannerPoseAbove(sharedPose, sharedSize, gapMeters = 0.095f)
                        applyWorldTransform(rEnt, rPose, Vec3(barScale * 0.82f, barScale * 0.82f, 1f))
                    }
                }

                // Offscreen gaze direction guidance for Viewer B!
                SyncState.offscreenDirectionHint = if (SyncState.role == "receiver" && !isClonedOnViewer) {
                    WallSnapSolver.computeOffscreenDirectionHint(headPos, headFwd, sharedPose.position)
                } else ""
            } else {
                setEntityVisible(sharedBarEntity, false)
                setEntityVisible(reactionBannerEntity, false)
                SyncState.offscreenDirectionHint = ""
            }

            // Personal Clone Screen + Rim + Bar
            val showClone = SyncState.role == "receiver" && SyncState.cloneLifecycle != CloneLifecycle.INACTIVE
            val useNativeVideoOnClone = showClone && useNativeVideo && !SyncState.cloneFrozen
            cloneScreenModel?.isVisible = showClone && !useNativeVideoOnClone
            setEntityVisible(cloneVideoEntity, useNativeVideoOnClone)
            cloneBezelModel?.isVisible = showClone
            if (showClone) {
                if (useNativeVideoOnClone) {
                    applyWorldTransform(cloneVideoEntity, SyncState.clonePoseWorld, Vec3(SyncState.cloneSize.width, SyncState.cloneSize.height, 1f))
                } else {
                    applyWorldTransform(cloneScreenEntity, SyncState.clonePoseWorld, Vec3(SyncState.cloneSize.width, SyncState.cloneSize.height, 1f))
                }
                val (cBezelPose, cBezelScale) = WallSnapSolver.bezelPoseAndScale(SyncState.clonePoseWorld, SyncState.cloneSize, 0.014f)
                applyWorldTransform(cloneBezelEntity, cBezelPose, cBezelScale)
                val cloneBezelColor = when {
                    SyncState.cloneDragging -> Color4(0.95f, 0.96f, 0.98f, 1f)
                    SyncState.cloneFrozen -> Color4(0.86f, 0.73f, 0.48f, 1f) // Muted warm champagne when frozen
                    else -> Color4(0.84f, 0.86f, 0.90f, 1f)
                }
                cloneBezelMat?.setBaseColor(cloneBezelColor)
                cloneBezelMat?.setOpacity(if (SyncState.cloneDragging) 0.82f else 0.68f)

                val showCloneBar = SyncState.cloneLifecycle == CloneLifecycle.ACTIVE
                cloneBarEntity?.let { bar ->
                    setEntityVisible(bar, showCloneBar)
                    if (showCloneBar) {
                        val cBarPose = WallSnapSolver.toolbarPoseBelow(SyncState.clonePoseWorld, SyncState.cloneSize, gapMeters = 0.10f)
                        applyWorldTransform(bar, cBarPose, Vec3(1.30f, 1.30f, 1f))
                    }
                }
            } else {
                setEntityVisible(cloneBarEntity, false)
            }

            // Persistent Spatial Dock Pill:
            //   Shown when (a) Hub is minimized & no screen is open, OR (b) Viewer B is looking away from the wall screen!
            val showDock = (SyncState.controlHubMinimized && !showShared && !showClone) ||
                (SyncState.role == "receiver" && showShared && SyncState.offscreenDirectionHint.isNotBlank())
            dockPillEntity?.let { dock ->
                setEntityVisible(dock, showDock)
                if (showDock) {
                    val dockPose = WallSnapSolver.computePoseInFrontOfUser(headPos, headFwd, distanceMeters = 1.25f, verticalOffset = -0.34f)
                    applyWorldTransform(dock, dockPose, Vec3(1.18f, 1.18f, 1f))
                }
            }

            // Wall Highlight Target Overlays (Host wall picker, Viewer manual align, or magnetic snap)
            val walls = SyncState.detectedWalls
            val pickerOn = (SyncState.role == "sender" && SyncState.wallPickerActive) ||
                (SyncState.role == "receiver" && SyncState.viewerManualAlignActive)
            val snapWallId = if (SyncState.role == "sender") SyncState.magneticSnapWallId else null
            wallHighlightSlots.forEachIndexed { idx, slot ->
                val wall = walls.getOrNull(idx)
                val shouldShow = wall != null && (pickerOn || (snapWallId != null && wall.id == snapWallId))
                slot.model.isVisible = shouldShow
                slot.boundWallId = if (shouldShow) wall?.id else null
                if (wall != null && (pickerOn || (snapWallId != null && wall.id == snapWallId))) {
                    val basis = WallSnapSolver.buildWallBasis(wall, headPos)
                    val highlightPose = Pose3D(basis.origin + basis.zAxisInward * 0.014f, basis.rotation)
                    applyWorldTransform(
                        slot.entity,
                        highlightPose,
                        Vec3((wall.width - 0.08f).coerceAtLeast(0.5f), (wall.height - 0.08f).coerceAtLeast(0.5f), 1f)
                    )
                    if (wall.id == snapWallId) {
                        slot.material.setBaseColor(Color4(0.74f, 0.77f, 0.82f, 1f))
                        slot.material.setOpacity(0.34f)
                    } else {
                        slot.material.setBaseColor(Color4(0.90f, 0.92f, 0.96f, 1f))
                        slot.material.setOpacity(0.24f)
                    }
                }
            }

            val animating = viewerTransition != null || SyncState.hostScreenTween != null || SyncState.cloneTween != null ||
                SyncState.hostDragging || SyncState.cloneDragging
            delay(if (animating) 20L else 80L)
        }
    }

    val upload = remember(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId,
        SyncState.hubHost, SyncState.hubPort) { HostScanSession() }

    // 4. HOST A: Pose Broadcast + Secondary Route Frame Streamer + Native Video Clock Broadcaster
    LaunchedEffect(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId, SyncState.hubHost, SyncState.hubPort, SyncState.useEmbeddedHub, SyncState.embeddedHubRunning) {
        if (!canSync || SyncState.role != "sender") return@LaunchedEffect
        val hub = SyncState.hubClient()
        var lastWasOpen = false
        var lastPoseSignature = ""
        var lastPublishAtMs = 0L

        launch {
            while (isActive) {
                if (SyncState.hostScreenActive) {
                    val mounted = SyncState.hostMountedWallId.takeIf { SyncState.hostPlacementMode == PlacementMode.WALL }
                    val frame = SyncState.roomFrame?.takeIf { mounted == null || mounted == it.matchedPlaneId }
                    val worldPose = SyncState.hostScreenPoseWorld
                    val size = SyncState.hostScreenSize
                    val roomPose = if (frame != null) RoomFrameSolver.toRoom(frame, worldPose)
                        else Pose3D(Vec3(0f, 0f, 0f), Quat4.IDENTITY)
                    val modeName = SyncState.hostPlacementMode.name
                    val wallId = SyncState.hostMountedWallId ?: ""
                    val kindName = SyncState.currentContentKind()
                    val label = SyncState.currentContentLabel()
                    val dragging = SyncState.hostDragging
                    val dimName = SyncState.cinemaDimLevel.name
                    val pkt = SyncState.currentActivePacket()
                    val frameW = if (SyncState.isHostNativeVideoMode()) SyncState.nativeVideoWidth else (pkt?.width ?: 1280)
                    val frameH = if (SyncState.isHostNativeVideoMode()) SyncState.nativeVideoHeight else (pkt?.height ?: 720)

                    val epoch = if (SyncState.spatialDataGranted) upload.epoch else ""
                    val sig = String.format(
                        "%.3f,%.3f,%.3f|%.3f,%.3f,%.3f,%.3f|%.3fx%.3f|%s|%s|%s|%b|%s|%s",
                        roomPose.position.x, roomPose.position.y, roomPose.position.z,
                        roomPose.rotation.x, roomPose.rotation.y, roomPose.rotation.z, roomPose.rotation.w,
                        size.width, size.height, modeName, wallId, kindName, dragging, dimName, label
                    ) + "|${frame?.signature?.hashCode()}|$worldPose|$epoch"
                    val now = System.currentTimeMillis()
                    if (!lastWasOpen || sig != lastPoseSignature || (now - lastPublishAtMs) > 6000L) {
                        val accepted = withContext(Dispatchers.IO) {
                            hub.publishWindowOpen(
                                windowId = SHARED_WINDOW_ID,
                                roomPose = roomPose,
                                widthMeters = size.width,
                                heightMeters = size.height,
                                widthPx = frameW,
                                heightPx = frameH,
                                contentLabel = label,
                                placementMode = modeName,
                                mountedWallId = wallId,
                                contentKind = kindName,
                                hostDragging = dragging,
                                cinemaDimLevel = dimName,
                                reference = frame,
                                stagePose = worldPose,
                                scanEpoch = epoch
                            )
                        }
                        if (accepted != null && accepted.revision > 0) {
                            val rev = accepted.revision
                            upload.acknowledge(epoch, accepted.scanScope)
                            lastWasOpen = true
                            lastPoseSignature = sig
                            lastPublishAtMs = now
                            SyncState.syncStatus = "正在放映 · ${SyncState.currentPlacementLabel()}"
                            SyncState.lastSentPoseSummary = String.format(
                                "World(%.2f,%.2f,%.2f) %.2f×%.2fm",
                                worldPose.position.x, worldPose.position.y, worldPose.position.z,
                                size.width, size.height
                            )
                            Log.i(SYNC_TAG, "TX_WINDOW_POSE rev=$rev mode=$modeName kind=$kindName dim=$dimName size=${size.width}x${size.height} pos=${worldPose.position}")
                        }
                    }
                } else if (lastWasOpen && !SyncState.hostScreenActive) {
                    val rev = withContext(Dispatchers.IO) { hub.publishWindowClosed(SHARED_WINDOW_ID) }
                    if (rev > 0) {
                        lastWasOpen = false
                        lastPoseSignature = ""
                        SyncState.syncStatus = "已结束放映"
                        Log.i(SYNC_TAG, "TX_WINDOW_CLOSED rev=$rev")
                    }
                }
                delay(120)
            }
        }

        // Route 2 Background Desktop Cast Poller
        launch {
            var lastMetaPollMs = 0L
            var lastCastSeq = 0L
            while (isActive) {
                val now = System.currentTimeMillis()
                if (now - lastMetaPollMs >= 1000L) {
                    lastMetaPollMs = now
                    val st = withContext(Dispatchers.IO) { hub.fetchCastSource() }
                    if (st != null) {
                        SyncState.desktopCastStatus = st
                        if (!st.active && lastCastSeq > 0L) lastCastSeq = 0L
                    }
                }
                val needCastFrames = SyncState.desktopCastStatus.active &&
                    (SyncState.openSourceTab == OpenSourceTab.DESKTOP_CAST || SyncState.hostScreenActive)
                if (needCastFrames) {
                    val f = withContext(Dispatchers.IO) { hub.fetchCastFrame(lastCastSeq) }
                    if (f != null) {
                        val bmp = withContext(Dispatchers.Default) {
                            BitmapFactory.decodeByteArray(f.jpegBytes, 0, f.jpegBytes.size)
                        }
                        if (bmp != null) {
                            lastCastSeq = f.seq
                            SyncState.offerDesktopCastFrame(
                                bmp = bmp,
                                jpeg = f.jpegBytes,
                                width = if (f.width > 0) f.width else bmp.width,
                                height = if (f.height > 0) f.height else bmp.height,
                                source = f.source.ifBlank { "DesktopCast" },
                                remoteSeq = f.seq
                            )
                        }
                    }
                    delay(55)
                } else {
                    delay(280)
                }
            }
        }

        // Native Video Clock Broadcaster & Secondary Clean Frame Streamer
        launch {
            var lastRenderedKey = ""
            var lastUploadedSeq = -1L
            var lastUploadedSourceTag = ""
            var lastWaitingCardMs = 0L
            var lastMediaSyncSentAtMs = 0L
            var lastMediaSyncKey = ""
            var wasPublishingNativeVideo = false

            while (isActive) {
                val now = System.currentTimeMillis()
                if (!SyncState.hostScreenActive) {
                    if (wasPublishingNativeVideo) {
                        wasPublishingNativeVideo = false
                        withContext(Dispatchers.IO) {
                            hub.publishMediaSync(NativeVideoSyncPlayer.snapshotHostMediaSync(active = false))
                        }
                    }
                    delay(140)
                    continue
                }

                val desiredAspect = SyncState.currentAspectRatio()
                val curSize = SyncState.hostScreenSize
                val curAspect = if (curSize.height > 1e-3f) curSize.width / curSize.height else desiredAspect
                if (abs(curAspect - desiredAspect) > 0.04f && !SyncState.hostDragging && SyncState.hostScreenTween == null) {
                    SyncState.hostScreenSize = ScreenSizeMeters(curSize.width, curSize.width / desiredAspect).clamped()
                }

                if (SyncState.isHostNativeVideoMode()) {
                    val syncSnap = NativeVideoSyncPlayer.snapshotHostMediaSync(active = true)
                    val syncKey = "${syncSnap.mediaId}|${syncSnap.mediaPath}|${syncSnap.mediaUrl}|${syncSnap.playing}|${syncSnap.seekEpoch}|${syncSnap.playbackRate}|${syncSnap.allowCoControl}|${syncSnap.cinemaDimLevel}"
                    val shouldPublish = syncSnap.active && (syncKey != lastMediaSyncKey || (now - lastMediaSyncSentAtMs) >= 480L)
                    if (shouldPublish) {
                        val seq = withContext(Dispatchers.IO) { hub.publishMediaSync(syncSnap) }
                        if (seq > 0) {
                            lastMediaSyncKey = syncKey
                            lastMediaSyncSentAtMs = now
                            wasPublishingNativeVideo = true
                            SyncState.lastFrameSeq = seq
                            SyncState.lastFrameSource = "NativeVideoSync"
                        }
                    }
                    if (!SyncState.nativeVideoPrepared) {
                        val waitKey = "WAIT:NATIVE_VIDEO:${SyncState.nativeVideoTitle}:${SyncState.nativeVideoStatus}"
                        if (waitKey != lastRenderedKey || (now - lastWaitingCardMs) > 2000L) {
                            val cardBmp = withContext(Dispatchers.Default) { renderCleanWaitingCard(OpenSourceTab.HEADSET_APPS) }
                            try {
                                val tex = TextureResource.create(cardBmp)
                                sharedScreenMat?.setBaseColorTexture(tex)
                                liveTextureHolder[0]?.close()
                                liveTextureHolder[0] = tex
                                lastRenderedKey = waitKey
                                lastWaitingCardMs = now
                            } finally {
                                cardBmp.recycle()
                            }
                        }
                    }
                    delay(120)
                    continue
                } else if (wasPublishingNativeVideo) {
                    wasPublishingNativeVideo = false
                    lastMediaSyncKey = ""
                    withContext(Dispatchers.IO) {
                        hub.publishMediaSync(NativeVideoSyncPlayer.snapshotHostMediaSync(active = false))
                    }
                }

                val pkt = SyncState.currentActivePacket()
                val tab = SyncState.openSourceTab
                val modeKey = "${tab.name}:${SyncState.headsetContentMode.name}"
                if (pkt != null && !pkt.bitmap.isRecycled) {
                    val renderKey = "$modeKey:${pkt.seq}"
                    if (renderKey != lastRenderedKey) {
                        try {
                            val tex = TextureResource.create(pkt.bitmap)
                            sharedScreenMat?.setBaseColorTexture(tex)
                            liveTextureHolder[0]?.close()
                            liveTextureHolder[0] = tex
                            lastRenderedKey = renderKey
                        } catch (_: Throwable) {
                        }
                    }
                    if (tab != OpenSourceTab.DESKTOP_CAST && (pkt.seq != lastUploadedSeq || modeKey != lastUploadedSourceTag)) {
                        val seq = withContext(Dispatchers.IO) {
                            hub.uploadFrame(pkt.jpegBytes, pkt.width, pkt.height, pkt.source)
                        }
                        if (seq > 0) {
                            lastUploadedSeq = pkt.seq
                            lastUploadedSourceTag = modeKey
                            SyncState.lastFrameSeq = seq
                            SyncState.lastFrameSource = pkt.source
                        }
                    }
                    delay(75)
                } else {
                    val waitKey = "WAIT:$modeKey:${SyncState.desktopCastStatus.castUrls.firstOrNull().orEmpty()}"
                    if (waitKey != lastRenderedKey || (now - lastWaitingCardMs) > 2500L) {
                        val cardBmp = withContext(Dispatchers.Default) { renderCleanWaitingCard(tab) }
                        try {
                            val tex = TextureResource.create(cardBmp)
                            sharedScreenMat?.setBaseColorTexture(tex)
                            liveTextureHolder[0]?.close()
                            liveTextureHolder[0] = tex
                            lastRenderedKey = waitKey
                            lastWaitingCardMs = now
                        } finally {
                            cardBmp.recycle()
                        }
                    }
                    delay(180)
                }
            }
        }
    }

    // Keep tracking while sharing. Only transmit a changed cloud, even if its point count is unchanged.
    LaunchedEffect(upload, SyncState.hostScreenActive, SyncState.spatialDataGranted) {
        val active = canSync && SyncState.role == "sender" && SyncState.hostScreenActive && SyncState.spatialDataGranted
        upload.restart(active)
        if (!active) return@LaunchedEffect
        val hub = SyncState.hubClient()
        val source = MeshScanSource()
        var sentScope = ""
        var sent: ScanCloud? = null
        var publishedAt = 0L
        try {
            source.start(this@LaunchedEffect) { upload.restart(true) }
            while (isActive && SyncState.hostScreenActive) {
                delay(if (sentScope == upload.scope && sent != null) 2500L else 1000L)
                val scope = upload.scope
                if (scope.isEmpty() || source.snapshotId == 0L) continue
                val now = SystemClock.elapsedRealtime()
                if (scope == sentScope && now - publishedAt < SCAN_PUBLISH_GAP_MS) continue
                val cloud = withContext(Dispatchers.Default) { source.cloud() }
                if (upload.scope != scope || !SyncState.spatialDataGranted || !SyncState.hostScreenActive) continue
                val count = cloud.points.size
                if (count < MIN_HOST_SCAN_VOXELS) {
                    if (sentScope == scope) upload.restart(true)
                    continue
                }
                if (scope == sentScope && sent?.points == cloud.points) continue
                val revision = withContext(Dispatchers.IO) { hub.publishScan(cloud, scope) }
                if (revision > 0L && scope == upload.scope) {
                    sentScope = scope
                    sent = cloud
                    publishedAt = now
                    SyncState.scanStatus = "房间扫描 ${count} 点"
                    Log.i(SYNC_TAG, "TX_SCAN rev=$revision voxels=$count anchors=${source.anchorCount}")
                }
            }
        } finally {
            withContext(NonCancellable) { source.stop() }
            SyncState.scanStatus = ""
        }
    }

    // 5. VIEWER B: never carry an old transform through reconnect or a change of host.
    val registration = remember(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId,
        SyncState.hubHost, SyncState.hubPort) { ViewerRegistration() }
    LaunchedEffect(canSync, SyncState.sessionVersion, SyncState.role, SyncState.roomId, SyncState.hubHost, SyncState.hubPort) {
        if (!canSync || SyncState.role != "receiver") return@LaunchedEffect
        val hub = SyncState.hubClient()
        var lastAppliedRevision = -1L
        var lastAppliedFrameSeq = 0L
        var waitingCardKey: Pair<String, String>? = null
        var personalTheaterInitialized = false
        var appliedMode: ViewerDisplayMode? = null
        var holdUntil = 0L
        var lastScope = ""
        val alignment = AlignmentTracker()
        var legacySignature: WallSignature? = null
        var nextPoll = 0L
        val connectedAt = SystemClock.elapsedRealtime()

        while (isActive) {
            val remoteWin = withContext(Dispatchers.IO) { hub.fetchWindow() }
            if (remoteWin != null) {
                SyncState.remoteWindow = remoteWin
                if (!remoteWin.open) {
                    registration.reset()
                    alignment.update(0L, null, null)
                    SyncState.roomFrame = null
                    if (SyncState.viewerSharedVisible || remoteWin.revision != lastAppliedRevision) {
                        SyncState.viewerSharedVisible = false
                        SyncState.cloneLifecycle = CloneLifecycle.INACTIVE
                        SyncState.cloneTween = null
                        SyncState.cloneFrozen = false
                        NativeVideoSyncPlayer.pause()
                        lastAppliedRevision = remoteWin.revision
                        lastAppliedFrameSeq = 0L
                        SyncState.syncStatus = if (remoteWin.hostAlive) "放映端已结束放映" else "放映端已离线"
                        SyncState.showToast(SyncState.syncStatus)
                        Log.i(SYNC_TAG, "RX_WINDOW_CLOSED rev=${remoteWin.revision}")
                        if (SyncState.watchingKey != null) {
                            CinemaSession.finishWatching("放映已结束")
                            return@LaunchedEffect
                        }
                    }
                } else {
                    val now = SystemClock.elapsedRealtime()
                    if (!remoteWin.hasReferenceField && now >= nextPoll) {
                        legacySignature = withContext(Dispatchers.IO) { hub.fetchAnchor() }
                        nextPoll = now + 1500L
                    }
                    val reference = if (remoteWin.hasReferenceField) remoteWin.reference else legacySignature
                    val key = if (remoteWin.hasReferenceField) reference?.referenceId else remoteWin.mountedWallId
                    if (SyncState.manualReferenceId != key) {
                        SyncState.manualWallId = null
                        SyncState.manualReferenceId = null
                    }
                    val planes = planeMap.values.toList()
                    val eye = sampleHeadPose().first
                    val manual = if (reference != null) SyncState.detectedWalls.find { it.id == SyncState.manualWallId } else null
                    // Automatic placement comes from registering the two spatial meshes (5b). Tapping the same
                    // wall stays as the manual fallback; a matching wall shape alone no longer places anything.
                    val manualFrame = manual?.let { RoomFrameSolver.buildManualFrameFromWall(it, planes, eye) }
                    val candidate = manualFrame ?: if (SyncState.spatialDataGranted && !SyncState.viewerPersonalPinned &&
                        remoteWin.stagePose != null && remoteWin.scanRevision > 0L) registration.current(remoteWin.scanScope) else null
                    // Reset the wall debouncer too. It otherwise holds a stale transform for another 1.4 s.
                    val alignmentKey = when {
                        manualFrame != null -> key
                        candidate == null -> null
                        else -> "${ScanFrame.ID}/${remoteWin.scanScope}/${registration.generation}"
                    }
                    val frame = alignment.update(now, alignmentKey, candidate, manualFrame != null)
                    val previous = SyncState.roomFrame
                    SyncState.roomFrame = frame
                    if (frame != null && previous?.matchedPlaneId != frame.matchedPlaneId) {
                        Log.i(SYNC_TAG, "ROOM_FRAME_LOCKED role=receiver plane=${frame.matchedPlaneId} manual=${manualFrame != null}")
                    }
                    if (frame == null && previous != null) {
                        Log.i(SYNC_TAG, "ROOM_FRAME_LOST")
                        if (appliedMode == ViewerDisplayMode.ROOM_ALIGNED) {
                            // Confirming a correction may take several seconds on device. Keep playback at
                            // the last *local* pose during confirmation, never map through the old transform.
                            val sameShowing = lastScope.isNotEmpty() && remoteWin.scanScope.isNotEmpty() &&
                                lastScope.substringBefore('.') == remoteWin.scanScope.substringBefore('.')
                            val confirming = sameShowing && SyncState.spatialDataGranted &&
                                (registration.lock.needsConfirmation || lastScope != remoteWin.scanScope)
                            holdUntil = now + if (confirming) CONFIRMATION_HOLD_MS else 1500L
                        }
                    }
                    if (holdUntil != 0L && (remoteWin.scanScope.isEmpty() || !SyncState.spatialDataGranted ||
                            lastScope.substringBefore('.') != remoteWin.scanScope.substringBefore('.'))) holdUntil = 0L
                    lastScope = remoteWin.scanScope
                    // Hold the last local pose briefly, never reproject through a stale frame.
                    // Playback and window-close polling continue during a reference handoff.
                    val holding = frame == null && !SyncState.viewerPersonalPinned && now < holdUntil
                    val recovered = frame != null && holdUntil != 0L
                    if (!holding) holdUntil = 0L
                    val personalMode = SyncState.viewerPersonalPinned || (frame == null && !holding)
                    if (frame == null && !SyncState.viewerSharedVisible && !SyncState.viewerPersonalPinned &&
                        now - connectedAt < 4000L) {
                        delay(170L)
                        continue
                    }
                    val mode = if (personalMode) ViewerDisplayMode.PERSONAL_THEATER else ViewerDisplayMode.ROOM_ALIGNED
                    val modeChanged = mode != appliedMode
                    if (modeChanged) lastAppliedRevision = -1L
                    appliedMode = mode
                    val previousPose = SyncState.viewerSharedPoseWorld
                    val previousSize = SyncState.viewerSharedSize
                    val wasVisible = SyncState.viewerSharedVisible
                    SyncState.viewerDisplayMode = mode
                    SyncState.roomStatus = when {
                        frame == null && remoteWin.stagePose != null ->
                            "正在扫描房间以对齐" + SyncState.scanStatus.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        frame == null && reference != null -> "对方未提供房间扫描，可点墙手动对齐"
                        frame == null -> "对方未提供房间扫描，使用眼前巨幕"
                        manualFrame != null -> "已手动锁定客厅墙面"
                        else -> "空间已对齐"
                    }
                    if (!personalMode) personalTheaterInitialized = false

                    runCatching { CinemaDimLevel.valueOf(remoteWin.cinemaDimLevel) }.getOrNull()?.let { d ->
                        SyncState.cinemaDimLevel = d
                    }

                    if (!SyncState.viewerSharedVisible && SyncState.watchingKey != null) {
                        SyncState.issueCommand("minimize_hub")
                    }
                    val newSize = ScreenSizeMeters(remoteWin.widthMeters, remoteWin.heightMeters)
                    if (holding) {
                        SyncState.syncStatus = "正在重新对齐空间"
                    } else if (personalMode) {
                        // Graceful fallback: position a crisp synchronized cinema screen right in front of Viewer B!
                        if (!SyncState.viewerSharedVisible || !personalTheaterInitialized) {
                            val (headPos, headFwd) = sampleHeadPose()
                            SyncState.viewerSharedPoseWorld = WallSnapSolver.computePoseInFrontOfUser(
                                headPos, headFwd, distanceMeters = 1.78f, verticalOffset = 0.0f
                            )
                            val aspect = if (newSize.height > 1e-4f) newSize.width / newSize.height else 16f / 9f
                            SyncState.viewerSharedSize = ScreenSizeMeters(1.56f, 1.56f / aspect)
                            SyncState.viewerSharedVisible = true
                            personalTheaterInitialized = true
                            Log.i(SYNC_TAG, "VIEWER_PERSONAL_THEATER_READY pos=${SyncState.viewerSharedPoseWorld.position}")
                        }
                    } else if (frame != null) {
                        // A scan frame carries the screen in Host A's Stage frame; a wall frame in the wall's own.
                        val roomPose = if (frame.matchedPlaneId == ScanFrame.ID) remoteWin.stagePose ?: Pose3D(remoteWin.roomPos, remoteWin.roomQuat)
                        else Pose3D(remoteWin.roomPos, remoteWin.roomQuat)
                        val worldPoseB = RoomFrameSolver.toWorld(frame, roomPose)
                        val firstShow = !SyncState.viewerSharedVisible
                        if (firstShow) {
                            SyncState.viewerSharedPoseWorld = worldPoseB
                            SyncState.viewerSharedSize = newSize
                            SyncState.viewerSharedVisible = true
                        } else {
                            val posDiff = (worldPoseB.position - SyncState.viewerSharedPoseWorld.position).length()
                            val angleChanged = worldPoseB.rotation != SyncState.viewerSharedPoseWorld.rotation
                            if (posDiff > 0.001f || angleChanged || remoteWin.revision != lastAppliedRevision) {
                                SyncState.viewerSharedPoseWorld = if (posDiff < 0.8f && remoteWin.hostDragging) {
                                    Pose3D(
                                        lerpVec3(SyncState.viewerSharedPoseWorld.position, worldPoseB.position, 0.55f),
                                        slerpQuat(SyncState.viewerSharedPoseWorld.rotation, worldPoseB.rotation, 0.55f)
                                    )
                                } else worldPoseB
                                SyncState.viewerSharedSize = newSize
                            }
                        }
                    }

                    if ((modeChanged || recovered) && wasVisible) {
                        // Keep playback running while the screen glides between local and wall space.
                        viewerTransition = ScreenPoseTween(
                            previousPose, previousSize, SyncState.viewerSharedPoseWorld,
                            SyncState.viewerSharedSize, System.currentTimeMillis(), 450L
                        )
                    }
                    if (!holding && (remoteWin.revision != lastAppliedRevision || recovered)) {
                        lastAppliedRevision = remoteWin.revision
                        SyncState.syncStatus = if (personalMode) {
                            "随身巨幕同步放映中"
                        } else {
                            String.format("已同步客厅巨幕 · %.1fm", remoteWin.widthMeters)
                        }
                        Log.i(SYNC_TAG, "RX_WINDOW_APPLIED rev=${remoteWin.revision} mode=${if (personalMode) "PERSONAL" else remoteWin.placementMode} kind=${remoteWin.contentKind} pos=${SyncState.viewerSharedPoseWorld.position}")
                    }

                    if (remoteWin.contentKind == "NATIVE_VIDEO") {
                        val envelope = withContext(Dispatchers.IO) { hub.fetchMediaSync() }
                        if (envelope != null) {
                            NativeVideoSyncPlayer.applyRemoteSyncAsViewer(context, hub, envelope)
                            envelope.state?.let { ms ->
                                SyncState.lastFrameSeq = ms.syncSeq
                                SyncState.lastFrameSource = "NativeVideoSync"
                            }
                        }
                        val key = SyncState.nativeVideoTitle to SyncState.nativeVideoStatus
                        if (SyncState.nativeVideoPrepared) {
                            waitingCardKey = null
                        } else if (key != waitingCardKey) {
                            waitingCardKey = key
                            val cardBmp = withContext(Dispatchers.Default) { renderCleanWaitingCard(OpenSourceTab.HEADSET_APPS) }
                            try {
                                val tex = TextureResource.create(cardBmp)
                                sharedScreenMat?.setBaseColorTexture(tex)
                                if (!SyncState.cloneFrozen) cloneScreenMat?.setBaseColorTexture(tex)
                                liveTextureHolder[0]?.close()
                                liveTextureHolder[0] = tex
                            } finally {
                                cardBmp.recycle()
                            }
                        }
                    } else {
                        waitingCardKey = null
                        if (SyncState.nativeVideoPlaying) NativeVideoSyncPlayer.pause()
                        val remoteFrame = withContext(Dispatchers.IO) { hub.fetchFrame(lastAppliedFrameSeq) }
                        if (remoteFrame != null) {
                            lastLiveJpegHolder[0] = remoteFrame.jpegBytes
                            val bmp = withContext(Dispatchers.IO) {
                                BitmapFactory.decodeByteArray(remoteFrame.jpegBytes, 0, remoteFrame.jpegBytes.size)
                            }
                            if (bmp != null) {
                                try {
                                    val newTex = TextureResource.create(bmp)
                                    sharedScreenMat?.setBaseColorTexture(newTex)
                                    if (!SyncState.cloneFrozen) cloneScreenMat?.setBaseColorTexture(newTex)
                                    liveTextureHolder[0]?.close()
                                    liveTextureHolder[0] = newTex
                                    lastAppliedFrameSeq = remoteFrame.seq
                                    SyncState.lastFrameSeq = remoteFrame.seq
                                    SyncState.lastFrameSource = remoteFrame.source
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }
            delay(170)
        }
    }

    // 5b. Keep the mesh subscription through updates, including equal-size anchor moves.
    // A new revision must not tear down the sensor or cancel a long-running FFT every few seconds.
    // Start both sensors in parallel. Registration still requires a published cloud and its scope.
    val scanScope = SyncState.remoteWindow?.takeIf { it.open && it.stagePose != null }
        ?.scanScope.orEmpty()
    LaunchedEffect(registration, scanScope, SyncState.spatialDataGranted, SyncState.viewerPersonalPinned,
        SyncState.manualWallId) {
        if (!canSync || SyncState.role != "receiver" || !SyncState.spatialDataGranted ||
            scanScope.isEmpty() || SyncState.viewerPersonalPinned || SyncState.manualWallId != null) {
            registration.reset()
            return@LaunchedEffect
        }
        registration.reset(scanScope)
        val scanLock = registration.lock
        val hub = SyncState.hubClient()
        val source = MeshScanSource()
        var hostScan: RemoteScan? = null
        var lastMine: ScanCloud? = null
        var lastRevision = 0L
        var lastSnapshot = 0L
        var lastGeneration = -1L
        try {
            source.start(this@LaunchedEffect) { registration.reset(scanScope) }
            while (isActive && SyncState.manualWallId == null && !SyncState.viewerPersonalPinned) {
                delay(if (scanLock.frame != null && !scanLock.needsConfirmation) 2500L else 1200L)
                val window = SyncState.remoteWindow ?: break
                if (!window.open || window.scanScope != scanScope) break
                if (window.scanRevision <= 0L) continue
                val wanted = window.scanRevision
                val generation = registration.generation
                val snapshot = source.snapshotId
                if (snapshot == 0L) continue
                if (hostScan?.revision != wanted) hostScan = withContext(Dispatchers.IO) { hub.fetchScan(scanScope) }
                val scan = hostScan ?: continue
                if (scan.revision != wanted) continue
                val unchanged = generation == lastGeneration && wanted == lastRevision
                if (unchanged && lastSnapshot == snapshot) continue
                val mine = withContext(Dispatchers.Default) { source.cloud() }
                if (generation != registration.generation) continue
                lastSnapshot = snapshot
                // Disputes need confirmation on fresh SDK snapshots even after the mesh has settled.
                if (unchanged && !scanLock.needsConfirmation && lastMine?.points == mine.points) {
                    scanLock.settle()
                    continue
                }
                val count = mine.points.size
                SyncState.scanStatus = "已扫描 ${count} 点"
                if (count < MIN_VIEWER_SCAN_VOXELS) {
                    if (scanLock.frame != null) registration.reset(scanScope)
                    continue
                }
                val started = System.nanoTime()
                val result = withContext(Dispatchers.Default) { ScanRegistration.align(scan.cloud, mine) }
                val current = SyncState.remoteWindow
                if (generation != registration.generation || current?.scanScope != scanScope ||
                    current.scanRevision != wanted || !SyncState.spatialDataGranted || !SyncState.hostAlive) continue
                lastGeneration = generation
                lastRevision = wanted
                lastMine = mine
                val verdict = scanLock.offer(result)
                if (verdict == ScanLock.Verdict.NONE) scanLock.reset()
                if (result != null) {
                    SyncState.scanStatus = if (result.isTrusted) "重合 ${(result.overlap * 100).toInt()}%"
                        else "请看向周围的家具或门窗"
                }
                Log.i(SYNC_TAG, "SCAN_REGISTER verdict=$verdict mine=$count host=${scan.cloud.points.size} rev=$wanted " +
                    "overlap=${result?.overlap} margin=${result?.margin} rms=${result?.rms} " +
                    "ms=${(System.nanoTime() - started) / 1_000_000}")
                if (verdict != ScanLock.Verdict.NONE && verdict != ScanLock.Verdict.DISPUTED) {
                    Log.i(SYNC_TAG, "SCAN_$verdict rev=$wanted origin=${scanLock.frame?.origin} rot=${scanLock.frame?.rotation}")
                }
            }
        } finally {
            registration.reset()
            SyncState.scanStatus = ""
            withContext(NonCancellable) { source.stop() }
        }
    }
}

/**
 * Floating PICO OS 6 frosted-alabaster co-watching reaction pill displayed gently above the cinema screen.
 */
@Composable
private fun CinemaReactionFloatingPill() {
    val ev = SyncState.activeReaction ?: return
    val cs = PicoTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(SpatialUi.FloatingBarShellBg)
                .border(1.dp, SpatialUi.FloatingBarShellBorder, CircleShape)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).background(cs.passable, CircleShape))
            Text(
                text = "${ev.senderName} · ${ev.text}",
                color = cs.labelPrimary,
                fontSize = 16.sp
            )
        }
    }
}

/**
 * Persistent Spatial Dock Pill: ensures users can ALWAYS re-open the Cinema Hub when minimized,
 * and gives Viewer B a gentle gaze direction cue if the living-room screen is behind/beside them.
 */
@Composable
private fun PersistentSpatialDockPill() {
    val cs = PicoTheme.colorScheme
    val offscreen = SyncState.offscreenDirectionHint
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(SpatialUi.FloatingBarShellBg)
                .border(1.dp, SpatialUi.FloatingBarShellBorder, CircleShape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (offscreen.isNotBlank()) {
                Box(Modifier.size(8.dp).background(cs.passable, CircleShape))
                Text(text = offscreen, color = cs.labelPrimary, fontSize = 15.sp)
                PicoBarDivider()
                PicoBarPillButton(icon = PicoIcons.Outlined.Stack, label = "拉到眼前") {
                    SyncState.issueCommand("clone_create")
                }
            } else {
                Box(Modifier.size(8.dp).background(if (SyncState.roomFrame != null) cs.passable else cs.alert, CircleShape))
                Text(
                    text = if (SyncState.role == "sender") "客厅影院 · 自动同看" else if (SyncState.hostAlive) "客厅影院 · 等待放映" else SyncState.viewerStatus(),
                    color = cs.labelPrimary,
                    fontSize = 15.sp
                )
                PicoBarDivider()
                PicoBarPillButton(icon = PicoIcons.Outlined.Grid, label = "打开控制台", emphasized = true) {
                    SyncState.issueCommand("show_hub")
                }
            }
        }
    }
}

/**
 * Native PICO OS 6 frosted-alabaster floating pill bar beneath the Shared Cinema Master Screen.
 */
@Composable
private fun SharedScreenFloatingBar() {
    val cs = PicoTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(SpatialUi.FloatingBarShellBg)
                .border(1.dp, SpatialUi.FloatingBarShellBorder, CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (SyncState.role == "sender") {
                when (SyncState.openSourceTab) {
                    OpenSourceTab.DESKTOP_CAST -> {
                        val castLive = SyncState.desktopCastStatus.active
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                        ) {
                            Box(Modifier.size(7.dp).background(if (castLive) cs.passable else cs.alert, CircleShape))
                            Icon(PicoIcons.Outlined.Computer, contentDescription = null, tint = cs.labelPrimary, modifier = Modifier.size(16.dp))
                            Text(text = if (castLive) "电脑窗口" else "等待电脑", color = cs.labelPrimary, fontSize = 14.sp)
                        }
                    }
                    OpenSourceTab.HEADSET_APPS -> {
                        when (SyncState.headsetContentMode) {
                            HeadsetContentMode.WEB_APP -> {
                                PicoBarIconButton(icon = PicoIcons.Outlined.ArrowLeft) { SyncState.issueCommand("web_action", argStr = "back") }
                                PicoBarIconButton(icon = PicoIcons.Outlined.ArrowUp) { SyncState.issueCommand("web_scroll", argInt = -320) }
                                PicoBarIconButton(icon = PicoIcons.Outlined.ArrowDown) { SyncState.issueCommand("web_scroll", argInt = 320) }
                                PicoBarIconButton(icon = PicoIcons.Outlined.ArrowEllipse) { SyncState.issueCommand("web_action", argStr = "reload") }
                            }
                            HeadsetContentMode.LOCAL_VIDEO -> {
                                PicoBarIconButton(icon = PicoIcons.Outlined.PlayerPrevious) { SyncState.issueCommand("video_seek_by", argInt = -10_000) }
                                PicoBarPillButton(
                                    icon = if (SyncState.nativeVideoPlaying) PicoIcons.Outlined.PlayerPause else PicoIcons.Outlined.PlayerPlay,
                                    label = if (SyncState.nativeVideoPlaying) "暂停" else "播放",
                                    emphasized = true
                                ) { SyncState.issueCommand("video_toggle") }
                                PicoBarIconButton(icon = PicoIcons.Outlined.PlayerNext) { SyncState.issueCommand("video_seek_by", argInt = 10_000) }
                                Text(
                                    text = "${formatVideoClock(SyncState.nativeVideoPositionMs)}/${formatVideoClock(SyncState.nativeVideoDurationMs)}",
                                    color = cs.labelPrimary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(CircleShape)
                                        .background(cs.fillTertiary)
                                        .clickable { SyncState.issueCommand("video_rate_cycle") }
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = String.format("%.2gx", SyncState.nativeVideoRate), color = cs.labelPrimary, fontSize = 13.sp)
                                }
                                PicoBarPillButton(
                                    icon = if (SyncState.cinemaDimLevel == CinemaDimLevel.BRIGHT) PicoIcons.Outlined.Eye else PicoIcons.Outlined.EyeSlash,
                                    label = SyncState.cinemaDimLevel.shortLabel,
                                    active = SyncState.cinemaDimLevel != CinemaDimLevel.BRIGHT
                                ) { SyncState.issueCommand("cycle_dim") }
                                PicoBarIconButton(
                                    icon = PicoIcons.Outlined.Headphone,
                                    active = SyncState.cinemaAudioMode != CinemaAudioMode.BOTH_HEADPHONES
                                ) { SyncState.issueCommand("toggle_audio_anti_echo") }
                            }
                            HeadsetContentMode.LOCAL_DOCUMENT -> {
                                PicoBarIconButton(icon = PicoIcons.Outlined.PlayerPrevious) { SyncState.issueCommand("doc_page", argInt = -1) }
                                Text(
                                    text = "${SyncState.localDocPageIndex + 1}/${SyncState.localDocPageCount.coerceAtLeast(1)}",
                                    color = cs.labelPrimary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                PicoBarIconButton(icon = PicoIcons.Outlined.PlayerNext) { SyncState.issueCommand("doc_page", argInt = 1) }
                            }
                        }
                    }
                    OpenSourceTab.ENTERPRISE_VD -> {
                        PicoBarPillButton(icon = PicoIcons.Outlined.ArrowLeft, label = "返回", emphasized = true) {
                            SyncState.issueCommand("enterprise_back")
                        }
                    }
                }

                PicoBarDivider()

                PicoBarPillButton(
                    icon = if (SyncState.hostPlacementMode == PlacementMode.WALL) PicoIcons.Outlined.Cube else PicoIcons.Outlined.Tv,
                    label = if (SyncState.hostPlacementMode == PlacementMode.WALL) "脱离" else "贴墙"
                ) {
                    if (SyncState.hostPlacementMode == PlacementMode.WALL) SyncState.issueCommand("detach_wall")
                    else SyncState.issueCommand("cast_wall", argInt = -1)
                }

                PicoBarPillButton(
                    icon = PicoIcons.Outlined.ShareScreen,
                    label = "选墙",
                    active = SyncState.wallPickerActive
                ) {
                    SyncState.issueCommand("wall_picker", argInt = if (SyncState.wallPickerActive) 0 else 1)
                }

                PicoBarIconButton(icon = PicoIcons.Outlined.Minus) { SyncState.issueCommand("scale_host", scale = 0.88f) }
                PicoBarIconButton(icon = PicoIcons.Outlined.Plus) { SyncState.issueCommand("scale_host", scale = 1.14f) }

                PicoBarDivider()

                PicoBarPillButton(icon = PicoIcons.Outlined.Grid, label = "选片") {
                    SyncState.issueCommand("show_hub")
                }

                PicoBarIconButton(icon = PicoIcons.Outlined.ShareStop, destructive = true) {
                    SyncState.issueCommand("stop_share")
                }
            } else {
                // Viewer B Cinema Bar: Sync status + Partner Co-Control + Anti-Echo + Quick Reaction + Personal 3D Clone!
                val isCloned = SyncState.cloneLifecycle == CloneLifecycle.ACTIVE || SyncState.cloneLifecycle == CloneLifecycle.ANIMATING_IN
                val isNativeVid = SyncState.remoteWindow?.contentKind == "NATIVE_VIDEO"
                val statusText = when {
                    isNativeVid && SyncState.nativeVideoPrepared && SyncState.nativeVideoPllLocked -> "已精准同步"
                    isNativeVid && SyncState.nativeVideoPrepared -> String.format("同步 %+dms", SyncState.nativeVideoDriftMs)
                    isNativeVid -> "影片缓冲中"
                    SyncState.viewerDisplayMode == ViewerDisplayMode.PERSONAL_THEATER -> "随身巨幕"
                    else -> "客厅巨幕"
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                ) {
                    Box(Modifier.size(7.dp).background(cs.passable, CircleShape))
                    Text(statusText, color = cs.labelPrimary, fontSize = 14.sp)
                }

                if (isNativeVid && SyncState.remoteAllowCoControl) {
                    PicoBarDivider()
                    PicoBarIconButton(icon = PicoIcons.Outlined.PlayerPrevious) {
                        SyncState.issueCommand("partner_co_control", argStr = "seek_by", argInt = -10_000)
                    }
                    PicoBarIconButton(
                        icon = if (SyncState.nativeVideoPlaying) PicoIcons.Outlined.PlayerPause else PicoIcons.Outlined.PlayerPlay
                    ) {
                        SyncState.issueCommand("partner_co_control", argStr = "toggle")
                    }
                    PicoBarIconButton(icon = PicoIcons.Outlined.PlayerNext) {
                        SyncState.issueCommand("partner_co_control", argStr = "seek_by", argInt = 10_000)
                    }
                }

                PicoBarDivider()

                PicoBarPillButton(icon = PicoIcons.Outlined.ThumbUp, label = "好看") {
                    SyncState.issueCommand("send_reaction", argStr = CinemaReactionKind.LOVE.name)
                }

                PicoBarIconButton(
                    icon = PicoIcons.Outlined.Headphone,
                    active = NativeVideoSyncPlayer.effectiveShouldMute()
                ) {
                    SyncState.issueCommand("toggle_audio_anti_echo")
                }

                if (!isCloned) {
                    PicoBarPillButton(icon = PicoIcons.Outlined.Stack, label = "克隆到眼前", emphasized = true) {
                        SyncState.issueCommand("clone_create")
                    }
                } else {
                    PicoBarPillButton(icon = PicoIcons.Outlined.Undo, label = "还原巨幕", emphasized = true) {
                        SyncState.issueCommand("clone_restore")
                    }
                }

                PicoBarIconButton(icon = PicoIcons.Outlined.Grid) { SyncState.issueCommand("show_hub") }
                PicoBarPillButton(icon = PicoIcons.Outlined.ShareStop, label = "退出") { CinemaSession.leave() }
            }
        }
    }
}

/**
 * Native PICO OS 6 frosted floating pill bar beneath Viewer B's Personal Cloned Screen.
 */
@Composable
private fun CloneScreenFloatingBar() {
    val cs = PicoTheme.colorScheme
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(SpatialUi.FloatingBarShellBg)
                .border(1.dp, SpatialUi.FloatingBarShellBorder, CircleShape)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 6.dp, end = 2.dp)
            ) {
                Box(Modifier.size(7.dp).background(if (SyncState.cloneFrozen) cs.alert else cs.passable, CircleShape))
                Text(if (SyncState.cloneFrozen) "已定格画面" else "个人克隆屏", color = cs.labelPrimary, fontSize = 14.sp)
            }

            PicoBarDivider()

            PicoBarPillButton(
                icon = PicoIcons.Outlined.Lock,
                label = if (SyncState.cloneFrozen) "恢复放映" else "冻结画面",
                active = SyncState.cloneFrozen
            ) { SyncState.issueCommand("clone_freeze") }

            PicoBarIconButton(icon = PicoIcons.Outlined.Minus) { SyncState.issueCommand("clone_scale", scale = 0.85f) }
            PicoBarIconButton(icon = PicoIcons.Outlined.Plus) { SyncState.issueCommand("clone_scale", scale = 1.18f) }

            PicoBarPillButton(icon = PicoIcons.Outlined.Hmd, label = "居中") { SyncState.issueCommand("clone_recenter") }

            PicoBarIconButton(
                icon = PicoIcons.Outlined.Headphone,
                active = NativeVideoSyncPlayer.effectiveShouldMute()
            ) { SyncState.issueCommand("toggle_audio_anti_echo") }

            PicoBarDivider()

            PicoBarPillButton(icon = PicoIcons.Outlined.Undo, label = "还原巨幕", emphasized = true) {
                SyncState.issueCommand("clone_restore")
            }
        }
    }
}

@Composable
private fun PicoBarDivider() {
    Box(modifier = Modifier.width(1.dp).height(22.dp).background(PicoTheme.colorScheme.dividerLine))
}

@Composable
private fun PicoBarPillButton(
    icon: ImageVector,
    label: String,
    emphasized: Boolean = false,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val cs = PicoTheme.colorScheme
    val isPrimary = emphasized || active
    val bg = if (isPrimary) cs.fillPrimary else cs.fillTertiary
    val fg = if (isPrimary) cs.labelPrimaryLight else cs.labelPrimary
    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Text(text = label, color = fg, fontSize = 14.sp)
    }
}

@Composable
private fun PicoBarIconButton(
    icon: ImageVector,
    active: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val cs = PicoTheme.colorScheme
    val bg = when {
        destructive -> cs.error.copy(alpha = 0.14f)
        active -> cs.fillPrimary
        else -> cs.fillTertiary
    }
    val fg = when {
        destructive -> cs.error
        active -> cs.labelPrimaryLight
        else -> cs.labelPrimary
    }
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
    }
}

private fun extractPlaneObservation(anchor: PlaneAnchor, logDetail: Boolean): PlaneObservation {
    val pos = anchor.transform.position.toVec3()
    val quat = anchor.transform.quaternion.toQuat4()
    val size = anchor.boundingBoxSize
    val rotY = quat.rotate(Vec3(0f, 1f, 0f)).normalized()
    val rotZ = quat.rotate(Vec3(0f, 0f, 1f)).normalized()

    var meshNormal: Vec3? = null
    val verts = anchor.vertices
    val idx = anchor.indices
    if (verts.size >= 3 && idx.size >= 3) {
        var acc = Vec3(0f, 0f, 0f)
        var i = 0
        while (i + 2 < idx.size) {
            val a = verts.getOrNull(idx[i])
            val b = verts.getOrNull(idx[i + 1])
            val c = verts.getOrNull(idx[i + 2])
            if (a != null && b != null && c != null) {
                val e1 = Vec3(b.x - a.x, b.y - a.y, b.z - a.z)
                val e2 = Vec3(c.x - a.x, c.y - a.y, c.z - a.z)
                acc += e1.cross(e2)
            }
            i += 3
        }
        if (acc.length() > 1e-5f) meshNormal = quat.rotate(acc.normalized()).normalized()
    }

    val normal = when {
        meshNormal != null -> meshNormal
        anchor.planeOrientation == PlaneOrientation.VERTICAL ->
            if (abs(rotZ.y) <= abs(rotY.y)) rotZ else rotY
        else ->
            if (abs(rotY.y) >= abs(rotZ.y)) rotY else rotZ
    }

    if (logDetail) {
        Log.i(SYNC_TAG, "PLANE_SAMPLE sem=${anchor.semantics} orient=${anchor.planeOrientation} size=${size.x}x${size.y}")
    }

    return PlaneObservation(
        id = anchor.anchorUUID.toString(),
        semantic = anchor.semantics.name,
        center = pos,
        normal = normal,
        width = size.x,
        height = size.y
    )
}

/**
 * Clean native PICO frosted-glass waiting card (strictly neutral alabaster palette, zero dev jargon).
 */
private fun renderCleanWaitingCard(tab: OpenSourceTab, width: Int = 960, height: Int = 540): Bitmap {
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
    fun drawLine(text: String, inset: Float, baseline: Float) {
        val line = TextUtils.ellipsize(text, p, width - 2f * inset, TextUtils.TruncateAt.END)
        canvas.drawText(line.toString(), inset, baseline, p)
    }

    p.shader = LinearGradient(
        0f, 0f, width.toFloat(), height.toFloat(),
        intArrayOf(AndroidColor.rgb(242, 245, 249), AndroidColor.rgb(232, 236, 243)),
        null,
        Shader.TileMode.CLAMP
    )
    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
    p.shader = null

    val card = RectF(56f, 64f, width - 56f, height - 64f)
    p.color = AndroidColor.argb(238, 248, 250, 252)
    canvas.drawRoundRect(card, 32f, 32f, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 2f
    p.color = AndroidColor.argb(28, 27, 31, 40)
    canvas.drawRoundRect(card, 32f, 32f, p)
    p.style = Paint.Style.FILL

    val (badge, title, subtitle, detail) = when (tab) {
        OpenSourceTab.DESKTOP_CAST -> arrayOf(
            "客厅影院 · 电脑窗口投屏",
            "等待电脑浏览器连接",
            "在同 Wi-Fi 电脑浏览器打开下方地址，选择单个应用窗口即可直投巨幕",
            SyncState.desktopCastStatus.castUrls.firstOrNull() ?: SyncState.companionPushUrl()
        )
        OpenSourceTab.HEADSET_APPS -> if (SyncState.headsetContentMode == HeadsetContentMode.LOCAL_VIDEO || SyncState.isViewerNativeVideoMode()) {
            val viewer = SyncState.role == "receiver"
            arrayOf(
                "客厅影院 · 自动同看",
                SyncState.nativeVideoTitle.ifBlank { if (viewer) "正在连接放映端的影片" else "正在准备放映" },
                if (viewer && SyncState.nativeVideoTitle.isBlank()) "正在获取影片和播放进度" else SyncState.nativeVideoStatus,
                if (viewer) "无需再次选片。若长时间未播放，请确认放映端仍在放映。"
                else "在控制台选择样片或本机电影，也可以打开「手机推片」。"
            )
        } else {
            arrayOf(
                "客厅影院 · 网页与文档",
                "正在准备投屏内容",
                "请在控制台选择网页或本地 PDF / 图片文件",
                SyncState.webCurrentUrl
            )
        }
        OpenSourceTab.ENTERPRISE_VD -> arrayOf(
            "企业虚拟屏",
            SyncState.enterpriseVdState.label,
            SyncState.enterpriseVdDetail,
            "请在控制台选择本机 2D 应用"
        )
    }

    p.color = AndroidColor.rgb(86, 92, 102)
    p.textSize = 22f
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    drawLine(badge, 98f, 134f)

    p.color = AndroidColor.rgb(24, 28, 36)
    p.textSize = 40f
    drawLine(title, 98f, 214f)

    p.color = AndroidColor.rgb(96, 104, 118)
    p.textSize = 22f
    p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
    drawLine(subtitle, 98f, 274f)

    val urlRect = RectF(98f, 326f, width - 98f, 396f)
    p.color = AndroidColor.rgb(233, 236, 242)
    canvas.drawRoundRect(urlRect, 18f, 18f, p)
    p.color = AndroidColor.rgb(44, 48, 56)
    p.textSize = 19f
    p.typeface = Typeface.MONOSPACE
    drawLine(detail, 120f, 369f)

    return bmp
}

private fun formatVideoClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format("%02d:%02d", min, sec)
}

/**
 * Generates a soft feathered dark architectural shadow texture that fades cleanly to 0 alpha at
 * all four edges — giving the wall-mounted cinema screen rich contrast without a hard box edge!
 */
private fun createCinemaShadowBackdropBitmap(w: Int = 512, h: Int = 288): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(w * h)
    val cx = w * 0.5f
    val cy = h * 0.5f
    for (y in 0 until h) {
        val ny = abs((y + 0.5f) - cy) / cy // 0 at center, 1 at edge
        val vy = ((1f - ((ny - 0.52f) / 0.48f).coerceIn(0f, 1f))).let { it * it * (3f - 2f * it) }
        val rowOff = y * w
        for (x in 0 until w) {
            val nx = abs((x + 0.5f) - cx) / cx
            val vx = ((1f - ((nx - 0.56f) / 0.44f).coerceIn(0f, 1f))).let { it * it * (3f - 2f * it) }
            val alpha = (vx * vy * 228f).toInt().coerceIn(0, 228)
            pixels[rowOff + x] = (alpha shl 24) or (14 shl 16) or (16 shl 8) or 20
        }
    }
    bmp.setPixels(pixels, 0, w, 0, 0, w, h)
    return bmp
}
