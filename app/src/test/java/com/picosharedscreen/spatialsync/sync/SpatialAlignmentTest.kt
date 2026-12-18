package com.picosharedscreen.spatialsync.sync

import org.junit.Assert.*
import org.junit.Test

class SpatialAlignmentTest {
    private val solver = RoomFrameSolver
    private val eye = Vec3(0f, 1.6f, 0f)
    private val tv = PlaneObservation("tv", "WALL", Vec3(0f, 1.3f, -2.5f), Vec3(0f, 0f, 1f), 4.2f, 2.6f)
    private val opposite = tv.copy(id = "sofa", center = Vec3(0f, 1.3f, 2.5f), normal = tv.normal * -1f)
    private val right = tv.copy(id = "right", center = Vec3(2.1f, 1.3f, -.8f), normal = Vec3(-1f, 0f, 0f), width = 2.4f)
    private val left = right.copy(id = "left", center = Vec3(-2.1f, 1.3f, .8f), normal = right.normal * -1f)
    private val floor = PlaneObservation("floor", "FLOOR", Vec3(0f,0f,0f), Vec3(0f,1f,0f), 4.2f, 5f)
    private val host = solver.projectionFrame(listOf(tv, right, floor), eye, tv.id)!!

    @Test fun rejectsOnlyOppositeWallEvenWhenDimensionsAreExact() {
        assertNull(solver.matchReferenceFrame(listOf(opposite), host.signature, eye))
        assertNull(solver.matchReferenceFrame(listOf(opposite, right), host.signature, eye))
        assertNull(solver.matchReferenceFrame(listOf(tv, right), host.signature.copy(auxiliaryWalls = emptyList()), eye))
    }

    @Test fun rejectsSymmetricRoomWithIndistinguishableConstellations() {
        val room = listOf(tv, opposite, right, left)
        val target = solver.projectionFrame(room, eye, tv.id)!!
        assertNull(solver.matchReferenceFrame(room, target.signature, eye))
    }

    @Test fun matchingDoorResolvesHalfTurnButCannotReplaceMissingSideWalls() {
        val door = tv.copy(id = "door", semantic = "DOOR", center = Vec3(1.4f, 1f, -2.5f), width = .84f)
        val room = listOf(tv, opposite, right, left, door)
        val target = solver.projectionFrame(room, eye, tv.id)!!
        val matched = solver.matchReferenceFrame(room.reversed(), target.signature, eye)
        assertEquals(tv.id, matched?.matchedPlaneId)
        assertNull(solver.matchReferenceFrame(listOf(tv, door), target.signature, eye))
        assertNull(solver.matchReferenceFrame(room.dropLast(1), target.signature, eye))
    }

    @Test fun mismatchedPartialScanDoesNotLock() {
        val cropped = tv.copy(width = tv.width - .44f)
        assertNull(solver.matchReferenceFrame(listOf(cropped, right), host.signature, eye))
    }

    @Test fun offsetWallCenterIsCorrectedBySidePlaneAndFloor() {
        val shifted = tv.copy(id = "viewer", center = tv.center + Vec3(.15f, -.085f, 0f))
        val viewer = solver.matchReferenceFrame(listOf(shifted, right, floor), host.signature, eye)!!
        val screen = Pose3D(tv.center + Vec3(.24f, .11f, .032f), Quat4.IDENTITY)
        val projected = solver.toWorld(viewer, solver.toRoom(host, screen))
        assertEquals(0f, (projected.position - screen.position).length(), .001f)
    }

    @Test fun rejectsConflictingLateralEvidence() {
        val room = listOf(tv, left, right)
        val target = solver.projectionFrame(room, eye, tv.id)!!
        val conflicting = right.copy(center = right.center + Vec3(.17f, 0f, 0f))
        assertNull(solver.matchReferenceFrame(listOf(tv, left, conflicting), target.signature, eye))
    }

    @Test fun cannotReuseOneSideForTwoLandmarks() {
        val duplicate = host.signature.copy(auxiliaryWalls = List(2) { host.signature.auxiliaryWalls.single() })
        assertNull(solver.matchReferenceFrame(listOf(tv, right), duplicate, eye))
    }

    @Test fun realMountWinsOverDistinctiveReferenceAndMissingMountDoesNotSubstitute() {
        val planes = listOf(tv, opposite, right)
        assertEquals(right.id, solver.selectReferenceFrame(planes, eye)!!.matchedPlaneId)
        val mounted = solver.projectionFrame(planes, eye, tv.id)!!
        assertEquals(tv.id, mounted.signature.referenceId)
        assertNull(solver.projectionFrame(listOf(opposite, right), eye, tv.id))
    }

    @Test fun waitsForConsensusHandlesDropoutsAndReacquires() {
        val t = AlignmentTracker()
        assertNull(t.update(0, "a", host))
        assertNull(t.update(200, "a", host))
        assertEquals(host, t.update(400, "a", host))
        assertNotNull(t.update(700, "a", null))
        assertNull(t.update(1900, "a", null))
        assertNull(t.update(2100, "a", host))
        assertNull(t.update(2300, "a", host))
        assertEquals(host, t.update(2600, "a", host))
        assertNull(t.update(3000, "b", host))
        assertEquals(host, t.update(3100, "b", host, manual = true))
        assertNull(t.update(3200, null, null))
    }

    @Test fun rejectsOneFrameJumpAndSmoothsSmallDrift() {
        val t = AlignmentTracker()
        t.update(0, "a", host, manual = true)
        val jump = host.copy(origin = opposite.center)
        assertEquals(host, t.update(80, "a", jump))
        val little = host.copy(origin = host.origin + Vec3(.04f,0f,0f))
        val smoothed = t.update(280, "a", little)!!
        assertTrue(smoothed.origin.x > 0f && smoothed.origin.x < little.origin.x)
    }
}
