package com.picosharedscreen.spatialsync.sync

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where the host's Stage frame sits in the viewer's. Both frames are gravity aligned, so the
 * relation is a yaw plus a translation. `overlap` is the share of the smaller scan that the other
 * one explains. `margin` is the score of the best placement over the best rival far from it.
 */
class ScanAlignment(
    val origin: Vec3,
    val rotation: Quat4,
    val overlap: Float,
    val margin: Float,
    val rms: Float
) {
    /** False when the scans share too little, or two placements of the room fit equally well. */
    val isTrusted: Boolean get() = overlap >= MIN_OVERLAP && margin >= MIN_MARGIN

    companion object {
        const val MIN_OVERLAP = 0.50f
        const val MIN_MARGIN = 1.25f
    }
}

/**
 * Registers two room scans by search, so it needs no starting guess and assumes nothing about
 * the room's shape. For every yaw the overlap with every translation follows from one Fourier
 * transform. The best placement is then refined against the points themselves. A second
 * placement almost as good as the first means the scans do not decide, and the result is
 * reported as not trusted.
 */
object ScanRegistration {
    /** Raster cell of the global search, in metres. */
    const val CELL = 0.10f

    /** Cells per raster side. Both scans must fit, with room to spare, around their own origins. */
    const val GRID = 128
    private const val LAYERS = 3
    private const val MIN_CELLS = 150
    private const val LAG_RANGE = 40
    private const val RIVAL_DEGREES = 12
    private const val RIVAL_CELLS = 6
    private const val INLIER_METERS = 0.12f
    private const val MIN_PAIRS = 30
    private const val MAX_CANDIDATES = 6
    /** Cost of host structure that the viewer's own footprint holds nothing for. */
    private const val MISSING_COST = 0.5f
    private const val PEAKS_PER_YAW = 3
    private val DROPPED_KINDS = setOf(ScanCloud.KIND_HUMAN, ScanCloud.KIND_FLOOR, ScanCloud.KIND_CEILING)
    /** Walls make up almost every cell of a room and match their own mirror image. What is left
     *  (furniture, doors, windows) is what tells one placement from another, so it counts for more. */
    private val PLAIN_KINDS = setOf(ScanCloud.KIND_UNKNOWN, ScanCloud.KIND_WALL)
    private const val PLAIN_WEIGHT = 1f
    private const val TELLING_WEIGHT = 4f

    private fun weight(kind: Byte) = if (kind.toInt() in PLAIN_KINDS) PLAIN_WEIGHT else TELLING_WEIGHT

    private class Peak(val score: Float, val yaw: Int, val row: Int, val col: Int)
    private class Placement(val yaw: Float, val origin: Vec3)

    /** Structure that stays put and tells rooms apart: walls and furniture, not floor or ceiling. */
    fun structural(points: List<ScanPoint>) = points.filter {
        it.y >= 0.10f && it.y < 2.20f && it.kind.toInt() !in DROPPED_KINDS
    }

    /** Height bands keep furniture of different heights from looking the same from above. */
    private fun layerOf(y: Float) = when {
        y < 0.50f -> 0
        y < 1.20f -> 1
        else -> 2
    }

    private fun index(x: Float, z: Float): Int? {
        val row = floor(x / CELL).toInt() + GRID / 2
        val col = floor(z / CELL).toInt() + GRID / 2
        return if (row in 0 until GRID && col in 0 until GRID) row * GRID + col else null
    }

    fun yawQuat(degrees: Float): Quat4 {
        val half = Math.toRadians(degrees.toDouble() / 2).toFloat()
        return Quat4(0f, sin(half), 0f, cos(half)).normalized()
    }

    // A long, thin strip has no reliable constraint along the wall, even at 100% coverage.
    // The smaller covariance eigenvalue measures spread across the strip at arbitrary yaw.
    private fun hasDepth(points: List<ScanPoint>): Boolean {
        if (points.isEmpty()) return false
        val mx = points.sumOf { it.x.toDouble() } / points.size
        val mz = points.sumOf { it.z.toDouble() } / points.size
        var xx = 0.0
        var zz = 0.0
        var xz = 0.0
        for (point in points) {
            val x = point.x - mx
            val z = point.z - mz
            xx += x*x
            zz += z*z
            xz += x*z
        }
        val minor = (xx + zz - sqrt((xx - zz)*(xx - zz) + 4*xz*xz)) / (2 * points.size)
        return minor >= 0.15 * 0.15
    }

    fun align(host: ScanCloud, viewer: ScanCloud, yawStep: Int = 4): ScanAlignment? {
        // The viewer's scan is the raster and the host's points move over it, so what comes out
        // places host coordinates in the viewer's frame.
        require(yawStep in 1..360)
        val fft = Fft2D(GRID) // scratch arrays belong to this registration
        val a = structural(viewer.points)
        val b = structural(host.points)
        if (!hasDepth(a) || !hasDepth(b)) return null
        val spectraRe = Array(LAYERS) { FloatArray(GRID * GRID) }
        val spectraIm = Array(LAYERS) { FloatArray(GRID * GRID) }
        var cellsA = 0   // viewer cells
        for (p in a) {
            val i = index(p.x, p.z) ?: continue
            val layer = spectraRe[layerOf(p.y)]
            if (layer[i] == 0f) cellsA++
            layer[i] = maxOf(layer[i], weight(p.kind))
        }
        val scratch = Array(LAYERS) { FloatArray(GRID * GRID) }
        var cellsB = 0   // host cells
        for (p in b) {
            val i = index(p.x, p.z) ?: continue
            val layer = scratch[layerOf(p.y)]
            if (layer[i] == 0f) cellsB++
            layer[i] = 1f
        }
        if (cellsA < MIN_CELLS || cellsB < MIN_CELLS) return null
        for (k in 0 until LAYERS) fft.transform(spectraRe[k], spectraIm[k])

        val accRe = FloatArray(GRID * GRID)
        val accIm = FloatArray(GRID * GRID)
        val gridRe = FloatArray(GRID * GRID)
        val gridIm = FloatArray(GRID * GRID)

        val peaks = ArrayList<Peak>()
        fun evaluate(yaw: Int) {
            accRe.fill(0f)
            accIm.fill(0f)
            val radians = Math.toRadians(yaw.toDouble())
            val c = cos(radians).toFloat()
            val s = sin(radians).toFloat()
            for (k in 0 until LAYERS) {
                gridRe.fill(0f)
                gridIm.fill(0f)
                for (p in b) {
                    if (layerOf(p.y) != k) continue
                    val i = index(p.x * c + p.z * s, p.z * c - p.x * s) ?: continue
                    gridRe[i] = maxOf(gridRe[i], weight(p.kind))
                }
                fft.transform(gridRe, gridIm)
                val ar = spectraRe[k]
                val ai = spectraIm[k]
                for (i in accRe.indices) {
                    accRe[i] += ar[i] * gridRe[i] + ai[i] * gridIm[i]
                    accIm[i] += ar[i] * gridIm[i] - ai[i] * gridRe[i]
                }
            }
            fft.transform(accRe, accIm, inverse = true)
            // Suppress a neighbourhood in signed lag space, including across FFT wraparound.
            // A repeated bay can have exactly the same yaw as the best placement.
            repeat(PEAKS_PER_YAW) {
                var best = 0f
                var row = 0
                var col = 0
                for (r in -LAG_RANGE..LAG_RANGE) {
                    val offset = (r and (GRID - 1)) * GRID
                    for (k in -LAG_RANGE..LAG_RANGE) {
                        val value = accRe[offset + (k and (GRID - 1))]
                        if (value > best) {
                            best = value
                            row = r
                            col = k
                        }
                    }
                }
                if (best <= 0f) return
                peaks += Peak(best, yaw, row, col)
                for (dr in -RIVAL_CELLS..RIVAL_CELLS) for (dc in -RIVAL_CELLS..RIVAL_CELLS) {
                    if (dr*dr + dc*dc < RIVAL_CELLS*RIVAL_CELLS) {
                        accRe[((row + dr) and (GRID - 1)) * GRID + ((col + dc) and (GRID - 1))] = 0f
                    }
                }
            }
        }

        for (yaw in 0 until 360 step yawStep) evaluate(yaw)
        // Distinct placements only, best few, then judged by what each leaves unexplained.
        val distinct = ArrayList<Peak>()
        for (p in peaks.sortedByDescending { it.score }) {
            if (distinct.none { !isRival(it, p) }) distinct += p
            if (distinct.size >= MAX_CANDIDATES) break
        }
        val hostRaster = Array(LAYERS) { FloatArray(GRID * GRID) }
        for (p in b) {
            val i = index(p.x, p.z) ?: continue
            val layer = hostRaster[layerOf(p.y)]
            layer[i] = maxOf(layer[i], weight(p.kind))
        }
        // Refine independent poses, not only the winner. Measure coverage on the smaller
        // scan so a dense patch of the larger one cannot inflate it by repeated matches.
        val nearest = Nearest(a, 0.20f)
        val reverse = if (a.size < b.size) Nearest(b, 0.20f) else null
        data class Fit(val pose: Placement, val overlap: Float, val rms: Float, val score: Float)
        val fits = distinct.map { peak ->
            val start = Placement(peak.yaw.toFloat(), Vec3(-peak.row * CELL, 0f, -peak.col * CELL))
            val pose = refinePoints(nearest, b, start)
            val explained = if (reverse == null) explain(nearest, b, pose)
                else explain(reverse, a, pose.inverse())
            val overlap = explained.count.toFloat() / minOf(a.size, b.size)
            val score = rescore(pose, a, hostRaster).coerceAtLeast(0f) * overlap
            Fit(pose, overlap, explained.rms, score)
        }.sortedByDescending { it.score }
        val top = fits.firstOrNull() ?: return null
        val rival = fits.drop(1).firstOrNull {
            val angle = abs(top.pose.yaw - it.pose.yaw)
            minOf(angle, 360f - angle) >= RIVAL_DEGREES ||
                (top.pose.origin - it.pose.origin).length() >= RIVAL_CELLS * CELL
        }
        val margin = when {
            top.score <= 0f -> 0f
            rival == null || rival.score <= 0f -> Float.MAX_VALUE
            else -> top.score / rival.score
        }
        return ScanAlignment(top.pose.origin, yawQuat(top.pose.yaw), top.overlap, margin, top.rms)
    }

    private fun Placement.inverse() = Placement(-yaw, yawQuat(-yaw).rotate(origin * -1f))

    /**
     * The coarse overlap only rewards coincidence, so a wall slid along itself scores almost as
     * well as the truth. A placement must also account for what the host saw inside the viewer's
     * own footprint: host structure with nothing from the viewer next to it counts against it.
     */
    private fun rescore(p: Placement, viewer: List<ScanPoint>, hostRaster: Array<FloatArray>): Float {
        // Undo the placement. viewer = R(yaw) * host + t, so host = R(-yaw) * (viewer - t).
        val radians = Math.toRadians(p.yaw.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        val tx = p.origin.x
        val tz = p.origin.z
        val viewerRaster = Array(LAYERS) { FloatArray(GRID * GRID) }
        var minRow = GRID
        var maxRow = -1
        var minCol = GRID
        var maxCol = -1
        for (q in viewer) {
            val dx = q.x - tx
            val dz = q.z - tz
            val x = dx * c - dz * s
            val z = dz * c + dx * s
            val i = index(x, z) ?: continue
            val layer = viewerRaster[layerOf(q.y - p.origin.y)]
            layer[i] = maxOf(layer[i], weight(q.kind))
            val row = i / GRID
            val col = i % GRID
            if (row < minRow) minRow = row
            if (row > maxRow) maxRow = row
            if (col < minCol) minCol = col
            if (col > maxCol) maxCol = col
        }
        if (maxRow < 0) return 0f
        var matched = 0f
        var missing = 0f
        for (k in 0 until LAYERS) {
            val v = viewerRaster[k]
            val h = hostRaster[k]
            for (i in v.indices) if (v[i] > 0f && h[i] > 0f) matched += minOf(v[i], h[i])
            for (row in minRow..maxRow) for (col in minCol..maxCol) {
                val i = row * GRID + col
                if (h[i] == 0f) continue
                var near = false
                for (dr in -1..1) for (dc in -1..1) {
                    val r = row + dr
                    val c2 = col + dc
                    if (r in 0 until GRID && c2 in 0 until GRID && v[r * GRID + c2] > 0f) near = true
                }
                if (!near) missing += h[i]
            }
        }
        return matched - missing * MISSING_COST
    }

    /** A rival is a different placement of the room: turned, or slid well away. */
    private fun isRival(p: Peak, top: Peak): Boolean {
        val turn = abs(p.yaw - top.yaw).let { minOf(it, 360 - it) }
        val slide = hypot(p.row - top.row, p.col - top.col)
        return turn >= RIVAL_DEGREES || slide >= RIVAL_CELLS
    }

    private fun hypot(x: Int, y: Int) = sqrt((x * x + y * y).toDouble()).toFloat()

    /**
     * Iterative closest points with four degrees of freedom. Both frames are gravity aligned, so
     * roll and pitch stay at zero and only yaw and translation are solved for.
     */
    private fun refinePoints(nearest: Nearest, b: List<ScanPoint>, start: Placement): Placement {
        var yaw = start.yaw
        var origin = start.origin
        val radii = floatArrayOf(0.30f, 0.25f, 0.20f, 0.16f, 0.14f, 0.12f, 0.10f, 0.09f, 0.08f, 0.08f)
        for (radius in radii) {
            val radians = Math.toRadians(yaw.toDouble())
            val c = cos(radians).toFloat()
            val s = sin(radians).toFloat()
            val pairs = ArrayList<DoubleArray>(b.size / 2)
            val distances = ArrayList<Float>(b.size / 2)
            for (p in b) {
                val x = p.x * c + p.z * s + origin.x
                val y = p.y + origin.y
                val z = p.z * c - p.x * s + origin.z
                val q = nearest.find(x, y, z, radius) ?: continue
                val dx = x - q.x
                val dy = y - q.y
                val dz = z - q.z
                pairs += doubleArrayOf(
                    p.x.toDouble(), p.y.toDouble(), p.z.toDouble(),
                    q.x.toDouble(), q.y.toDouble(), q.z.toDouble()
                )
                distances += sqrt(dx * dx + dy * dy + dz * dz)
            }
            if (pairs.size < MIN_PAIRS) break
            // Pairs further than the closer half by half again are a different surface.
            val sorted = distances.toFloatArray().also { it.sort() }
            val limit = maxOf(0.04f, sorted[sorted.size / 2] * 1.5f)
            var ux = 0.0; var uy = 0.0; var uz = 0.0
            var vx = 0.0; var vy = 0.0; var vz = 0.0
            var n = 0
            for ((i, pair) in pairs.withIndex()) {
                if (distances[i] > limit) continue
                ux += pair[0]; uy += pair[1]; uz += pair[2]
                vx += pair[3]; vy += pair[4]; vz += pair[5]
                n++
            }
            if (n < MIN_PAIRS) break
            ux /= n; uy /= n; uz /= n
            vx /= n; vy /= n; vz /= n
            var s1 = 0.0
            var s2 = 0.0
            for ((i, pair) in pairs.withIndex()) {
                if (distances[i] > limit) continue
                val px = pair[0] - ux
                val pz = pair[2] - uz
                val qx = pair[3] - vx
                val qz = pair[5] - vz
                s1 += qx * px + qz * pz
                s2 += qx * pz - qz * px
            }
            yaw = Math.toDegrees(atan2(s2, s1)).toFloat()
            val rc = cos(Math.toRadians(yaw.toDouble())).toFloat()
            val rs = sin(Math.toRadians(yaw.toDouble())).toFloat()
            origin = Vec3((vx - (ux * rc + uz * rs)).toFloat(), (vy - uy).toFloat(), (vz - (uz * rc - ux * rs)).toFloat())
        }
        return Placement(yaw, origin)
    }

    private class Explained(val count: Int, val rms: Float)

    /** How many viewer points the host scan accounts for at this placement, and how closely. */
    private fun explain(nearest: Nearest, b: List<ScanPoint>, placement: Placement): Explained {
        val radians = Math.toRadians(placement.yaw.toDouble())
        val c = cos(radians).toFloat()
        val s = sin(radians).toFloat()
        var count = 0
        var square = 0.0
        for (p in b) {
            val x = p.x * c + p.z * s + placement.origin.x
            val y = p.y + placement.origin.y
            val z = p.z * c - p.x * s + placement.origin.z
            val q = nearest.find(x, y, z, INLIER_METERS) ?: continue
            count++
            square += ((x - q.x) * (x - q.x) + (y - q.y) * (y - q.y) + (z - q.z) * (z - q.z)).toDouble()
        }
        return Explained(count, if (count == 0) Float.MAX_VALUE else sqrt(square / count).toFloat())
    }

    /** Points bucketed in cubes, for nearest-neighbour lookups within a small radius. */
    private class Nearest(points: List<ScanPoint>, private val cube: Float) {
        // Primitive bucket chains avoid boxing millions of lookup keys per registration.
        private val mask = Integer.highestOneBit(points.size * 4) - 1
        private val heads = IntArray(mask + 1) { -1 }
        private val next = IntArray(points.size)
        private val data = points.toTypedArray()
        private fun cell(x: Float) = floor(x / cube).toInt()
        private fun bucket(x: Int, y: Int, z: Int) =
            ((x * 73856093) xor (y * 19349663) xor (z * 83492791)) and mask

        init {
            for ((i, p) in points.withIndex()) {
                val h = bucket(cell(p.x), cell(p.y), cell(p.z))
                next[i] = heads[h]
                heads[h] = i
            }
        }

        fun find(x: Float, y: Float, z: Float, radius: Float): ScanPoint? {
            var best: ScanPoint? = null
            var bestDistance = radius * radius
            for (ix in cell(x-radius)..cell(x+radius))
                for (iy in cell(y-radius)..cell(y+radius))
                    for (iz in cell(z-radius)..cell(z+radius)) {
                        var i = heads[bucket(ix, iy, iz)]
                        while (i >= 0) {
                            val q = data[i]
                            i = next[i]
                            val ex = q.x - x
                            val ey = q.y - y
                            val ez = q.z - z
                            val d = ex * ex + ey * ey + ez * ez
                            if (d <= bestDistance) {
                                bestDistance = d
                                best = q
                            }
                        }
                    }
            return best
        }
    }
}

/** In-place radix-2 Fourier transform of a square power-of-two raster, rows then columns. */
private class Fft2D(private val n: Int) {
    private val levels = Integer.numberOfTrailingZeros(n)
    private val cosTable = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sinTable = FloatArray(n / 2) { sin(2.0 * PI * it / n).toFloat() }
    private val line = FloatArray(n)
    private val lineIm = FloatArray(n)

    fun transform(re: FloatArray, im: FloatArray, inverse: Boolean = false) {
        for (r in 0 until n) {
            val offset = r * n
            System.arraycopy(re, offset, line, 0, n)
            System.arraycopy(im, offset, lineIm, 0, n)
            fft1(line, lineIm, inverse)
            System.arraycopy(line, 0, re, offset, n)
            System.arraycopy(lineIm, 0, im, offset, n)
        }
        for (c in 0 until n) {
            for (r in 0 until n) {
                line[r] = re[r * n + c]
                lineIm[r] = im[r * n + c]
            }
            fft1(line, lineIm, inverse)
            for (r in 0 until n) {
                re[r * n + c] = line[r]
                im[r * n + c] = lineIm[r]
            }
        }
        if (inverse) {
            val scale = 1f / (n * n)
            for (i in re.indices) {
                re[i] *= scale
                im[i] *= scale
            }
        }
    }

    private fun fft1(re: FloatArray, im: FloatArray, inverse: Boolean) {
        for (i in 0 until n) {
            val j = Integer.reverse(i) ushr (32 - levels)
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val l = j + half
                    val c = cosTable[k]
                    val s = if (inverse) -sinTable[k] else sinTable[k]
                    val tre = re[l] * c + im[l] * s
                    val tim = -re[l] * s + im[l] * c
                    re[l] = re[j] - tre
                    im[l] = im[j] - tim
                    re[j] += tre
                    im[j] += tim
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}
