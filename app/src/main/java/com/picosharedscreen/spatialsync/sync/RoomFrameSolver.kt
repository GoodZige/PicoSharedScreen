package com.picosharedscreen.spatialsync.sync

import kotlin.math.abs
import kotlin.math.sqrt

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else Vec3(0f, 0f, 1f)
    }
}

data class Quat4(val x: Float, val y: Float, val z: Float, val w: Float) {
    fun normalized(): Quat4 {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len > 1e-6f) Quat4(x / len, y / len, z / len, w / len) else IDENTITY
    }

    fun conjugate(): Quat4 = Quat4(-x, -y, -z, w)

    operator fun times(o: Quat4): Quat4 = Quat4(
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
        w * o.w - x * o.x - y * o.y - z * o.z
    ).normalized()

    fun rotate(v: Vec3): Vec3 {
        val qv = Vec3(x, y, z)
        val t = qv.cross(v) * 2f
        return v + t * w + qv.cross(t)
    }

    companion object {
        val IDENTITY = Quat4(0f, 0f, 0f, 1f)

        /** Build unit quaternion from right-handed orthonormal basis columns (xAxis, yAxis, zAxis). */
        fun fromBasis(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): Quat4 {
            val m00 = xAxis.x; val m01 = yAxis.x; val m02 = zAxis.x
            val m10 = xAxis.y; val m11 = yAxis.y; val m12 = zAxis.y
            val m20 = xAxis.z; val m21 = yAxis.z; val m22 = zAxis.z
            val trace = m00 + m11 + m22
            val q = when {
                trace > 0f -> {
                    val s = sqrt(trace + 1f) * 2f
                    Quat4((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    Quat4(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    Quat4((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    Quat4((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
                }
            }
            return q.normalized()
        }
    }
}

data class Pose3D(val position: Vec3, val rotation: Quat4)

data class PlaneObservation(
    val id: String,
    val semantic: String,
    val center: Vec3,
    val normal: Vec3,
    val width: Float,
    val height: Float
)

/**
 * SE(2)-invariant relative fingerprint of a neighboring wall expressed in the reference wall's
 * local frame (relX, relZ, inward normal dot-product). Allows automatic disambiguation in
 * symmetric rectangular living rooms where opposite walls share nearly identical dimensions!
 */
data class AuxiliaryWallHint(
    val width: Float,
    val height: Float,
    val relX: Float,
    val relZ: Float,
    val normalDot: Float,
    val normalX: Float? = null
)

// A door or window can break a 180-degree symmetry. Only send wall-relative geometry.
data class OpeningHint(val kind: String, val x: Float, val z: Float, val width: Float)

data class WallSignature(
    val wallWidth: Float,
    val wallHeight: Float,
    val wallCenterElevation: Float,
    val floorY: Float = 0f,
    val semantic: String = "WALL",
    val auxiliaryWalls: List<AuxiliaryWallHint> = emptyList(),
    val floorObserved: Boolean = false,
    val referenceId: String = "",
    val openings: List<OpeningHint> = emptyList()
)

data class RoomFrame(
    val origin: Vec3,
    val rotation: Quat4,
    val signature: WallSignature,
    val matchedPlaneId: String
)

/**
 * SE(2) pose-invariant room alignment solver with multi-wall constellation disambiguation.
 *
 * Identifies the reference wall exclusively by rigid-transform-invariant physical features
 * (width, height, elevation above floor + optional local-frame neighbor wall constellation)
 * and constructs a deterministic gravity-aligned wall basis oriented into the room interior.
 */
object RoomFrameSolver {
    private const val MIN_WALL_WIDTH = 0.80f
    private const val MIN_WALL_HEIGHT = 0.80f
    private const val MAX_NORMAL_Y = 0.25f
    private const val SIZE_TOLERANCE = 0.26f
    private const val ELEVATION_TOLERANCE = 0.28f
    private const val AMBIGUITY_MARGIN = 0.08f

    private fun floor(planes: List<PlaneObservation>): PlaneObservation? {
        val floors = planes.filter {
            it.semantic.equals("FLOOR", ignoreCase = true) && abs(it.normal.y) > 0.75f
        }
        return floors.maxByOrNull { it.width * it.height }
    }

    fun estimateFloorY(planes: List<PlaneObservation>): Float = floor(planes)?.center?.y ?: 0f

    fun filterUsableWalls(planes: List<PlaneObservation>): List<PlaneObservation> =
        planes.filter {
            it.semantic.equals("WALL", ignoreCase = true) &&
                it.width >= MIN_WALL_WIDTH &&
                it.height >= MIN_WALL_HEIGHT &&
                abs(it.normal.y) <= MAX_NORMAL_Y
        }

    fun filterWallObstacles(planes: List<PlaneObservation>): List<PlaneObservation> =
        planes.filter {
            it.semantic.equals("WINDOW", ignoreCase = true) ||
                it.semantic.equals("DOOR", ignoreCase = true) ||
                it.semantic.equals("DOOR_FRAME", ignoreCase = true)
        }

    /**
     * Sender selects the most distinctive large vertical wall (preferring a wall with unique
     * physical dimensions, attaching neighbor-wall constellation hints for symmetric rooms).
     */
    fun selectReferenceFrame(
        planes: List<PlaneObservation>,
        observerPos: Vec3
    ): RoomFrame? {
        val floorY = estimateFloorY(planes)
        val walls = filterUsableWalls(planes)
        if (walls.isEmpty()) return null

        val scored = walls.map { candidate ->
            val minGap = walls
                .filter { it.id != candidate.id }
                .minOfOrNull { other -> signatureDistance(candidate, other, floorY) }
                ?: 10f
            val area = candidate.width * candidate.height
            val uniqueBonus = if (minGap >= AMBIGUITY_MARGIN) 100f else 0f
            val score = uniqueBonus + minGap * 10f + area
            Triple(candidate, minGap, score)
        }
        val best = scored.maxByOrNull { it.third }?.first ?: return null
        return buildFrameFromWall(best, floorY, observerPos, walls, floor(planes) != null, planes)
    }

    /** While mounted, use the actual screen wall, including after the host moves it. */
    fun projectionFrame(
        planes: List<PlaneObservation>, eye: Vec3, mountedId: String?
    ): RoomFrame? {
        if (mountedId == null) return selectReferenceFrame(planes, eye)
        val walls = filterUsableWalls(planes)
        val wall = walls.find { it.id == mountedId } ?: return null
        return buildFrameFromWall(wall, estimateFloorY(planes), eye, walls, floor(planes) != null, planes)
    }

    private fun openingHints(planes: List<PlaneObservation>, origin: Vec3, rotation: Quat4): List<OpeningHint> =
        filterWallObstacles(planes).asSequence()
            .filter { it.width >= .35f && it.height >= .35f }
            .sortedByDescending { it.width * it.height }.take(6)
            .map {
                val p = rotation.conjugate().rotate(it.center - origin)
                OpeningHint(if (it.semantic.equals("WINDOW", true)) "WINDOW" else "DOOR", p.x, p.z, it.width)
            }.distinct().toList()

    private fun openingEvidence(expected: List<OpeningHint>, observed: List<OpeningHint>): Boolean =
        expected.any { e -> observed.any { o ->
            e.kind == o.kind && abs(e.width - o.width) < .20f &&
                abs(e.x - o.x) < .18f && abs(e.z - o.z) < .18f
        } }

    private data class Fit(val frame: RoomFrame, val error: Float)
    private data class Pairing(val expected: Int, val observed: Int, val dx: Float,
                               val error: Float, val lateral: Boolean)

    /**
     * Wall dimensions alone cannot distinguish the opposite side of a room. Require
     * independent lateral evidence even if a headset has seen just one candidate.
     * Compare in the inward-facing wall basis, never in either headset's world space.
     */
    fun matchReferenceFrame(
        planes: List<PlaneObservation>, target: WallSignature, observerPos: Vec3
    ): RoomFrame? {
        if (target.semantic != "WALL" || target.auxiliaryWalls.isEmpty()) return null
        val localFloor = floor(planes)
        val floorY = localFloor?.center?.y ?: 0f
        val walls = filterUsableWalls(planes)
        val fits = walls.mapNotNull { wall ->
            val dw = abs(wall.width - target.wallWidth)
            val dh = abs(wall.height - target.wallHeight)
            val dy = wall.center.y - floorY - target.wallCenterElevation
            if (!(dw <= SIZE_TOLERANCE && dh <= SIZE_TOLERANCE && abs(dy) <= ELEVATION_TOLERANCE))
                return@mapNotNull null
            val frame = buildFrameFromWall(wall, floorY, observerPos, walls, localFloor != null)
            val observed = frame.signature.auxiliaryWalls
            val expected = target.auxiliaryWalls
            val pairs = mutableListOf<Pairing>()
            for ((i, e) in expected.withIndex()) for ((j, o) in observed.withIndex()) {
                val dx = o.relX - e.relX
                val dz = o.relZ - e.relZ
                val width = o.width - e.width
                val height = o.height - e.height
                val angle = o.normalDot - e.normalDot
                if (e.normalX != null && abs(e.normalX - (o.normalX ?: continue)) > .15f) continue
                if (!(abs(dx) <= .25f && abs(dz) <= .20f && abs(width) <= .30f &&
                      abs(height) <= .30f && abs(angle) <= .12f)) continue
                val lateral = abs(e.normalDot) < .26f && abs(o.normalDot) < .26f
                val residual = sqrt(dz*dz + width*width + height*height + angle*angle + dx*dx*.25f)
                if (residual <= .33f) pairs += Pairing(i, j, dx, residual, lateral)
            }
            // One observed wall may support at most one transmitted landmark.
            val usedExpected = mutableSetOf<Int>()
            val usedObserved = mutableSetOf<Int>()
            val support = pairs.sortedBy { it.error }.filter {
                if (it.expected in usedExpected || it.observed in usedObserved) false
                else { usedExpected += it.expected; usedObserved += it.observed; true }
            }
            val side = support.filter { it.lateral }
            if (side.isEmpty() || support.size < minOf(2, expected.size)) return@mapNotNull null
            if (side.maxOf { it.dx } - side.minOf { it.dx } > .10f) return@mapNotNull null
            // A perpendicular plane fixes the lateral origin even with a cropped TV wall.
            val x = side.map { it.dx }.average().toFloat()
            val y = if (target.floorObserved && localFloor != null) -dy else 0f
            val origin = frame.origin + frame.rotation.rotate(Vec3(x, y, 0f))
            val error = sqrt(dw*dw + dh*dh + dy*dy) +
                support.map { it.error }.average().toFloat() + .14f * (expected.size - support.size)
            // Openings only rank otherwise valid multi-wall candidates.
            val matchesOpening = target.openings.isNotEmpty() && openingEvidence(
                target.openings, openingHints(planes, origin, frame.rotation)
            )
            Fit(frame.copy(origin = origin), error - if (matchesOpening) .16f else 0f)
        }.sortedBy { it.error }
        val best = fits.firstOrNull() ?: return null
        if (fits.size > 1 && fits[1].error - best.error < AMBIGUITY_MARGIN) return null
        return best.frame
    }

    /**
     * Manual 2-second wall alignment fallback: Viewer B taps the same living-room wall Host A is
     * projecting onto to immediately establish a clean RoomFrame even under heavy furniture occlusion.
     */
    fun buildManualFrameFromWall(
        wall: PlaneObservation,
        planes: List<PlaneObservation>,
        observerPos: Vec3
    ): RoomFrame {
        val floorY = estimateFloorY(planes)
        return buildFrameFromWall(wall, floorY, observerPos, filterUsableWalls(planes), floor(planes) != null)
    }

    fun buildFrameFromWall(
        wall: PlaneObservation,
        floorY: Float,
        observerPos: Vec3,
        allWalls: List<PlaneObservation> = emptyList(),
        floorObserved: Boolean = false,
        planes: List<PlaneObservation> = emptyList()
    ): RoomFrame {
        var horizNormal = Vec3(wall.normal.x, 0f, wall.normal.z).normalized()
        // Disambiguate normal sign deterministically: +Z always points inward toward the observer in the room.
        val toObserver = Vec3(observerPos.x - wall.center.x, 0f, observerPos.z - wall.center.z)
        if (toObserver.length() > 0.05f && horizNormal.dot(toObserver) < 0f) {
            horizNormal = Vec3(-horizNormal.x, 0f, -horizNormal.z)
        }
        val yAxis = Vec3(0f, 1f, 0f)
        val zAxis = horizNormal
        val xAxis = yAxis.cross(zAxis).normalized()
        val basis = Quat4.fromBasis(xAxis, yAxis, zAxis)

        val auxHints = allWalls
            .filter { it.id != wall.id }
            .sortedWith(compareByDescending<PlaneObservation> { it.width * it.height }.thenBy { it.id })
            .take(6)
            .map { other ->
                val rel = other.center - wall.center
                val relX = rel.dot(xAxis)
                val relZ = rel.dot(zAxis)
                var otherN = Vec3(other.normal.x, 0f, other.normal.z).normalized()
                val toObsOther = Vec3(observerPos.x - other.center.x, 0f, observerPos.z - other.center.z)
                if (toObsOther.length() > 0.05f && otherN.dot(toObsOther) < 0f) {
                    otherN = Vec3(-otherN.x, 0f, -otherN.z)
                }
                AuxiliaryWallHint(
                    width = other.width,
                    height = other.height,
                    relX = relX,
                    relZ = relZ,
                    normalDot = otherN.dot(zAxis),
                    normalX = otherN.dot(xAxis)
                )
            }

        val sig = WallSignature(
            wallWidth = wall.width,
            wallHeight = wall.height,
            wallCenterElevation = wall.center.y - floorY,
            floorY = floorY,
            semantic = wall.semantic,
            auxiliaryWalls = auxHints,
            floorObserved = floorObserved,
            referenceId = wall.id,
            openings = openingHints(planes, wall.center, basis)
        )
        return RoomFrame(
            origin = wall.center,
            rotation = basis,
            signature = sig,
            matchedPlaneId = wall.id
        )
    }

    /** Carry a mounted screen with an updated anchor, preserving its offset from that wall. */
    fun followMount(previous: RoomFrame?, next: RoomFrame?, mountedId: String?, pose: Pose3D): Pose3D {
        if (previous == null || next == null || mountedId == null ||
            previous.matchedPlaneId != mountedId || next.matchedPlaneId != mountedId ||
            (previous.origin == next.origin && previous.rotation == next.rotation)) return pose
        return toWorld(next, toRoom(previous, pose))
    }

    fun toRoom(frame: RoomFrame, worldPose: Pose3D): Pose3D {
        val inv = frame.rotation.conjugate()
        val localPos = inv.rotate(worldPose.position - frame.origin)
        val localRot = (inv * worldPose.rotation).normalized()
        return Pose3D(localPos, localRot)
    }

    fun toWorld(frame: RoomFrame, roomPose: Pose3D): Pose3D {
        val worldPos = frame.origin + frame.rotation.rotate(roomPose.position)
        val worldRot = (frame.rotation * roomPose.rotation).normalized()
        return Pose3D(worldPos, worldRot)
    }

    private fun signatureDistance(a: PlaneObservation, b: PlaneObservation, floorY: Float): Float {
        val dw = a.width - b.width
        val dh = a.height - b.height
        val de = (a.center.y - floorY) - (b.center.y - floorY)
        return sqrt(dw * dw + dh * dh + de * de)
    }
}
