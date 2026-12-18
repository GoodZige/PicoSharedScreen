package com.picosharedscreen.spatialsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos

class ScanLockTest {
    private fun alignment(yaw: Float, origin: Vec3, overlap: Float = .8f, margin: Float = 1.6f) =
        ScanAlignment(origin, ScanRegistration.yawQuat(yaw), overlap, margin, .03f)

    private fun angle(a: Quat4, b: Quat4): Float =
        Math.toDegrees(2 * acos(abs(a.x*b.x + a.y*b.y + a.z*b.z + a.w*b.w).coerceAtMost(1f)).toDouble()).toFloat()

    @Test fun ignoresResultsThatAreNotTrusted() {
        val lock = ScanLock()
        assertEquals(ScanLock.Verdict.NONE, lock.offer(null))
        assertEquals(ScanLock.Verdict.NONE, lock.offer(alignment(0f, Vec3(0f, 0f, 0f), overlap = .4f)))
        assertEquals(ScanLock.Verdict.NONE, lock.offer(alignment(0f, Vec3(0f, 0f, 0f), margin = 1.1f)))
        assertNull(lock.frame)
    }

    @Test fun theFirstTrustedResultLocksAndMapsTheHostStageFrameIntoTheViewers() {
        val lock = ScanLock()
        assertEquals(ScanLock.Verdict.LOCKED, lock.offer(alignment(90f, Vec3(1f, 0f, -2f))))
        val frame = lock.frame!!
        assertEquals(ScanFrame.ID, frame.matchedPlaneId)
        // The screen 2 m in front of the host is where the viewer's own Stage frame says that spot is.
        val placed = RoomFrameSolver.toWorld(frame, Pose3D(Vec3(2f, 1.2f, 0f), Quat4.IDENTITY))
        assertTrue("position ${placed.position}", (placed.position - Vec3(1f, 1.2f, -4f)).length() < 1e-4f)
        assertTrue("rotation ${placed.rotation}", angle(placed.rotation, ScanRegistration.yawQuat(90f)) < .01f)
    }

    @Test fun aNearbyResultRefinesInPlace() {
        val lock = ScanLock()
        lock.offer(alignment(0f, Vec3(0f, 0f, 0f)))
        assertEquals(ScanLock.Verdict.REFINED, lock.offer(alignment(1f, Vec3(.08f, .02f, -.06f))))
        val origin = lock.frame!!.origin
        assertTrue("origin $origin", (origin - Vec3(.04f, .01f, -.03f)).length() < 1e-4f)
        lock.settle()
        assertEquals(Vec3(.08f, .02f, -.06f), lock.frame!!.origin)
    }

    @Test fun aDistantResultNeedsASecondOneToAgreeWithIt() {
        val lock = ScanLock()
        lock.offer(alignment(0f, Vec3(0f, 0f, 0f)))
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(0f, Vec3(1.5f, 0f, 0f))))
        // Somewhere else again: agrees with neither the frame nor the first dispute.
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(0f, Vec3(3f, 0f, 0f))))
        assertTrue(lock.frame!!.origin.length() < 1e-6f)
        assertEquals(ScanLock.Verdict.RELOCKED, lock.offer(alignment(0f, Vec3(3.02f, 0f, .01f))))
        assertTrue((lock.frame!!.origin - Vec3(3.02f, 0f, .01f)).length() < 1e-6f)
    }

    @Test fun twoWeakerResultsCannotMoveAPlacedFrame() {
        val lock = ScanLock()
        lock.offer(alignment(0f, Vec3(0f, 0f, 0f), overlap = .9f))
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(0f, Vec3(1.5f, 0f, 0f), overlap = .6f)))
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(0f, Vec3(1.5f, 0f, 0f), overlap = .7f)))
        assertTrue(lock.frame!!.origin.length() < 1e-6f)
        // A result back where the frame already is clears the doubt, so the next distant one starts over.
        assertEquals(ScanLock.Verdict.REFINED, lock.offer(alignment(0f, Vec3(.01f, 0f, 0f), overlap = .9f)))
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(0f, Vec3(1.5f, 0f, 0f), overlap = .95f)))
    }

    @Test fun aDistantTurnNeedsTheSameConfirmation() {
        val lock = ScanLock()
        lock.offer(alignment(0f, Vec3(0f, 0f, 0f)))
        assertEquals(ScanLock.Verdict.REFINED, lock.offer(alignment(3f, Vec3(0f, 0f, 0f))))
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(alignment(20f, Vec3(0f, 0f, 0f))))
        assertEquals(ScanLock.Verdict.RELOCKED, lock.offer(alignment(21f, Vec3(.02f, 0f, 0f))))
        assertTrue(angle(lock.frame!!.rotation, ScanRegistration.yawQuat(21f)) < .01f)
    }

    @Test fun stableCorrectionCanOutliveAHistoricalHighScore() {
        val lock = ScanLock()
        lock.offer(alignment(0f, Vec3(0f, 0f, 0f), .99f))
        val moved = alignment(15f, Vec3(1f, 0f, 0f), .8f)
        repeat(2) { assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(moved)) }
        assertEquals(ScanLock.Verdict.RELOCKED, lock.offer(moved))
        assertEquals(moved.origin, lock.frame!!.origin)
    }

    @Test fun resetAndAmbiguityBreakConfirmationChains() {
        val lock = ScanLock()
        val first = alignment(0f, Vec3(0f, 0f, 0f))
        val moved = alignment(30f, Vec3(1f, 0f, 0f))
        lock.offer(first)
        lock.offer(moved)
        lock.offer(null)
        assertEquals(ScanLock.Verdict.DISPUTED, lock.offer(moved))
        lock.reset()
        assertNull(lock.frame)
        assertTrue(!lock.needsConfirmation)
        assertEquals(ScanLock.Verdict.LOCKED, lock.offer(moved))
    }

    @Test fun lateWindowAckCannotRestoreAnOldUploadScope() {
        val session = HostScanSession()
        session.restart(true)
        val first = session.epoch
        session.acknowledge(first, "old")
        assertEquals("old", session.scope)
        session.restart(true)
        session.acknowledge(first, "delayed")
        assertEquals("", session.scope)
        session.acknowledge(session.epoch, "next")
        assertEquals("next", session.scope)
        session.restart(false)
        assertEquals("", session.scope)
    }

    @Test fun viewerDoesNotProjectDuringDisputeOrAfterTrackingReset() {
        val viewer = ViewerRegistration()
        viewer.reset("one")
        val pose = alignment(0f, Vec3(0f, 0f, 0f))
        viewer.lock.offer(pose)
        assertTrue(viewer.current("one") != null)
        assertNull(viewer.current("two"))
        val moved = alignment(12f, Vec3(.5f, 0f, 0f))
        viewer.lock.offer(moved)
        assertNull(viewer.current("one"))
        viewer.lock.offer(moved)
        assertEquals(moved.origin, viewer.current("one")!!.origin)
        val before = viewer.generation
        viewer.reset("one")
        assertTrue(viewer.generation > before)
        assertNull(viewer.current("one"))
    }

    @Test fun sameAnchorMovingAndTurningPreservesOffsetAndUpdatesTheSecondScreen() {
        val a = ScanFrame.of(alignment(0f, Vec3(1f, 1f, -1f))).copy(matchedPlaneId = "wall")
        val b = ScanFrame.of(alignment(90f, Vec3(2f, 1f, 0f))).copy(matchedPlaneId = "wall")
        val initial = Pose3D(Vec3(1.5f, 1.2f, -1f), Quat4.IDENTITY)
        val moved = RoomFrameSolver.followMount(a, b, "wall", initial)
        assertTrue((moved.position - Vec3(2f, 1.2f, -.5f)).length() < .001f)
        assertTrue(angle(moved.rotation, b.rotation) < .01f)
        val viewer = ScanFrame.of(alignment(-90f, Vec3(-1f, 0f, 0f)))
        val screen = RoomFrameSolver.toWorld(viewer, moved)
        assertTrue((screen.position - Vec3(-.5f, 1.2f, 2f)).length() < .001f)
        assertTrue(angle(screen.rotation, Quat4.IDENTITY) < .01f)
        assertEquals(initial, RoomFrameSolver.followMount(a, b, "other", initial))
        assertEquals(initial, RoomFrameSolver.followMount(a, b, null, initial))
    }
}
