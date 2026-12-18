package com.picosharedscreen.spatialsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.random.Random

class ScanRegistrationTest {
    private val rnd = Random(20261217)

    /** A furnished room sampled on its surfaces, like a headset's mesh would give. */
    private fun room(furnished: Boolean, seed: Int): List<ScanPoint> {
        val r = Random(seed)
        val l = 5f
        val d = 4f
        val h = 2.7f
        val points = ArrayList<ScanPoint>()

        fun surface(
            kind: Byte, corner: Vec3, u: Vec3, v: Vec3, step: Float = 0.05f,
            skip: ((Float, Float) -> Boolean)? = null
        ) {
            val nu = maxOf(1, (u.length() / step).toInt())
            val nv = maxOf(1, (v.length() / step).toInt())
            for (i in 0..nu) for (j in 0..nv) {
                val fu = i.toFloat() / nu
                val fv = j.toFloat() / nv
                if (skip != null && skip(fu, fv)) continue
                val p = corner + u * fu + v * fv + Vec3(r.nextFloat() - .5f, r.nextFloat() - .5f, r.nextFloat() - .5f) * .02f
                points += ScanPoint(p.x, p.y, p.z, kind)
            }
        }

        fun box(kind: Byte, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) {
            surface(kind, Vec3(x0, y1, z0), Vec3(x1 - x0, 0f, 0f), Vec3(0f, 0f, z1 - z0))
            surface(kind, Vec3(x0, y0, z0), Vec3(x1 - x0, 0f, 0f), Vec3(0f, y1 - y0, 0f))
            surface(kind, Vec3(x0, y0, z0), Vec3(0f, 0f, z1 - z0), Vec3(0f, y1 - y0, 0f))
            surface(kind, Vec3(x1, y0, z0), Vec3(0f, 0f, z1 - z0), Vec3(0f, y1 - y0, 0f))
        }

        val wall = ScanCloud.KIND_WALL.toByte()
        // North wall with a door near its east end.
        surface(wall, Vec3(0f, 0f, 0f), Vec3(l, 0f, 0f), Vec3(0f, h, 0f)) { fu, fv -> fu > .72f && fv < .76f }
        surface(wall, Vec3(0f, 0f, d), Vec3(l, 0f, 0f), Vec3(0f, h, 0f))
        surface(wall, Vec3(0f, 0f, 0f), Vec3(0f, 0f, d), Vec3(0f, h, 0f))
        surface(wall, Vec3(l, 0f, 0f), Vec3(0f, 0f, d), Vec3(0f, h, 0f))
        // Floor and ceiling are scanned too. They must not drive the alignment.
        surface(ScanCloud.KIND_FLOOR.toByte(), Vec3(0f, 0f, 0f), Vec3(l, 0f, 0f), Vec3(0f, 0f, d), 0.12f)
        surface(ScanCloud.KIND_CEILING.toByte(), Vec3(0f, h, 0f), Vec3(l, 0f, 0f), Vec3(0f, 0f, d), 0.12f)
        if (furnished) {
            box(ScanCloud.KIND_SOFA.toByte(), 1.0f, 2.6f, 0f, 0.85f, 3.2f, 4f)
            box(ScanCloud.KIND_TABLE.toByte(), 1.3f, 2.3f, .40f, .45f, 2.3f, 2.9f)
            box(ScanCloud.KIND_CABINET.toByte(), 1.5f, 3.5f, 0f, .5f, 0f, .45f)
            box(ScanCloud.KIND_CABINET.toByte(), 4.6f, 5f, 0f, 2.0f, 2.6f, 3.6f)
        }
        return points
    }

    /** What one headset sees, in its own Stage frame: origin at its feet, x forward turned by [yaw]. */
    private fun observe(scene: List<ScanPoint>, seed: Int, yaw: Float, feet: Vec3, visible: ((Vec3) -> Boolean)? = null): ScanCloud {
        val r = Random(seed)
        val q = ScanRegistration.yawQuat(yaw)
        val points = ArrayList<ScanPoint>()
        for (p in scene) {
            val at = Vec3(p.x + (r.nextFloat() - .5f) * .04f, p.y + (r.nextFloat() - .5f) * .04f, p.z + (r.nextFloat() - .5f) * .04f)
            if (visible != null && !visible(at)) continue
            val d = q.rotate(at - feet)
            points += ScanPoint(d.x, d.y, d.z, p.kind)
        }
        return ScanCloud.voxel(points)
    }

    private fun yawDegrees(q: Quat4): Float {
        // Yaw quaternion (0, s, 0, c): 2*atan2(y, w), with the project's sign convention.
        return Math.toDegrees(2 * kotlin.math.atan2(q.y.toDouble(), q.w.toDouble())).toFloat()
    }

    private fun angularError(a: Quat4, b: Quat4): Float {
        val dot = abs(a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w).coerceAtMost(1f)
        return Math.toDegrees(2 * acos(dot).toDouble()).toFloat()
    }

    private val feetA = Vec3(2.5f, 0f, 3.4f)
    private val feetB = Vec3(1.6f, -.02f, 3.2f)
    private val headingA = 20f
    private val headingB = 93f

    private fun truth(): Pair<Float, Vec3> {
        val yaw = headingB - headingA
        return yaw to ScanRegistration.yawQuat(headingB).rotate(feetA - feetB)
    }

    @Test fun recoversAKnownTransformBetweenTwoFrames() {
        val scene = room(furnished = true, seed = 1)
        val host = observe(scene, seed = 11, yaw = headingA, feet = feetA)
        val viewer = observe(scene, seed = 12, yaw = headingB, feet = feetB)
        val (yaw, origin) = truth()
        val start = System.nanoTime()
        val alignment = ScanRegistration.align(host, viewer)
        println("full room: ${(System.nanoTime() - start) / 1e6} ms, host=${host.points.size} viewer=${viewer.points.size}")
        assertNotNull(alignment)
        println("full room: yaw=${yawDegrees(alignment!!.rotation)} (true $yaw) origin=${alignment.origin} (true $origin) " +
            "overlap=${alignment.overlap} margin=${alignment.margin} rms=${alignment.rms}")
        assertTrue("trusted", alignment.isTrusted)
        assertTrue("yaw error ${angularError(alignment.rotation, ScanRegistration.yawQuat(yaw))}", angularError(alignment.rotation, ScanRegistration.yawQuat(yaw)) < 1.5f)
        assertTrue("origin error ${(alignment.origin - origin).length()}", (alignment.origin - origin).length() < .08f)
    }

    @Test fun alignsWhenTheViewerHasOnlyLookedTowardsHalfTheRoom() {
        val scene = room(furnished = true, seed = 2)
        val host = observe(scene, seed = 21, yaw = headingA, feet = feetA)
        val viewer = observe(scene, seed = 22, yaw = headingB, feet = feetB) { it.z < 2.4f }
        val (yaw, origin) = truth()
        val alignment = ScanRegistration.align(host, viewer)
        println("half room: yaw=${yawDegrees(alignment!!.rotation)} (true $yaw) origin=${alignment.origin} (true $origin) " +
            "overlap=${alignment.overlap} margin=${alignment.margin}")
        assertTrue(alignment.isTrusted)
        assertTrue(angularError(alignment.rotation, ScanRegistration.yawQuat(yaw)) < 1.5f)
        assertTrue((alignment.origin - origin).length() < .10f)
    }

    @Test fun refusesABareSymmetricRoom() {
        val scene = room(furnished = false, seed = 3)
        val host = observe(scene, seed = 31, yaw = headingA, feet = feetA)
        val viewer = observe(scene, seed = 32, yaw = headingB, feet = feetB)
        val alignment = ScanRegistration.align(host, viewer)
        println("bare room: ${alignment?.let { "overlap=${it.overlap} margin=${it.margin}" }}")
        assertNotNull(alignment)
        assertFalse("two placements fit equally", alignment!!.isTrusted)
    }

    @Test fun refusesAViewerThatHasOnlyScannedOneWall() {
        val scene = room(furnished = true, seed = 4)
        val host = observe(scene, seed = 41, yaw = headingA, feet = feetA)
        val viewer = observe(scene, seed = 42, yaw = headingB, feet = feetB) { it.z < .3f }
        val alignment = ScanRegistration.align(host, viewer)
        println("one wall: ${alignment?.let { "overlap=${it.overlap} margin=${it.margin}" }}")
        assertTrue(alignment == null || !alignment.isTrusted)
    }

    @Test fun returnsNullWithoutEnoughGeometry() {
        val few = ScanCloud((0 until 40).map { ScanPoint(it * .1f, 1f, 0f, ScanCloud.KIND_WALL.toByte()) })
        assertNull(ScanRegistration.align(few, ScanCloud.voxel(room(furnished = true, seed = 5))))
    }

    /** A real dump from the PICO emulator's spatial mesh (6359 voxels, 48 anchors). */
    private fun emulatorRoom(): ScanCloud {
        val bytes = javaClass.getResourceAsStream("/mesh/emulator-room.psc")!!.use { it.readBytes() }
        return ScanCloud.decode(bytes)!!
    }

    /** The same room as another headset would hold it: moved into its own frame, scanned again. */
    private fun moved(cloud: ScanCloud, yaw: Float, origin: Vec3, seed: Int, visible: ((ScanPoint) -> Boolean)? = null): ScanCloud {
        val r = Random(seed)
        val q = ScanRegistration.yawQuat(yaw)
        val points = cloud.points.filter { visible == null || visible(it) }.map { p ->
            val d = q.rotate(Vec3(p.x, p.y, p.z)) + origin + Vec3((r.nextFloat() - .5f) * .03f, (r.nextFloat() - .5f) * .03f, (r.nextFloat() - .5f) * .03f)
            ScanPoint(d.x, d.y, d.z, p.kind)
        }
        return ScanCloud.voxel(points)
    }

    @Test fun registersTheRealEmulatorRoomFromAnotherFrame() {
        val host = emulatorRoom()
        val yaw = 47f
        val origin = Vec3(1.1f, .03f, -.7f)
        val viewer = moved(host, yaw, origin, seed = 71)
        val start = System.nanoTime()
        val alignment = ScanRegistration.align(host, viewer)
        println("emulator room: ${(System.nanoTime() - start) / 1e6} ms yaw=${yawDegrees(alignment!!.rotation)} (true $yaw) " +
            "origin=${alignment.origin} (true $origin) overlap=${alignment.overlap} margin=${alignment.margin} rms=${alignment.rms}")
        assertTrue(alignment.isTrusted)
        assertTrue("yaw error ${angularError(alignment.rotation, ScanRegistration.yawQuat(yaw))}",
            angularError(alignment.rotation, ScanRegistration.yawQuat(yaw)) < 1.5f)
        assertTrue("origin error ${(alignment.origin - origin).length()}", (alignment.origin - origin).length() < .10f)
    }

    @Test fun registersTheEmulatorRoomFromAWedgeOfIt() {
        val host = emulatorRoom()
        val yaw = -118f
        val origin = Vec3(-.6f, 0f, .9f)
        // Only what is in front of the viewer, in a 120 degree wedge.
        val viewer = moved(host, yaw, origin, seed = 72) { p ->
            val d = q(yaw).rotate(Vec3(p.x, p.y, p.z)) + origin
            kotlin.math.abs(kotlin.math.atan2(d.z.toDouble(), d.x.toDouble())) < Math.toRadians(60.0)
        }
        val start = System.nanoTime()
        val alignment = ScanRegistration.align(host, viewer)
        println("emulator wedge (${viewer.points.size} pts): ${(System.nanoTime() - start) / 1e6} ms " +
            "yaw=${yawDegrees(alignment!!.rotation)} (true $yaw) origin=${alignment.origin} (true $origin) " +
            "overlap=${alignment.overlap} margin=${alignment.margin}")
        assertTrue(alignment.isTrusted)
        assertTrue(angularError(alignment.rotation, ScanRegistration.yawQuat(yaw)) < 1.5f)
        assertTrue("origin error ${(alignment.origin - origin).length()}", (alignment.origin - origin).length() < .12f)

    }

    private fun q(yaw: Float) = ScanRegistration.yawQuat(yaw)

    @Test fun floorCeilingAndPeopleDoNotDriveTheAlignment() {
        val points = listOf(
            ScanPoint(0f, .01f, 0f, ScanCloud.KIND_FLOOR.toByte()),
            ScanPoint(0f, 2.65f, 0f, ScanCloud.KIND_CEILING.toByte()),
            ScanPoint(1f, 1.2f, 1f, ScanCloud.KIND_HUMAN.toByte()),
            ScanPoint(1f, 1.2f, 1f, ScanCloud.KIND_WALL.toByte())
        )
        assertEquals(listOf(points[3]), ScanRegistration.structural(points))
    }

    @Test fun cloudTravelsThroughItsEncoding() {
        assertEquals(ScanCloud.KIND_COUNT, ScanCloud.KIND_NAMES.size)
        val cloud = ScanCloud.voxel(room(furnished = true, seed = 6))
        val back = ScanCloud.decode(cloud.encode())
        assertNotNull(back)
        assertEquals(cloud.points, back!!.points)
        assertNull(ScanCloud.decode(byteArrayOf(1, 2, 3)))
        assertNull(ScanCloud.decode(cloud.encode().copyOf(cloud.encode().size / 2)))
    }

    @Test fun repeatedBaysAtTheSameHeadingRequireMoreEvidence() {
        val original = emulatorRoom()
        for (center in listOf(-3f, 0f, 2f, 4f)) {
            val one = original.points.filter { abs(it.x - center) < 1.35f }.map { it.copy(x = it.x - center) }
            val both = one.flatMap { listOf(it.copy(x = it.x - 1.6f), it.copy(x = it.x + 1.6f)) }
            val fit = ScanRegistration.align(ScanCloud.voxel(both), ScanCloud.voxel(one))
            assertFalse("ambiguous center=$center margin=${fit?.margin}", fit?.isTrusted == true)
            val noisy = moved(ScanCloud.voxel(one), 47f, Vec3(.2f, .01f, -.3f), seed = 302)
            val rotated = ScanRegistration.align(ScanCloud.voxel(both), noisy)
            assertFalse("rotated repeat center=$center", rotated?.isTrusted == true)
        }
    }

    @Test fun voxelGridDoesNotMergeNegativeAndPositiveCellsAtZero() {
        val p = ScanPoint(.09f, 1f, 0f, 3)
        assertEquals(2, ScanCloud.voxel(listOf(p, p.copy(x = -.09f))).points.size)
    }

    @Test fun sameSizeMeshMotionOnEitherSideRepositionsTheScreen() {
        val base = emulatorRoom()
        val screen = Pose3D(Vec3(.3f, 1.2f, -1f), Quat4.IDENTITY)
        val shifted = ScanCloud(base.points.map { it.copy(x = it.x + .75f) })
        for (hostMoved in listOf(false, true)) {
            val viewer = ViewerRegistration()
            viewer.reset("active")
            viewer.lock.offer(ScanRegistration.align(base, base))
            val hostCloud = if (hostMoved) shifted else base
            val myCloud = if (hostMoved) base else shifted
            val fit = ScanRegistration.align(hostCloud, myCloud)
            assertEquals(ScanLock.Verdict.DISPUTED, viewer.lock.offer(fit))
            assertNull(viewer.current("active"))
            assertEquals(ScanLock.Verdict.RELOCKED, viewer.lock.offer(fit))
            val actual = RoomFrameSolver.toWorld(viewer.current("active")!!, screen)
            val expected = screen.position + Vec3(if (hostMoved) -.75f else .75f, 0f, 0f)
            assertTrue((expected - actual.position).length() < .01f)
        }
    }
}
