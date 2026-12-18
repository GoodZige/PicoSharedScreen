package com.picosharedscreen.spatialsync.sync

import kotlin.math.floor
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One occupied voxel of the room: the mean of the mesh vertices inside it and their dominant class. */
data class ScanPoint(val x: Float, val y: Float, val z: Float, val kind: Byte)

/**
 * Room geometry one headset has seen, in that headset's own Stage frame. It is what two headsets
 * exchange to find the transform between their frames; nothing in it refers to a shared origin.
 */
class ScanCloud(val points: List<ScanPoint>) {
    /** minX, minY, minZ, maxX, maxY, maxZ. */
    val bounds: FloatArray by lazy {
        if (points.isEmpty()) FloatArray(6)
        else floatArrayOf(
            points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z },
            points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z }
        )
    }

    fun encode(): ByteArray {
        val out = ByteBuffer.allocate(HEADER.size + 4 + points.size * POINT_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        out.put(HEADER)
        out.putInt(points.size)
        for (p in points) {
            out.putFloat(p.x).putFloat(p.y).putFloat(p.z).put(p.kind)
        }
        return out.array()
    }

    fun histogram(): IntArray {
        val counts = IntArray(KIND_COUNT)
        for (p in points) counts[p.kind.toInt().coerceIn(0, KIND_COUNT - 1)]++
        return counts
    }

    companion object {
        /** Voxel edge. At 10 cm a typical living room is a few thousand points, about 100 KB. */
        const val VOXEL_METERS = 0.10f

        /** Mirrors the order of the SDK's SemanticLabelType enum. Kinds travel as that ordinal. */
        val KIND_NAMES = listOf(
            "UNKNOWN", "FLOOR", "CEILING", "WALL", "DOOR", "WINDOW", "OPENING", "TABLE", "SOFA", "CHAIR",
            "HUMAN", "BEAM", "COLUMN", "CURTAIN", "CABINET", "BED", "PLANT", "SCREEN", "VIRTUAL_WALL",
            "REFRIGERATOR", "WASHING_MACHINE", "AIR_CONDITIONER", "LAMP", "WALL_ART", "STAIRWAY"
        )
        const val KIND_COUNT = 25
        const val KIND_UNKNOWN = 0
        const val KIND_FLOOR = 1
        const val KIND_CEILING = 2
        const val KIND_WALL = 3
        const val KIND_DOOR = 4
        const val KIND_WINDOW = 5
        const val KIND_TABLE = 7
        const val KIND_SOFA = 8
        const val KIND_CABINET = 14
        const val KIND_HUMAN = 10

        private val HEADER = byteArrayOf('P'.code.toByte(), 'S'.code.toByte(), 'C'.code.toByte(), 1)
        private const val POINT_BYTES = 13
        private const val GRID_HALF = 512
        private val EMPTY_CLOUD = ScanCloud(emptyList())

        fun empty(): ScanCloud = EMPTY_CLOUD

        /** Collapse raw vertices onto a voxel grid: one mean point per voxel, sorted for stable encoding. */
        fun voxel(points: List<ScanPoint>): ScanCloud {
            if (points.isEmpty()) return EMPTY_CLOUD
            class Cell { var sx = 0.0; var sy = 0.0; var sz = 0.0; var n = 0; val kinds = IntArray(KIND_COUNT) }
            val cells = HashMap<Long, Cell>(points.size / 2)
            for (p in points) {
                if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) continue
                val key = cellKey(p.x, p.y, p.z)
                val cell = cells.getOrPut(key) { Cell() }
                cell.sx += p.x.toDouble(); cell.sy += p.y.toDouble(); cell.sz += p.z.toDouble(); cell.n++
                cell.kinds[p.kind.toInt().coerceIn(0, KIND_COUNT - 1)]++
            }
            val out = ArrayList<ScanPoint>(cells.size)
            for (cell in cells.values) {
                var kind = 0
                for (k in 1 until KIND_COUNT) if (cell.kinds[k] > cell.kinds[kind]) kind = k
                val n = cell.n.toDouble()
                out += ScanPoint((cell.sx / n).toFloat(), (cell.sy / n).toFloat(), (cell.sz / n).toFloat(), kind.toByte())
            }
            out.sortWith(compareBy({ it.z }, { it.x }, { it.y }))
            return ScanCloud(out)
        }

        private fun cellKey(x: Float, y: Float, z: Float): Long {
            val ix = floor(x / VOXEL_METERS).toInt() + GRID_HALF
            val iy = floor(y / VOXEL_METERS).toInt() + GRID_HALF
            val iz = floor(z / VOXEL_METERS).toInt() + GRID_HALF
            return (ix.toLong() shl 42) or (iy.toLong() shl 21) or iz.toLong()
        }

        fun decode(bytes: ByteArray): ScanCloud? {
            if (bytes.size < HEADER.size + 4) return null
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(HEADER.size).also { buffer.get(it) }
            if (!magic.contentEquals(HEADER)) return null
            val count = buffer.int
            if (count < 0 || buffer.remaining().toLong() != count.toLong() * POINT_BYTES) return null
            val out = ArrayList<ScanPoint>(count)
            repeat(count) {
                val x = buffer.float; val y = buffer.float; val z = buffer.float
                val kind = buffer.get()
                if (x.isFinite() && y.isFinite() && z.isFinite()) out += ScanPoint(x, y, z, kind)
            }
            return if (out.isEmpty()) EMPTY_CLOUD else ScanCloud(out)
        }
    }
}
