package com.picosharedscreen.spatialsync.sync

import com.picosharedscreen.spatialsync.platform.CinemaClockSyncMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class RoomFrameSolverTest {
    private fun yawQuat(degrees: Float): Quat4 {
        val rad = (degrees * PI / 180.0).toFloat() * 0.5f
        return Quat4(0f, sin(rad), 0f, cos(rad)).normalized()
    }

    private fun transformPlane(p: PlaneObservation, shift: Vec3, yawDeg: Float): PlaneObservation {
        val q = yawQuat(yawDeg)
        return p.copy(
            center = shift + q.rotate(p.center),
            normal = q.rotate(p.normal).normalized()
        )
    }

    @Test
    fun matchesRoomAndReconstructsWindowAcrossShiftedAndRotatedOrigins() {
        val planesA = listOf(
            PlaneObservation("floorA", "FLOOR", Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f), 4.0f, 4.0f),
            PlaneObservation("wallBed", "WALL", Vec3(-0.5f, 1.93f, -4.28f), Vec3(0f, 0f, 1f), 2.22f, 1.54f),
            PlaneObservation("wallSide", "WALL", Vec3(2.4f, 1.50f, -1.5f), Vec3(-1f, 0f, 0f), 3.10f, 2.50f)
        )
        val observerA = Vec3(0f, 1.65f, 0f)
        val frameA = RoomFrameSolver.selectReferenceFrame(planesA, observerA)
        assertNotNull(frameA)

        val windowWorldA = Pose3D(Vec3(0.35f, 1.55f, -1.60f), yawQuat(25f))
        val windowInRoom = RoomFrameSolver.toRoom(frameA!!, windowWorldA)

        val shiftB = Vec3(4.5f, 0.2f, -3.2f)
        val yawB = 127f
        val qB = yawQuat(yawB)
        val planesB = planesA.map { p ->
            val tp = transformPlane(p, shiftB, yawB)
            if (p.id == frameA.matchedPlaneId) tp.copy(normal = tp.normal * -1f) else tp
        }
        val observerB = shiftB + qB.rotate(Vec3(0.8f, 1.65f, -0.4f))

        val frameB = RoomFrameSolver.matchReferenceFrame(planesB, frameA.signature, observerB)
        assertNotNull("Receiver B must match wall purely from invariant physical features", frameB)
        assertEquals(frameA.matchedPlaneId, frameB!!.matchedPlaneId)

        val windowWorldB = RoomFrameSolver.toWorld(frameB, windowInRoom)
        val expectedPosB = shiftB + qB.rotate(windowWorldA.position)
        val expectedRotB = (qB * windowWorldA.rotation).normalized()

        assertEquals(expectedPosB.x, windowWorldB.position.x, 1e-3f)
        assertEquals(expectedPosB.y, windowWorldB.position.y, 1e-3f)
        assertEquals(expectedPosB.z, windowWorldB.position.z, 1e-3f)

        val dot = kotlin.math.abs(
            expectedRotB.x * windowWorldB.rotation.x +
                expectedRotB.y * windowWorldB.rotation.y +
                expectedRotB.z * windowWorldB.rotation.z +
                expectedRotB.w * windowWorldB.rotation.w
        )
        assertEquals(1f, dot, 1e-3f)
    }

    @Test
    fun disambiguatesSymmetricLivingRoomWallsUsingNeighborConstellation() {
        // Rectangular living room with TWO identical 4.2m x 2.6m opposite walls (north & south)
        // plus an asymmetric east wall (closer to north end).
        val planesA = listOf(
            PlaneObservation("floor", "FLOOR", Vec3(0f, 0f, 0f), Vec3(0f, 1f, 0f), 5.0f, 5.0f),
            PlaneObservation("northTvWall", "WALL", Vec3(0f, 1.3f, -2.5f), Vec3(0f, 0f, 1f), 4.20f, 2.60f),
            PlaneObservation("southSofaWall", "WALL", Vec3(0f, 1.3f, 2.5f), Vec3(0f, 0f, -1f), 4.20f, 2.60f),
            PlaneObservation("eastWindowWall", "WALL", Vec3(2.1f, 1.3f, -0.8f), Vec3(-1f, 0f, 0f), 2.40f, 2.60f)
        )
        val wallsA = RoomFrameSolver.filterUsableWalls(planesA)
        val frameA = RoomFrameSolver.buildFrameFromWall(wallsA[0], 0f, Vec3(0f, 1.6f, 0f), wallsA)

        // Partner B enters from +95 deg rotated & shifted tracking origin
        val shiftB = Vec3(-3.0f, 0.1f, 4.2f)
        val yawB = -95f
        val qB = yawQuat(yawB)
        val planesB = planesA.map { transformPlane(it, shiftB, yawB) }
        val obsB = shiftB + qB.rotate(Vec3(-0.4f, 1.55f, 0.5f))

        val matchedB = RoomFrameSolver.matchReferenceFrame(planesB, frameA.signature, obsB)
        assertNotNull("Neighbor constellation must resolve symmetric living room walls", matchedB)
        assertEquals("northTvWall", matchedB!!.matchedPlaneId)
    }

    @Test
    fun rejectsAmbiguousIdenticalWallsWithoutAuxiliaryHints() {
        val ambiguousWalls = listOf(
            PlaneObservation("w1", "WALL", Vec3(0f, 1.5f, -3f), Vec3(0f, 0f, 1f), 2.0f, 2.0f),
            PlaneObservation("w2", "WALL", Vec3(0f, 1.5f, 3f), Vec3(0f, 0f, -1f), 2.01f, 1.99f)
        )
        val sig = WallSignature(2.0f, 2.0f, 1.5f, 0f)
        assertNull(RoomFrameSolver.matchReferenceFrame(ambiguousWalls, sig, Vec3(0f, 1.65f, 0f)))
    }

    @Test
    fun ranksSolidLivingRoomWallAboveWindowObstructedWall() {
        val windowWall = PlaneObservation("wallWithWindow", "WALL", Vec3(0f, 1.4f, -2.5f), Vec3(0f, 0f, 1f), 3.6f, 2.6f)
        val cleanTvWall = PlaneObservation("solidTvWall", "WALL", Vec3(2.1f, 1.4f, -1.6f), Vec3(-0.707f, 0f, 0.707f), 3.5f, 2.6f)
        val bigWindow = PlaneObservation("win1", "WINDOW", Vec3(0f, 1.5f, -2.48f), Vec3(0f, 0f, 1f), 2.4f, 1.8f)

        val ranked = WallSnapSolver.rankWallsForCasting(
            walls = listOf(windowWall, cleanTvWall),
            headPos = Vec3(0f, 1.6f, 0f),
            headForward = Vec3(0f, 0f, -1f),
            obstacles = listOf(bigWindow)
        )
        assertEquals("solidTvWall", ranked.first().id)
    }

    @Test
    fun computesAccurateOffscreenGazeGuidance() {
        val head = Vec3(0f, 1.6f, 0f)
        val fwd = Vec3(0f, 0f, -1f)
        assertEquals("", WallSnapSolver.computeOffscreenDirectionHint(head, fwd, Vec3(0.2f, 1.6f, -2.0f)))
        assertTrue(WallSnapSolver.computeOffscreenDirectionHint(head, fwd, Vec3(-2.5f, 1.6f, 0f)).contains("左侧"))
        assertTrue(WallSnapSolver.computeOffscreenDirectionHint(head, fwd, Vec3(2.5f, 1.6f, 0f)).contains("右侧"))
        assertTrue(WallSnapSolver.computeOffscreenDirectionHint(head, fwd, Vec3(0f, 1.6f, 2.5f)).contains("身后"))
    }

    @Test
    fun pllClockSyncLocksWithinDeadbandAndNudgesSmoothly() {
        assertEquals(1.0f, CinemaClockSyncMath.computePllTargetRate(1.0f, 22L), 1e-4f)
        assertEquals(1.0f, CinemaClockSyncMath.computePllTargetRate(1.0f, -30L), 1e-4f)
        val faster = CinemaClockSyncMath.computePllTargetRate(1.0f, 160L)
        assertTrue("Behind host must speed up gently: $faster", faster > 1.01f && faster <= 1.045f)
        val slower = CinemaClockSyncMath.computePllTargetRate(1.0f, -160L)
        assertTrue("Ahead of host must slow down gently: $slower", slower < 0.99f && slower >= 0.955f)
        assertEquals(200L, CinemaClockSyncMath.circularDriftMs(100L, 17900L, 18000L))
    }

    @Test
    fun roomCodeCodecIsDeterministic() {
        val u1 = RoomCodeCodec.roomUuidFromCode("4829")
        val u2 = RoomCodeCodec.roomUuidFromCode("4829")
        assertEquals(36, u1.length)
        assertEquals(u1, u2)
    }
}
