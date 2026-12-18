package com.picosharedscreen.spatialsync.platform

import android.content.Context
import android.util.Log
import android.os.SystemClock
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.ScanCloud
import com.picosharedscreen.spatialsync.sync.ScanPoint
import com.picosharedscreen.spatialsync.sync.Vec3
import com.picosharedscreen.spatialsync.sync.toQuat4
import com.picosharedscreen.spatialsync.sync.toVec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the headset's current spatial mesh anchors and turns them into a room cloud on demand.
 * Collection stays non-blocking, as the SDK requires: anchors are only stored, never processed here.
 */
class MeshScanSource {
    private val anchors = ConcurrentHashMap<UUID, MeshAnchor>()
    private var job: Job? = null
    private var subscription: Cancellable? = null

    val anchorCount: Int get() = anchors.size
    val rawVertexCount: Int get() = anchors.values.sumOf { it.vertices.size }

    var snapshotId = 0L
        private set

    fun start(scope: CoroutineScope, snapshotPeriodMs: Long = 1500L, onReset: () -> Unit = {}) {
        if (job != null) return
        // The callback handle is cancelled explicitly: awaiting the Flow's collector can hang.
        subscription = runCatching {
            MeshTrackingManager.subscribeAnchorUpdate { update ->
                val anchor = update.anchor
                if (update.event == AnchorUpdate.Event.REMOVED) anchors.remove(anchor.anchorUUID)
                else anchors[anchor.anchorUUID] = anchor
            }
        }.onFailure { Log.i(SYNC_TAG, "MESH_TRACKING_SUBSCRIBE_FAILED ${it.message}") }.getOrNull()
        runCatching { MeshTrackingManager.start() }
            .onFailure { Log.i(SYNC_TAG, "MESH_TRACKING_START_FAILED ${it.message}") }
        Log.i(SYNC_TAG, "MESH_TRACKING_STARTED state=${MeshTrackingManager.state}")
        job = scope.launch {
            var lastLive = 0L
            fun invalidate() {
                anchors.clear()
                snapshotId = 0L
                if (lastLive != 0L) {
                    lastLive = 0L
                    onReset()
                    Log.i(SYNC_TAG, "MESH_TRACKING_RESET")
                }
            }
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                if (lastLive != 0L && now - lastLive > 8000L) invalidate()
                // A panel taking focus pauses the Stage, and with it tracking: bring it back.
                if (MeshTrackingManager.state != TrackingState.RUNNING) {
                    invalidate()
                    runCatching { MeshTrackingManager.start() }
                }
                // Require a current SDK snapshot after a reset, even if point counts did not change.
                val snapshot = runCatching { MeshTrackingManager.loadAllAnchors() }.getOrNull()
                if (!isActive) break
                if (snapshot != null && MeshTrackingManager.state == TrackingState.RUNNING) {
                    if (snapshot.isEmpty()) invalidate()
                    else {
                        val live = snapshot.mapTo(HashSet()) { it.anchorUUID }
                        anchors.keys.retainAll(live)
                        for (anchor in snapshot) anchors[anchor.anchorUUID] = anchor
                        lastLive = SystemClock.elapsedRealtime()
                        snapshotId++
                    }
                }
                delay(snapshotPeriodMs)
            }
        }
    }

    suspend fun stop() {
        job?.cancel()
        job = null
        subscription?.cancel()
        subscription = null
        runCatching { MeshTrackingManager.stop() }
        anchors.clear()
        Log.i(SYNC_TAG, "MESH_TRACKING_STOPPED state=${MeshTrackingManager.state}")
    }

    /** Mesh vertices in the Stage frame. Heavy for large meshes: call off the main thread. */
    fun vertices(): List<ScanPoint> {
        val out = ArrayList<ScanPoint>()
        for (anchor in anchors.values) {
            val origin = anchor.transform.position.toVec3()
            val rotation = anchor.transform.quaternion.toQuat4()
            val vertices = anchor.vertices
            val semantics = anchor.semantics
            val perVertex = semantics.size == vertices.size
            for (i in vertices.indices) {
                val v = vertices[i]
                val world = origin + rotation.rotate(Vec3(v.x, v.y, v.z))
                out += ScanPoint(world.x, world.y, world.z, if (perVertex) semantics[i].ordinal.toByte() else ScanCloud.KIND_UNKNOWN.toByte())
            }
        }
        return out
    }

    fun cloud(): ScanCloud = ScanCloud.voxel(vertices())
}

/** Debug builds only: measures what the spatial mesh looks like on this device and dumps the cloud. */
object MeshScanProbe {
    /** [scope] must outlive this call's own block: the source's snapshot loop runs in it until stopped. */
    suspend fun run(context: Context, seconds: Int, scope: CoroutineScope) {
        val source = MeshScanSource()
        val cloud: ScanCloud
        try {
            source.start(scope)
            var second = 0
            while (second < seconds) {
                delay(1000L)
                second++
                if (second % 5 == 0 || second == seconds) log(source, "t=${second}s")
            }
            cloud = withContext(Dispatchers.Default) { source.cloud() }
        } finally {
            source.stop()
        }
        val file = context.getExternalFilesDir(null)?.let { File(it, "mesh-probe.bin") }
        file?.writeBytes(cloud.encode())
        val histogram = cloud.histogram()
        Log.i(
            SYNC_TAG,
            "MESH_PROBE_FILE path=${file?.absolutePath} bytes=${file?.length()} voxels=${cloud.points.size} " +
                "classes=" + histogram.indices.filter { histogram[it] > 0 }
                    .joinToString(",") { "${ScanCloud.KIND_NAMES[it]}:${histogram[it]}" }
        )
    }

    private suspend fun log(source: MeshScanSource, at: String) {
        val cloud = withContext(Dispatchers.Default) { source.cloud() }
        val b = cloud.bounds
        val histogram = cloud.histogram()
        Log.i(
            SYNC_TAG,
            "MESH_PROBE $at anchors=${source.anchorCount} rawVertices=${source.rawVertexCount} " +
                "voxels=${cloud.points.size} " +
                "bbox=x[${"%.2f".format(b[0])},${"%.2f".format(b[3])}] y[${"%.2f".format(b[1])},${"%.2f".format(b[4])}] " +
                "z[${"%.2f".format(b[2])},${"%.2f".format(b[5])}] " +
                "classes=" + histogram.indices.filter { histogram[it] > 0 }
                    .joinToString(",") { "${ScanCloud.KIND_NAMES[it]}:${histogram[it]}" }
        )
    }
}
