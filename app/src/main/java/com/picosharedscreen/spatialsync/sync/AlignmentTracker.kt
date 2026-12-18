package com.picosharedscreen.spatialsync.sync

import kotlin.math.abs

/** Debounce independent wall measurements. Never carry a pose across host references. */
class AlignmentTracker {
    private var reference: String? = null
    private var pending: RoomFrame? = null
    private var pendingSince = 0L
    private var samples = 0
    private var lastGood = 0L
    private var locked: RoomFrame? = null

    private fun close(a: RoomFrame, b: RoomFrame): Boolean {
        if (a.matchedPlaneId != b.matchedPlaneId || (a.origin - b.origin).length() > .06f) return false
        val x = a.rotation
        val y = b.rotation
        return abs(x.x*y.x + x.y*y.y + x.z*y.z + x.w*y.w) >= .99985f
    }

    fun update(now: Long, referenceId: String?, candidate: RoomFrame?, manual: Boolean = false): RoomFrame? {
        if (referenceId == null || referenceId != reference) {
            reference = referenceId
            locked = null
            pending = null
            if (referenceId == null) return null
        }
        val previous = locked
        if (candidate != null && (manual || (previous != null && close(previous, candidate)))) {
            pending = null
            lastGood = now
            locked = if (manual || previous == null) candidate else candidate.copy(
                origin = lerpVec3(previous.origin, candidate.origin, .24f),
                rotation = slerpQuat(previous.rotation, candidate.rotation, .24f)
            )
        } else {
            val last = pending
            if (candidate == null || last == null || !close(last, candidate)) {
                pending = candidate
                pendingSince = now
                samples = 1
            } else if (++samples >= 3 && now - pendingSince >= 400L) {
                locked = candidate
                lastGood = now
                pending = null
            }
            if (now - lastGood >= 1400L) locked = null
        }
        return locked
    }
}
