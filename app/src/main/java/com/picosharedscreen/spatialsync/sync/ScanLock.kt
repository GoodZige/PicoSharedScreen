package com.picosharedscreen.spatialsync.sync

import kotlin.math.abs
import kotlin.math.cos

/** The [RoomFrame] a scan alignment becomes: Host A's Stage coordinates mapped into Viewer B's. */
object ScanFrame {
    /** [RoomFrame.matchedPlaneId] of a frame that came from mesh registration rather than a wall. */
    const val ID = "scan"

    fun of(alignment: ScanAlignment): RoomFrame = RoomFrame(
        origin = alignment.origin,
        rotation = alignment.rotation,
        signature = WallSignature(
            wallWidth = 0f,
            wallHeight = 0f,
            wallCenterElevation = 0f,
            floorY = 0f,
            referenceId = ID
        ),
        matchedPlaneId = ID
    )
}

/**
 * Holds the frame Viewer B places the shared screen with once its spatial mesh has been
 * registered against Host A's scan. Results arrive every few seconds while both meshes grow, so:
 * the first trusted one locks, a nearby one refines in place, and a distant one has to be
 * confirmed by consecutive registrations before it may move a frame already in use.
 */
class ScanLock {
    enum class Verdict { NONE, LOCKED, REFINED, DISPUTED, RELOCKED }

    var frame: RoomFrame? = null
        private set
    private var overlap = 0f
    private var disputed: RoomFrame? = null

    private var refinement: RoomFrame? = null
    private var confirmations = 0
    val needsConfirmation get() = disputed != null

    fun reset() {
        frame = null
        refinement = null
        overlap = 0f
        disputed = null
        confirmations = 0
    }

    // The first correction is blended. On an unchanged fresh snapshot finish the movement
    // without a redundant registration. The display tracker interpolates to this target.
    fun settle() {
        refinement?.let { frame = it }
        refinement = null
    }

    fun offer(result: ScanAlignment?): Verdict {
        refinement = null
        if (result == null || !result.isTrusted) {
            disputed = null
            confirmations = 0
            return Verdict.NONE
        }
        val next = ScanFrame.of(result)
        val current = frame
        if (current == null) {
            frame = next
            overlap = result.overlap
            return Verdict.LOCKED
        }
        if (close(current, next)) {
            refinement = next
            frame = current.copy(
                origin = lerpVec3(current.origin, next.origin, .5f),
                rotation = slerpQuat(current.rotation, next.rotation, .5f)
            )
            overlap = maxOf(overlap, result.overlap)
            disputed = null
            return Verdict.REFINED
        }
        val rival = disputed
        confirmations = if (rival != null && close(rival, next)) confirmations + 1 else 1
        // A previously perfect scan must not veto a persistent correction from a partial view.
        val required = if (result.overlap >= overlap - .05f) 2 else 3
        if (confirmations >= required) {
            frame = next
            overlap = result.overlap
            disputed = null
            return Verdict.RELOCKED
        }
        disputed = next
        return Verdict.DISPUTED
    }

    private fun close(a: RoomFrame, b: RoomFrame): Boolean {
        if ((a.origin - b.origin).length() > REFINE_METERS) return false
        val x = a.rotation
        val y = b.rotation
        return abs(x.x*y.x + x.y*y.y + x.z*y.z + x.w*y.w) >= REFINE_DOT
    }

    companion object {
        const val REFINE_METERS = 0.12f
        private const val REFINE_DEGREES = 4f
        private val REFINE_DOT = cos(Math.toRadians((REFINE_DEGREES / 2).toDouble())).toFloat()
    }
}

/** A window acknowledgement binds uploads to one open showing and one tracking origin. */
class HostScanSession {
    var epoch = ""
        private set
    var scope = ""
        private set

    fun restart(enabled: Boolean) {
        epoch = if (enabled) java.util.UUID.randomUUID().toString() else ""
        scope = ""
    }

    fun acknowledge(sentEpoch: String, acceptedScope: String) {
        if (epoch.isNotEmpty() && epoch == sentEpoch) scope = acceptedScope
    }
}

/** Main-thread gate for results that may finish after a disconnect or an SDK reset. */
class ViewerRegistration {
    val lock = ScanLock()
    var scope = ""
        private set
    var generation = 0L
        private set

    fun reset(nextScope: String = "") {
        generation++
        scope = nextScope
        lock.reset()
    }

    fun current(expected: String): RoomFrame? =
        lock.frame?.takeIf { expected.isNotBlank() && scope == expected && !lock.needsConfirmation }
}
