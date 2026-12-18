package com.picosharedscreen.spatialsync.sync

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class PlacementMode {
    WALL,
    FLOATING
}

enum class ContentKind(
    val title: String,
    val subtitle: String,
    val badge: String,
    val defaultWidthMeters: Float,
    val aspectRatio: Float = 16f / 9f
) {
    SLIDES(
        title = "产品发布 Keynote",
        subtitle = "5 页交互式演示文稿 · 支持翻页遥控",
        badge = "演示文稿",
        defaultWidthMeters = 1.18f
    ),
    VIDEO(
        title = "空间影院 · 动态视频",
        subtitle = "实时 16:9 影院画面 · 播放 / 暂停 / 进度",
        badge = "动态视频",
        defaultWidthMeters = 1.24f
    ),
    WHITEBOARD(
        title = "空间协作白板",
        subtitle = "自由手绘批注与便签 · 笔迹实时同步上墙",
        badge = "互动白板",
        defaultWidthMeters = 1.12f
    ),
    DASHBOARD(
        title = "空间设计评审看板",
        subtitle = "多标签文档 / 指标 / 色板 · 实时时钟",
        badge = "评审看板",
        defaultWidthMeters = 1.06f
    )
}

enum class CloneLifecycle {
    INACTIVE,
    ANIMATING_IN,
    ACTIVE,
    ANIMATING_RESTORE
}

data class ScreenSizeMeters(val width: Float, val height: Float) {
    fun clamped(minWidth: Float = 0.45f, maxWidth: Float = 2.45f): ScreenSizeMeters {
        val aspect = if (height > 1e-4f) width / height else 16f / 9f
        val w = width.coerceIn(minWidth, maxWidth)
        return ScreenSizeMeters(w, w / aspect)
    }
}

data class WallBasis(
    val wall: PlaneObservation,
    val origin: Vec3,
    val xAxis: Vec3,
    val yAxis: Vec3,
    val zAxisInward: Vec3,
    val rotation: Quat4
)

data class WallSnapResult(
    val wall: PlaneObservation,
    val pose: Pose3D,
    val size: ScreenSizeMeters,
    val signedDistanceToWall: Float
)

data class ScreenPoseTween(
    val fromPose: Pose3D,
    val fromSize: ScreenSizeMeters,
    val toPose: Pose3D,
    val toSize: ScreenSizeMeters,
    val startMs: Long,
    val durationMs: Long = 420L
) {
    fun sample(nowMs: Long, dynamicToPose: Pose3D? = null, dynamicToSize: ScreenSizeMeters? = null): Pair<Pose3D, ScreenSizeMeters> {
        val rawT = if (durationMs <= 0L) 1f else ((nowMs - startMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val eased = easeInOutCubic(rawT)
        val endPose = dynamicToPose ?: toPose
        val endSize = dynamicToSize ?: toSize
        val pos = lerpVec3(fromPose.position, endPose.position, eased)
        val rot = slerpQuat(fromPose.rotation, endPose.rotation, eased)
        val w = fromSize.width + (endSize.width - fromSize.width) * eased
        val h = fromSize.height + (endSize.height - fromSize.height) * eased
        return Pose3D(pos, rot) to ScreenSizeMeters(w, h)
    }

    fun isFinished(nowMs: Long): Boolean = (nowMs - startMs) >= durationMs
}

fun easeInOutCubic(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
}

fun lerpVec3(a: Vec3, b: Vec3, t: Float): Vec3 =
    Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)

fun slerpQuat(aRaw: Quat4, bRaw: Quat4, t: Float): Quat4 {
    val a = aRaw.normalized()
    var b = bRaw.normalized()
    var dot = a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w
    if (dot < 0f) {
        dot = -dot
        b = Quat4(-b.x, -b.y, -b.z, -b.w)
    }
    if (dot > 0.9995f) {
        return Quat4(
            a.x + (b.x - a.x) * t,
            a.y + (b.y - a.y) * t,
            a.z + (b.z - a.z) * t,
            a.w + (b.w - a.w) * t
        ).normalized()
    }
    val theta0 = acos(dot.coerceIn(-1f, 1f))
    val sinTheta0 = sin(theta0)
    val theta = theta0 * t
    val s0 = sin(theta0 - theta) / sinTheta0
    val s1 = sin(theta) / sinTheta0
    return Quat4(
        a.x * s0 + b.x * s1,
        a.y * s0 + b.y * s1,
        a.z * s0 + b.z * s1,
        a.w * s0 + b.w * s1
    ).normalized()
}

fun quatFromYawRadians(yawRad: Float): Quat4 {
    val half = yawRad * 0.5f
    return Quat4(0f, sin(half), 0f, cos(half)).normalized()
}

fun extractYawRadians(q: Quat4): Float {
    val fwd = q.rotate(Vec3(0f, 0f, 1f))
    return atan2(fwd.x, fwd.z)
}

/**
 * Pure-Kotlin spatial placement, living-room wall ranking (with window/door obstacle avoidance),
 * magnetic snapping, drag/slide, ambient cinema backdrop, reaction pill, and offscreen gaze solver.
 */
object WallSnapSolver {
    const val WALL_STANDOFF_METERS = 0.032f
    const val WALL_MARGIN_METERS = 0.07f
    const val MAGNETIC_ENTER_DISTANCE = 0.36f
    const val MAGNETIC_EXIT_DISTANCE = 0.50f
    const val MIN_SCREEN_WIDTH = 0.45f
    const val MAX_SCREEN_WIDTH = 2.45f

    fun buildWallBasis(wall: PlaneObservation, observerPos: Vec3): WallBasis {
        var horizNormal = Vec3(wall.normal.x, 0f, wall.normal.z).normalized()
        val toObserver = Vec3(observerPos.x - wall.center.x, 0f, observerPos.z - wall.center.z)
        if (toObserver.length() > 0.05f && horizNormal.dot(toObserver) < 0f) {
            horizNormal = Vec3(-horizNormal.x, 0f, -horizNormal.z)
        }
        val yAxis = Vec3(0f, 1f, 0f)
        val zAxis = horizNormal
        val xAxis = yAxis.cross(zAxis).normalized()
        val rot = Quat4.fromBasis(xAxis, yAxis, zAxis)
        return WallBasis(
            wall = wall,
            origin = wall.center,
            xAxis = xAxis,
            yAxis = yAxis,
            zAxisInward = zAxis,
            rotation = rot
        )
    }

    /**
     * Rank detected room walls for living-room cinema casting:
     * prefers large, solid walls the user is looking toward, while penalizing walls heavily
     * obstructed by WINDOW or DOOR planes!
     */
    fun rankWallsForCasting(
        walls: List<PlaneObservation>,
        headPos: Vec3,
        headForward: Vec3,
        obstacles: List<PlaneObservation> = emptyList()
    ): List<PlaneObservation> {
        val fwd = Vec3(headForward.x, 0f, headForward.z).let {
            if (it.length() > 1e-4f) it.normalized() else Vec3(0f, 0f, -1f)
        }
        return walls.sortedByDescending { wall ->
            val basis = buildWallBasis(wall, headPos)
            val toWall = Vec3(wall.center.x - headPos.x, 0f, wall.center.z - headPos.z)
            val dist = max(0.3f, toWall.length())
            val dirToWall = if (toWall.length() > 1e-4f) toWall.normalized() else fwd
            val gazeAlign = fwd.dot(dirToWall)
            val facingScore = basis.zAxisInward.dot(Vec3(-dirToWall.x, 0f, -dirToWall.z))
            val area = min(7.0f, wall.width * wall.height)
            val distScore = (1f / (1f + abs(dist - 2.4f) * 0.40f))

            // Penalize walls co-planar with windows or doors so we avoid projecting across glass/doorways
            var obstaclePenalty = 0f
            for (obs in obstacles) {
                val obsNormal = Vec3(obs.normal.x, 0f, obs.normal.z).normalized()
                if (abs(obsNormal.dot(basis.zAxisInward)) < 0.72f) continue
                val rel = obs.center - basis.origin
                val planeDist = abs(rel.dot(basis.zAxisInward))
                val latX = abs(rel.dot(basis.xAxis))
                if (planeDist < 0.18f && latX <= wall.width * 0.52f) {
                    val obsRatio = ((obs.width * obs.height) / max(0.5f, wall.width * wall.height)).coerceIn(0f, 1f)
                    obstaclePenalty += 1.8f + obsRatio * 2.5f
                }
            }
            gazeAlign * 3.0f + facingScore * 1.2f + area * 0.38f + distScore - obstaclePenalty
        }
    }

    /**
     * Computes a gentle spatial directional guidance hint when Viewer B is looking away from the
     * living-room wall screen (beyond +/-52 degrees horizontally). Returns empty string when in view.
     */
    fun computeOffscreenDirectionHint(headPos: Vec3, headForward: Vec3, screenPos: Vec3): String {
        val fwd = Vec3(headForward.x, 0f, headForward.z).let {
            if (it.length() > 1e-4f) it.normalized() else return ""
        }
        val toScreen = Vec3(screenPos.x - headPos.x, 0f, screenPos.z - headPos.z).let {
            if (it.length() > 0.25f) it.normalized() else return ""
        }
        val dot = fwd.dot(toScreen).coerceIn(-1f, 1f)
        val angleDeg = Math.toDegrees(acos(dot.toDouble()))
        if (angleDeg < 52.0) return ""
        if (angleDeg > 138.0) return "↻ 客厅巨幕在您身后，请转身观看"
        // In right-handed Y-up space, fwd x toScreen has +Y when target is to the LEFT of forward
        val crossY = fwd.cross(toScreen).y
        return if (crossY > 0f) "← 客厅巨幕在您左侧" else "客厅巨幕在您右侧 →"
    }

    /**
     * Project & clamp a screen cleanly flush onto a physical wall plane.
     */
    fun snapToWall(
        wall: PlaneObservation,
        observerPos: Vec3,
        desiredWorldPos: Vec3? = null,
        desiredSize: ScreenSizeMeters
    ): WallSnapResult {
        val basis = buildWallBasis(wall, observerPos)
        val aspect = if (desiredSize.height > 1e-4f) desiredSize.width / desiredSize.height else 16f / 9f

        val maxAvailW = max(MIN_SCREEN_WIDTH, wall.width - WALL_MARGIN_METERS * 2f)
        val maxAvailH = max(MIN_SCREEN_WIDTH / aspect, wall.height - WALL_MARGIN_METERS * 2f)
        var fittedW = desiredSize.width.coerceIn(MIN_SCREEN_WIDTH, min(MAX_SCREEN_WIDTH, maxAvailW))
        var fittedH = fittedW / aspect
        if (fittedH > maxAvailH) {
            fittedH = maxAvailH
            fittedW = (fittedH * aspect).coerceIn(MIN_SCREEN_WIDTH, maxAvailW)
            fittedH = fittedW / aspect
        }

        val target = desiredWorldPos ?: Vec3(
            wall.center.x,
            (observerPos.y - 0.04f).coerceIn(
                wall.center.y - wall.height * 0.5f + fittedH * 0.5f + WALL_MARGIN_METERS,
                wall.center.y + wall.height * 0.5f - fittedH * 0.5f - WALL_MARGIN_METERS
            ),
            wall.center.z
        )

        val rel = target - basis.origin
        val localX = rel.dot(basis.xAxis)
        val localY = rel.dot(basis.yAxis)
        val signedDist = rel.dot(basis.zAxisInward)

        val maxX = max(0f, wall.width * 0.5f - fittedW * 0.5f - WALL_MARGIN_METERS)
        val maxY = max(0f, wall.height * 0.5f - fittedH * 0.5f - WALL_MARGIN_METERS)
        val clampedX = localX.coerceIn(-maxX, maxX)
        val clampedY = localY.coerceIn(-maxY, maxY)

        val snappedPos = basis.origin +
            basis.xAxis * clampedX +
            basis.yAxis * clampedY +
            basis.zAxisInward * WALL_STANDOFF_METERS

        return WallSnapResult(
            wall = wall,
            pose = Pose3D(snappedPos, basis.rotation),
            size = ScreenSizeMeters(fittedW, fittedH),
            signedDistanceToWall = signedDist
        )
    }

    fun findMagneticSnapCandidate(
        worldPos: Vec3,
        size: ScreenSizeMeters,
        walls: List<PlaneObservation>,
        observerPos: Vec3,
        currentlyMountedWallId: String? = null
    ): WallSnapResult? {
        var best: Pair<WallSnapResult, Float>? = null
        for (wall in walls) {
            val basis = buildWallBasis(wall, observerPos)
            val rel = worldPos - basis.origin
            val localX = rel.dot(basis.xAxis)
            val localY = rel.dot(basis.yAxis)
            val signedDist = rel.dot(basis.zAxisInward)
            val threshold = if (wall.id == currentlyMountedWallId) MAGNETIC_EXIT_DISTANCE else MAGNETIC_ENTER_DISTANCE

            val withinPlaneDist = signedDist in -0.25f..threshold
            val withinLateral = abs(localX) <= wall.width * 0.5f + 0.25f &&
                abs(localY) <= wall.height * 0.5f + 0.25f
            if (withinPlaneDist && withinLateral) {
                val distMetric = abs(signedDist - WALL_STANDOFF_METERS)
                val snapped = snapToWall(wall, observerPos, worldPos, size)
                if (best == null || distMetric < best.second) {
                    best = snapped to distMetric
                }
            }
        }
        return best?.first
    }

    fun computePoseInFrontOfUser(
        headPos: Vec3,
        headForward: Vec3,
        distanceMeters: Float = 1.25f,
        verticalOffset: Float = -0.06f
    ): Pose3D {
        val flatForward = Vec3(headForward.x, 0f, headForward.z).let {
            if (it.length() > 1e-4f) it.normalized() else Vec3(0f, 0f, -1f)
        }
        val pos = Vec3(
            headPos.x + flatForward.x * distanceMeters,
            (headPos.y + verticalOffset).coerceIn(0.65f, 2.35f),
            headPos.z + flatForward.z * distanceMeters
        )
        val zAxis = Vec3(-flatForward.x, 0f, -flatForward.z).normalized()
        val yAxis = Vec3(0f, 1f, 0f)
        val xAxis = yAxis.cross(zAxis).normalized()
        val rot = Quat4.fromBasis(xAxis, yAxis, zAxis)
        return Pose3D(pos, rot)
    }

    fun applyDragDelta(
        currentPose: Pose3D,
        currentSize: ScreenSizeMeters,
        currentMode: PlacementMode,
        currentWallId: String?,
        worldDelta: Vec3,
        walls: List<PlaneObservation>,
        observerPos: Vec3
    ): DragUpdateResult {
        val rawNewPos = currentPose.position + worldDelta
        if (currentMode == PlacementMode.WALL && currentWallId != null) {
            val mountedWall = walls.firstOrNull { it.id == currentWallId }
            if (mountedWall != null) {
                val basis = buildWallBasis(mountedWall, observerPos)
                val signedDist = (rawNewPos - basis.origin).dot(basis.zAxisInward)
                if (signedDist <= MAGNETIC_EXIT_DISTANCE) {
                    val slid = snapToWall(mountedWall, observerPos, rawNewPos, currentSize)
                    return DragUpdateResult(
                        pose = slid.pose,
                        size = slid.size,
                        mode = PlacementMode.WALL,
                        mountedWallId = mountedWall.id,
                        magneticPreview = slid
                    )
                }
                val toEye = Vec3(observerPos.x - rawNewPos.x, 0f, observerPos.z - rawNewPos.z)
                val faceZ = if (toEye.length() > 0.1f) toEye.normalized() else basis.zAxisInward
                val yAxis = Vec3(0f, 1f, 0f)
                val xAxis = yAxis.cross(faceZ).normalized()
                return DragUpdateResult(
                    pose = Pose3D(rawNewPos, Quat4.fromBasis(xAxis, yAxis, faceZ)),
                    size = currentSize,
                    mode = PlacementMode.FLOATING,
                    mountedWallId = null,
                    magneticPreview = null
                )
            }
        }
        val candidate = findMagneticSnapCandidate(rawNewPos, currentSize, walls, observerPos, null)
        return DragUpdateResult(
            pose = Pose3D(rawNewPos, currentPose.rotation),
            size = currentSize,
            mode = PlacementMode.FLOATING,
            mountedWallId = null,
            magneticPreview = candidate
        )
    }

    fun bezelPoseAndScale(panelPose: Pose3D, panelSize: ScreenSizeMeters, borderMeters: Float = 0.020f): Pair<Pose3D, Vec3> {
        val normal = panelPose.rotation.rotate(Vec3(0f, 0f, 1f)).normalized()
        val backPos = panelPose.position - normal * 0.008f
        val scale = Vec3(panelSize.width + borderMeters * 2f, panelSize.height + borderMeters * 2f, 1f)
        return Pose3D(backPos, panelPose.rotation) to scale
    }

    /**
     * Refined theater ambient dimming feathered shadow plane recessed behind the cinema bezel to heighten
     * visual contrast during evening/dark-theater watching while keeping Mixed passthrough open!
     */
    fun cinemaBackdropPoseAndScale(panelPose: Pose3D, panelSize: ScreenSizeMeters, darkTheater: Boolean): Pair<Pose3D, Vec3> {
        val normal = panelPose.rotation.rotate(Vec3(0f, 0f, 1f)).normalized()
        val backPos = panelPose.position - normal * 0.018f
        val padW = if (darkTheater) 0.34f else 0.20f
        val padH = if (darkTheater) 0.26f else 0.15f
        val scale = Vec3(panelSize.width + padW * 2f, panelSize.height + padH * 2f, 1f)
        return Pose3D(backPos, panelPose.rotation) to scale
    }

    fun toolbarPoseBelow(panelPose: Pose3D, panelSize: ScreenSizeMeters, gapMeters: Float = 0.105f): Pose3D {
        val up = panelPose.rotation.rotate(Vec3(0f, 1f, 0f)).normalized()
        val normal = panelPose.rotation.rotate(Vec3(0f, 0f, 1f)).normalized()
        val pos = panelPose.position - up * (panelSize.height * 0.5f + gapMeters) + normal * 0.015f
        return Pose3D(pos, panelPose.rotation)
    }

    /**
     * Floating reaction banner position riding gracefully centered just above the top edge of the cinema screen.
     */
    fun reactionBannerPoseAbove(panelPose: Pose3D, panelSize: ScreenSizeMeters, gapMeters: Float = 0.095f): Pose3D {
        val up = panelPose.rotation.rotate(Vec3(0f, 1f, 0f)).normalized()
        val normal = panelPose.rotation.rotate(Vec3(0f, 0f, 1f)).normalized()
        val pos = panelPose.position + up * (panelSize.height * 0.5f + gapMeters) + normal * 0.015f
        return Pose3D(pos, panelPose.rotation)
    }
}

data class DragUpdateResult(
    val pose: Pose3D,
    val size: ScreenSizeMeters,
    val mode: PlacementMode,
    val mountedWallId: String?,
    val magneticPreview: WallSnapResult?
)
