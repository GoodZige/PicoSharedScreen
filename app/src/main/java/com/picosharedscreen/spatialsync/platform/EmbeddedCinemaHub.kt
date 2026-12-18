package com.picosharedscreen.spatialsync.platform

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.picosharedscreen.spatialsync.R
import com.picosharedscreen.spatialsync.sync.DEFAULT_EMBEDDED_HUB_PORT
import com.picosharedscreen.spatialsync.sync.ScanCloud
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import com.picosharedscreen.spatialsync.sync.saveMediaUpload
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Built-in Zero-Config Living Room Cinema Server running directly inside Host A's PICO headset.
 *
 * Eliminates the need for an external PC/Python server in real consumer living rooms:
 *   - Serves full HTTP/1.1 206 Partial Content byte-Range streaming directly from Android SAF Uris
 *     (multi-GB 4K movies stream to Partner B instantaneously with ZERO upload delay & ZERO temp copy!)
 *   - Shares exact wire protocol parity with `Tools/spatial_window_hub.py` (anchor, window,
 *     media_sync, media_control, presence, reaction, media_library, frame, cast_source, cast_frame, scan)
 *   - Serves a PICO OS 6 frosted-glass Phone/PC Companion Web UI (`/` & `/cast`) so family members
 *     can push local movies or video URLs straight from their phone/laptop onto the living room wall!
 */
object EmbeddedCinemaHub {
    private const val MAX_JSON_BYTES = 32 * 1024
    private const val MAX_FRAME_BYTES = 3 * 1024 * 1024
    private const val MAX_SCAN_BYTES = 2 * 1024 * 1024
    private const val MAX_UPLOAD_MEDIA_BYTES = 2L * 1024L * 1024L * 1024L // 2GB via phone/PC push
    private const val PEER_STALE_MS = 14_000L
    private const val FRAME_STALE_MS = 120_000L
    private const val CAST_STREAMING_MS = 6_000L

    private sealed class MediaBacking {
        data class DirectUri(val uri: Uri, val sizeBytes: Long) : MediaBacking()
        data class RawRes(val resId: Int, val sizeBytes: Long) : MediaBacking()
        data class CacheFile(val file: File, val sizeBytes: Long) : MediaBacking()
    }

    private data class HostedMediaEntry(
        val mediaId: String,
        val name: String,
        val mime: String,
        val sizeBytes: Long,
        val mediaPath: String,
        val backing: MediaBacking,
        val addedAtMs: Long = System.currentTimeMillis()
    )

    private data class PeerRecord(
        val deviceId: String,
        val name: String,
        val role: String,
        val aligned: Boolean,
        val viewMode: String,
        val audioMode: String,
        val ready: Boolean,
        val updatedMonoMs: Long
    )

    private class RoomState(val roomId: String) {
        var showingId = ""
        var roomCode: String = SyncState.roomCode
        var roomName: String = SyncState.roomName
        var hostName: String = SyncState.deviceDisplayName
        var anchor: JSONObject? = null
        var window: JSONObject? = null
        var windowRevision: Long = 0L
        var hostLastSeenMonoMs: Long = 0L

        // The host's room scan, as its spatial mesh saw it, for peers that register the room themselves.
        var scanBytes: ByteArray? = null
        var scanRevision: Long = 0L
        var scanScope = ""
        var scanDeadline = 0L

        fun clearScan() {
            scanBytes = null
            scanRevision = 0L
            scanScope = ""
            scanDeadline = 0L
        }

        fun expireScan(now: Long) {
            if (scanScope.isNotEmpty() && now >= scanDeadline) clearScan()
        }

        fun updateScanScope(w: JSONObject, now: Long) {
            expireScan(now)
            val epoch = w.optString("scanEpoch").takeIf {
                w.optBoolean("open") && w.has("stagePose") && it.isNotBlank()
            }
            if (epoch == null || epoch != window?.optString("scanEpoch")) clearScan()
            if (epoch != null) {
                if (scanScope.isEmpty()) scanScope = "$showingId.${UUID.randomUUID()}"
                scanDeadline = now + PEER_STALE_MS
            }
        }

        var mediaSync: JSONObject? = null
        var mediaSyncSeq: Long = 0L

        val controlEvents = ArrayList<JSONObject>()
        var controlSeq: Long = 0L

        val reactionEvents = ArrayList<JSONObject>()
        var reactionSeq: Long = 0L

        val peers = LinkedHashMap<String, PeerRecord>()
        val mediaMap = LinkedHashMap<String, HostedMediaEntry>()

        // Secondary route buffers (Desktop Cast / Web / PDF)
        var frameBytes: ByteArray? = null
        var frameSeq: Long = 0L
        var frameWidth: Int = 0
        var frameHeight: Int = 0
        var frameMonoMs: Long = 0L
        var frameSource: String = ""

        var castActive: Boolean = false
        var castSender: String = ""
        var castLabel: String = ""
        var castFps: Double = 0.0
        var castBytes: ByteArray? = null
        var castSeq: Long = 0L
        var castWidth: Int = 0
        var castHeight: Int = 0
        var castMonoMs: Long = 0L
        var castSource: String = ""
    }

    private val running = AtomicBoolean(false)
    private var appContext: Context? = null
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val workerPool = Executors.newCachedThreadPool()
    private val lock = Any()
    private val rooms = ConcurrentHashMap<String, RoomState>()
    @Volatile
    private var boundPort: Int = DEFAULT_EMBEDDED_HUB_PORT

    fun isRunning(): Boolean = running.get()
    fun currentPort(): Int = boundPort

    fun ensureStarted(context: Context, preferredPort: Int = DEFAULT_EMBEDDED_HUB_PORT): Int {
        appContext = context.applicationContext
        if (running.get() && serverSocket?.isClosed == false) {
            return boundPort
        }
        synchronized(lock) {
            if (running.get() && serverSocket?.isClosed == false) return boundPort
            val sock = tryBind(preferredPort) ?: tryBind(0) ?: return -1
            serverSocket = sock
            boundPort = sock.localPort
            running.set(true)
            SyncState.embeddedHubRunning = true
            SyncState.embeddedHubPort = boundPort

            // Pre-register bundled offline cinema demo into current room library
            registerRawDemoMedia(context.applicationContext, SyncState.roomId)

            sock.soTimeout = 2000
            acceptThread = Thread({
                Log.i(SYNC_TAG, "EMBEDDED_HUB_LISTENING port=$boundPort ip=${LanCinemaDiscovery.detectLocalLanIpv4()}")
                var lastSweep = 0L
                while (running.get() && !sock.isClosed) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastSweep >= 2000L) {
                        synchronized(lock) { rooms.values.forEach { it.expireScan(now) } }
                        lastSweep = now
                    }
                    try {
                        val client = sock.accept()
                        client.soTimeout = 15_000
                        workerPool.execute { handleClient(client) }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Also expire abandoned scans when the last peer disappears.
                    } catch (t: Throwable) {
                        if (running.get()) {
                            Log.w(SYNC_TAG, "EMBEDDED_HUB_ACCEPT_WARN ${t.message}")
                        }
                    }
                }
            }, "EmbeddedCinemaHubAccept").apply {
                isDaemon = true
                start()
            }
            return boundPort
        }
    }

    fun stop(): Unit = synchronized(lock) {
        if (!running.getAndSet(false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread?.interrupt()
        acceptThread = null
        val cached = rooms.values.flatMap { room ->
            room.mediaMap.values.mapNotNull { (it.backing as? MediaBacking.CacheFile)?.file }
        }
        rooms.clear()
        workerPool.execute { cached.forEach { it.delete() } }
        SyncState.embeddedHubRunning = false
        Log.i(SYNC_TAG, "EMBEDDED_HUB_STOPPED")
    }

    /**
     * Zero-copy local movie hosting: Partner B streams straight from Host A's Android SAF Uri
     * via HTTP 206 Partial Content Range requests — supports 4K multi-GB movies with 0s wait!
     */
    fun registerLocalUriMedia(
        context: Context,
        roomId: String,
        uri: Uri,
        displayName: String,
        mime: String
    ): Pair<String, String>? {
        val len = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
        if (len <= 0L) return null
        val mediaId = "local-${UUID.randomUUID().toString().take(10)}"
        val path = "/room/$roomId/media/$mediaId"
        val entry = HostedMediaEntry(
            mediaId = mediaId,
            name = displayName.take(96),
            mime = mime.ifBlank { "video/mp4" },
            sizeBytes = len,
            mediaPath = path,
            backing = MediaBacking.DirectUri(uri, len)
        )
        synchronized(lock) {
            val b = bucketLocked(roomId)
            trimMediaMapLocked(b)
            b.mediaMap[mediaId] = entry
        }
        Log.i(SYNC_TAG, "EMBEDDED_MEDIA_DIRECT_URI id=$mediaId bytes=$len name=$displayName")
        return mediaId to path
    }

    fun registerRawDemoMedia(context: Context, roomId: String): Pair<String, String> {
        val mediaId = "bundled-cinema-demo"
        val path = "/room/$roomId/media/$mediaId"
        val size = runCatching {
            context.resources.openRawResourceFd(R.raw.cinema_demo).use { it.length }
        }.getOrDefault(0L)
        if (size > 0L) {
            val entry = HostedMediaEntry(
                mediaId = mediaId,
                name = "客厅影院 · 声画同步样片 (720p)",
                mime = "video/mp4",
                sizeBytes = size,
                mediaPath = path,
                backing = MediaBacking.RawRes(R.raw.cinema_demo, size)
            )
            synchronized(lock) {
                val b = bucketLocked(roomId)
                b.mediaMap[mediaId] = entry
            }
        }
        return mediaId to path
    }

    private fun tryBind(port: Int): ServerSocket? = try {
        ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress("0.0.0.0", port))
        }
    } catch (t: Throwable) {
        Log.w(SYNC_TAG, "EMBEDDED_HUB_BIND_FAIL port=$port err=${t.message}")
        null
    }

    private fun bucketLocked(roomId: String): RoomState {
        return rooms.getOrPut(roomId) { RoomState(roomId) }
    }

    private fun trimMediaMapLocked(b: RoomState) {
        while (b.mediaMap.size >= 8) {
            val victimKey = b.mediaMap.keys.firstOrNull { it != "bundled-cinema-demo" } ?: break
            val old = b.mediaMap.remove(victimKey)
            if (old?.backing is MediaBacking.CacheFile) {
                runCatching { old.backing.file.delete() }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            try {
                val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                val output = sock.getOutputStream()
                val reqLine = readAsciiLine(input) ?: return
                val parts = reqLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val rawTarget = parts[1]

                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readAsciiLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val k = line.substring(0, colon).trim().lowercase()
                        val v = line.substring(colon + 1).trim()
                        headers[k] = v
                    }
                }

                if (method == "OPTIONS") {
                    sendEmpty(output, 204, "No Content")
                    return
                }

                val qIdx = rawTarget.indexOf('?')
                val pathOnly = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
                val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
                val query = parseQuery(queryStr)
                val segs = pathOnly.split('/').filter { it.isNotEmpty() }

                when {
                    segs.firstOrNull() == "room" && segs.getOrNull(1) != SyncState.roomId ->
                        sendJson(output, 404, errJson("inactive room"))
                    method == "GET" && (segs.isEmpty() || segs == listOf("cast") || segs == listOf("index.html")) -> {
                        sendHtml(output, buildCompanionWebHtml())
                    }
                    method == "GET" && segs == listOf("health") -> {
                        sendJson(output, 200, buildHealthJson())
                    }
                    method == "GET" && segs == listOf("rooms") -> {
                        sendJson(output, 200, buildRoomsJson())
                    }
                    (method == "GET" || method == "HEAD") && segs.size == 4 && segs[0] == "room" && segs[2] == "media" -> {
                        serveMedia(output, segs[1], segs[3], headers["range"], headOnly = (method == "HEAD"))
                    }
                    segs.size == 3 && segs[0] == "room" -> {
                        handleRoomEndpoint(method, segs[1], segs[2], query, headers, input, output)
                    }
                    else -> sendJson(output, 404, JSONObject().put("ok", false).put("error", "not found"))
                }
            } catch (_: Throwable) {
                // BrokenPipe / SocketTimeout from media range seek cancels are normal
            }
        }
    }

    private fun handleRoomEndpoint(
        method: String,
        roomId: String,
        resource: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        input: InputStream,
        output: OutputStream
    ) {
        val monoNow = SystemClock.elapsedRealtime()
        when (resource) {
            "anchor" -> if (method == "GET") {
                val anchor = synchronized(lock) { rooms[roomId]?.anchor?.let { JSONObject(it.toString()) } }
                sendJson(output, 200, JSONObject().put("ok", true).put("anchor", anchor ?: JSONObject.NULL))
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                synchronized(lock) {
                    val b = bucketLocked(roomId)
                    body.put("updatedAtMs", System.currentTimeMillis())
                    b.anchor = body
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("anchor", body))
            }

            "scan" -> if (method == "GET") {
                val bytes: ByteArray?
                val revision: Long
                synchronized(lock) {
                    val b = rooms[roomId]?.apply { expireScan(SystemClock.elapsedRealtime()) }
                    bytes = b?.takeIf { it.scanScope.isNotEmpty() && it.scanScope == headers["x-scan-scope"] }?.scanBytes
                    revision = b?.scanRevision ?: 0L
                }
                if (bytes == null || revision <= 0L) sendJson(output, 404, errJson("no scan"))
                else sendBinary(output, 200, "application/octet-stream", bytes, mapOf(
                    "Cache-Control" to "no-store",
                    "X-Scan-Revision" to revision.toString()
                ))
            } else if (method == "POST") {
                val raw = readFixedBody(input, headers, MAX_SCAN_BYTES) ?: return sendJson(output, 400, errJson("invalid scan"))
                val cloud = ScanCloud.decode(raw)
                if (cloud == null || cloud.points.isEmpty()) return sendJson(output, 400, errJson("invalid scan"))
                val revision = synchronized(lock) {
                    val b = rooms[roomId] ?: return@synchronized null
                    b.expireScan(SystemClock.elapsedRealtime())
                    if (b.scanScope.isEmpty() || b.scanScope != headers["x-scan-scope"]) return@synchronized null
                    b.scanBytes = raw
                    ++b.scanRevision
                } ?: return sendJson(output, 400, errJson("inactive scan scope"))
                sendJson(output, 200, JSONObject().put("ok", true).put("scanRevision", revision).put("voxels", cloud.points.size))
            }

            "window" -> if (method == "GET") {
                val snap = synchronized(lock) { rooms[roomId]?.let { windowSnapshotLocked(it, monoNow) } }
                sendJson(output, 200, JSONObject().put("ok", true).put("window", snap ?: JSONObject.NULL))
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val snap = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    b.windowRevision += 1L
                    b.hostLastSeenMonoMs = monoNow
                    val open = body.optBoolean("open", false)
                    val w = JSONObject(body.toString()).apply {
                        put("revision", b.windowRevision)
                        put("updatedAtMs", System.currentTimeMillis())
                    }
                    if (open && b.window?.optBoolean("open") != true) {
                        b.showingId = UUID.randomUUID().toString()
                    }
                    b.updateScanScope(w, SystemClock.elapsedRealtime())
                    b.window = w
                    if (!open) {
                        b.frameBytes = null
                        b.frameMonoMs = 0L
                        b.mediaSync?.let { ms ->
                            ms.put("active", false)
                            ms.put("playing", false)
                            b.mediaSyncSeq += 1L
                            ms.put("syncSeq", b.mediaSyncSeq)
                            ms.put("publishedHubMs", monoNow)
                        }
                    } else if (w.optString("contentKind") == "NATIVE_VIDEO") {
                        b.frameBytes = null
                        b.frameMonoMs = 0L
                    } else if (w.optString("contentKind") == "DESKTOP_CAST" && b.castBytes != null) {
                        b.frameSeq += 1L
                        b.frameBytes = b.castBytes
                        b.frameWidth = b.castWidth
                        b.frameHeight = b.castHeight
                        b.frameMonoMs = b.castMonoMs
                        b.frameSource = b.castSource.ifBlank { "DesktopCast" }
                    }
                    windowSnapshotLocked(b, monoNow)
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("window", snap))
            }

            "media_sync" -> if (method == "GET") {
                val snap = synchronized(lock) { rooms[roomId]?.mediaSync?.let { JSONObject(it.toString()) } }
                sendJson(
                    output,
                    200,
                    JSONObject()
                        .put("ok", true)
                        .put("serverNowMs", monoNow)
                        .put("mediaSync", snap ?: JSONObject.NULL)
                )
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val saved = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    b.mediaSyncSeq += 1L
                    b.hostLastSeenMonoMs = monoNow
                    val obj = JSONObject(body.toString()).apply {
                        put("syncSeq", b.mediaSyncSeq)
                        put("publishedHubMs", monoNow)
                    }
                    b.mediaSync = obj
                    JSONObject(obj.toString())
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("serverNowMs", monoNow).put("mediaSync", saved))
            }

            "media_control" -> if (method == "GET") {
                val after = query["after"]?.toLongOrNull() ?: 0L
                val arr = JSONArray()
                var latestSeq = after
                synchronized(lock) {
                    val b = rooms[roomId]
                    if (b != null) {
                        latestSeq = b.controlSeq
                        for (ev in b.controlEvents) {
                            if (ev.optLong("seq", 0L) > after) arr.put(ev)
                        }
                    }
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("latestSeq", latestSeq).put("commands", arr))
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val saved = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    b.controlSeq += 1L
                    val ev = JSONObject(body.toString()).apply {
                        put("seq", b.controlSeq)
                        put("hubMs", monoNow)
                    }
                    b.controlEvents.add(ev)
                    while (b.controlEvents.size > 32) b.controlEvents.removeAt(0)
                    ev
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("command", saved))
            }

            "presence" -> if (method == "GET") {
                val resp = synchronized(lock) { presenceSnapshotLocked(bucketLocked(roomId), monoNow) }
                sendJson(output, 200, resp)
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val resp = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    val devId = body.optString("deviceId", "").ifBlank { "dev-${UUID.randomUUID().toString().take(6)}" }
                    val role = body.optString("role", "receiver")
                    val name = body.optString("name", if (role == "sender") "放映端" else "对方").take(32)
                    if (role == "sender") {
                        b.hostLastSeenMonoMs = monoNow
                        b.hostName = name
                        body.optString("roomCode", "").takeIf { it.isNotBlank() }?.let { b.roomCode = it }
                        body.optString("roomName", "").takeIf { it.isNotBlank() }?.let { b.roomName = it }
                    }
                    b.peers[devId] = PeerRecord(
                        deviceId = devId,
                        name = name,
                        role = role,
                        aligned = body.optBoolean("aligned", false),
                        viewMode = body.optString("viewMode", "ROOM_ALIGNED"),
                        audioMode = body.optString("audioMode", "BOTH_HEADPHONES"),
                        ready = body.optBoolean("ready", false),
                        updatedMonoMs = monoNow
                    )
                    presenceSnapshotLocked(b, monoNow)
                }
                sendJson(output, 200, resp)
            }

            "reaction" -> if (method == "GET") {
                val after = query["after"]?.toLongOrNull() ?: 0L
                val arr = JSONArray()
                var latestSeq = after
                synchronized(lock) {
                    val b = rooms[roomId]
                    if (b != null) {
                        latestSeq = b.reactionSeq
                        for (ev in b.reactionEvents) {
                            if (ev.optLong("seq", 0L) > after) arr.put(ev)
                        }
                    }
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("latestSeq", latestSeq).put("reactions", arr))
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val saved = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    b.reactionSeq += 1L
                    val ev = JSONObject().apply {
                        put("seq", b.reactionSeq)
                        put("senderName", body.optString("senderName", "影迷").take(24))
                        put("role", body.optString("role", "receiver"))
                        put("kind", body.optString("kind", "LOVE"))
                        put("text", body.optString("text", "好看").take(28))
                        put("hubMs", monoNow)
                    }
                    b.reactionEvents.add(ev)
                    while (b.reactionEvents.size > 24) b.reactionEvents.removeAt(0)
                    ev
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("reaction", saved))
            }

            "media_library" -> if (method == "GET") {
                val arr = JSONArray()
                synchronized(lock) {
                    val b = bucketLocked(roomId)
                    for (entry in b.mediaMap.values) {
                        arr.put(
                            JSONObject()
                                .put("mediaId", entry.mediaId)
                                .put("name", entry.name)
                                .put("mime", entry.mime)
                                .put("sizeBytes", entry.sizeBytes)
                                .put("mediaPath", entry.mediaPath)
                        )
                    }
                }
                sendJson(output, 200, JSONObject().put("ok", true).put("items", arr))
            }

            "media" -> if (method == "POST") {
                val contentLen = headers["content-length"]?.toLongOrNull() ?: -1L
                if (contentLen <= 0L || contentLen > MAX_UPLOAD_MEDIA_BYTES) {
                    sendJson(output, 400, errJson("invalid media length"))
                    return
                }
                val ctx = appContext ?: return sendJson(output, 500, errJson("no context"))
                val rawName = decodeUtf8(headers["x-media-name"]).ifBlank { "pushed_movie.mp4" }
                val mime = headers["x-media-mime"] ?: headers["content-type"] ?: "video/mp4"
                val autoPlay = headers["x-media-autoplay"] == "1" || headers["x-media-autoplay"] == "true"
                val mediaId = "push-${UUID.randomUUID().toString().take(10)}"
                val cacheDir = File(ctx.cacheDir, "cinema_media").apply { mkdirs() }
                val ext = rawName.substringAfterLast('.', "mp4").lowercase().take(5)
                val dest = File(cacheDir, "${roomId}_$mediaId.$ext")
                if (!saveMediaUpload(input, dest, contentLen)) {
                    return sendJson(output, 400, errJson("incomplete media upload"))
                }
                val written = contentLen
                val path = "/room/$roomId/media/$mediaId"
                synchronized(lock) {
                    if (!running.get() || roomId != SyncState.roomId) {
                        dest.delete()
                        return sendJson(output, 404, errJson("inactive room"))
                    }
                    val b = bucketLocked(roomId)
                    trimMediaMapLocked(b)
                    b.mediaMap[mediaId] = HostedMediaEntry(
                        mediaId = mediaId,
                        name = rawName.take(96),
                        mime = mime,
                        sizeBytes = written,
                        mediaPath = path,
                        backing = MediaBacking.CacheFile(dest, written)
                    )
                    if (autoPlay) {
                        b.controlSeq += 1L
                        b.controlEvents.add(
                            JSONObject()
                                .put("seq", b.controlSeq)
                                .put("action", "load_media")
                                .put("mediaId", mediaId)
                                .put("mediaPath", path)
                                .put("title", rawName.take(96))
                                .put("senderName", "手机/电脑推片")
                                .put("hubMs", monoNow)
                        )
                    }
                }
                Log.i(SYNC_TAG, "EMBEDDED_MEDIA_UPLOADED id=$mediaId bytes=$written autoPlay=$autoPlay name=$rawName")
                sendJson(
                    output,
                    200,
                    JSONObject()
                        .put("ok", true)
                        .put("mediaId", mediaId)
                        .put("mediaPath", path)
                        .put("sizeBytes", written)
                        .put("mime", mime)
                        .put("name", rawName)
                )
            }

            "cast_source" -> if (method == "GET") {
                val snap = synchronized(lock) { castSnapshotLocked(roomId, bucketLocked(roomId), monoNow) }
                sendJson(output, 200, snap)
            } else if (method == "POST") {
                val body = readJsonBody(input, headers) ?: return sendJson(output, 400, errJson("invalid json"))
                val snap = synchronized(lock) {
                    val b = bucketLocked(roomId)
                    val active = body.optBoolean("active", true)
                    b.castActive = active
                    if (body.has("senderName")) b.castSender = body.optString("senderName", "").take(48)
                    if (body.has("windowLabel")) b.castLabel = body.optString("windowLabel", "").take(80)
                    if (body.has("fps")) b.castFps = body.optDouble("fps", 0.0)
                    if (active) {
                        if (b.castMonoMs <= 0L) b.castMonoMs = monoNow
                    } else {
                        b.castBytes = null
                        b.castMonoMs = 0L
                        b.castFps = 0.0
                    }
                    castSnapshotLocked(roomId, b, monoNow)
                }
                sendJson(output, 200, snap)
            }

            "frame", "cast_frame" -> {
                val isCast = resource == "cast_frame"
                if (method == "POST") {
                    val raw = readFixedBody(input, headers, MAX_FRAME_BYTES)
                        ?: return sendJson(output, 400, errJson("invalid frame"))
                    if (raw.size < 4 || raw[0] != 0xFF.toByte() || raw[1] != 0xD8.toByte()) {
                        sendJson(output, 400, errJson("invalid jpeg"))
                        return
                    }
                    val w = headers["x-frame-width"]?.toIntOrNull() ?: 0
                    val h = headers["x-frame-height"]?.toIntOrNull() ?: 0
                    val src = decodeUtf8(headers["x-frame-source"]).ifBlank { if (isCast) "DesktopCast" else "isolated" }
                    val resp = synchronized(lock) {
                        val b = bucketLocked(roomId)
                        if (isCast) {
                            b.castActive = true
                            b.castSeq += 1L
                            b.castBytes = raw
                            b.castWidth = w
                            b.castHeight = h
                            b.castMonoMs = monoNow
                            b.castSource = src.take(48)
                            decodeUtf8(headers["x-cast-sender"]).takeIf { it.isNotBlank() }?.let { b.castSender = it.take(48) }
                            decodeUtf8(headers["x-cast-label"]).takeIf { it.isNotBlank() }?.let { b.castLabel = it.take(80) }
                            headers["x-cast-fps"]?.toDoubleOrNull()?.let { b.castFps = it }
                            var mirrored = false
                            if (b.window?.optBoolean("open", false) == true &&
                                b.window?.optString("contentKind") == "DESKTOP_CAST"
                            ) {
                                b.frameSeq += 1L
                                b.frameBytes = raw
                                b.frameWidth = w
                                b.frameHeight = h
                                b.frameMonoMs = monoNow
                                b.frameSource = b.castSource
                                mirrored = true
                            }
                            JSONObject()
                                .put("ok", true)
                                .put("seq", b.castSeq)
                                .put("bytes", raw.size)
                                .put("mirrored", mirrored)
                                .put("wallOpen", b.window?.optBoolean("open", false) == true)
                        } else {
                            if (b.window != null && (!b.window!!.optBoolean("open", false) || b.window!!.optString("contentKind") == "NATIVE_VIDEO")) {
                                JSONObject().put("ok", true).put("seq", 0).put("bytes", 0).put("ignored", true)
                            } else {
                                b.frameSeq += 1L
                                b.frameBytes = raw
                                b.frameWidth = w
                                b.frameHeight = h
                                b.frameMonoMs = monoNow
                                b.frameSource = src.take(48)
                                JSONObject().put("ok", true).put("seq", b.frameSeq).put("bytes", raw.size)
                            }
                        }
                    }
                    sendJson(output, 200, resp)
                } else if (method == "GET") {
                    val after = query["after"]?.toLongOrNull() ?: 0L
                    val result = synchronized(lock) {
                        val b = rooms[roomId] ?: return@synchronized null
                        val bytes = if (isCast) b.castBytes else b.frameBytes
                        val seq = if (isCast) b.castSeq else b.frameSeq
                        val ts = if (isCast) b.castMonoMs else b.frameMonoMs
                        if (bytes == null || ts <= 0L || (monoNow - ts) > FRAME_STALE_MS || (isCast && !b.castActive)) {
                            return@synchronized null
                        }
                        if (seq <= after) return@synchronized Triple("unchanged", seq, null)
                        Triple(
                            "ok",
                            seq,
                            arrayOf(
                                bytes,
                                if (isCast) b.castWidth else b.frameWidth,
                                if (isCast) b.castHeight else b.frameHeight,
                                (monoNow - ts).toInt(),
                                if (isCast) b.castSource else b.frameSource,
                                if (isCast) b.castSender else "",
                                if (isCast) b.castLabel else ""
                            )
                        )
                    }
                    when {
                        result == null -> sendEmpty(output, 204, "No Content")
                        result.first == "unchanged" -> sendEmpty(output, 304, "Not Modified", mapOf("X-Frame-Seq" to result.second.toString()))
                        else -> {
                            val arr = result.third!!
                            val bytes = arr[0] as ByteArray
                            val extra = LinkedHashMap<String, String>().apply {
                                put("X-Frame-Seq", result.second.toString())
                                put("X-Frame-Width", arr[1].toString())
                                put("X-Frame-Height", arr[2].toString())
                                put("X-Frame-Age-Ms", arr[3].toString())
                                put("X-Frame-Source", URLEncoder.encode(arr[4].toString(), "UTF-8"))
                                val sender = arr[5].toString()
                                val label = arr[6].toString()
                                if (sender.isNotBlank()) put("X-Cast-Sender", URLEncoder.encode(sender, "UTF-8"))
                                if (label.isNotBlank()) put("X-Cast-Label", URLEncoder.encode(label, "UTF-8"))
                            }
                            sendBinary(output, 200, "image/jpeg", bytes, extra)
                        }
                    }
                }
            }

            else -> sendJson(output, 404, errJson("unknown room resource"))
        }
    }

    private fun serveMedia(
        output: OutputStream,
        roomId: String,
        mediaId: String,
        rangeHdr: String?,
        headOnly: Boolean
    ) {
        val entry = synchronized(lock) { rooms[roomId]?.mediaMap?.get(mediaId) }
            ?: return sendJson(output, 404, errJson("media not found"))
        val totalSize = entry.sizeBytes
        if (totalSize <= 0L) return sendJson(output, 404, errJson("empty media"))

        var start = 0L
        var end = totalSize - 1L
        var status = 200
        if (!rangeHdr.isNullOrBlank()) {
            val match = Regex("bytes=(\\d*)-(\\d*)").find(rangeHdr.trim())
            if (match != null) {
                val sStr = match.groupValues[1]
                val eStr = match.groupValues[2]
                if (sStr.isNotEmpty()) {
                    start = sStr.toLongOrNull() ?: 0L
                    end = if (eStr.isNotEmpty()) (eStr.toLongOrNull() ?: (totalSize - 1L)) else (totalSize - 1L)
                } else if (eStr.isNotEmpty()) {
                    val suffix = eStr.toLongOrNull() ?: 0L
                    start = (totalSize - suffix).coerceAtLeast(0L)
                    end = totalSize - 1L
                }
                if (start >= totalSize || start > end) {
                    sendEmpty(output, 416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */$totalSize"))
                    return
                }
                end = end.coerceAtMost(totalSize - 1L)
                status = 206
            }
        }
        val length = (end - start + 1L).coerceAtLeast(0L)
        val hdr = StringBuilder()
        hdr.append(if (status == 206) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        hdr.append("Access-Control-Allow-Origin: *\r\n")
        hdr.append("Access-Control-Expose-Headers: Accept-Ranges, Content-Range, Content-Length\r\n")
        hdr.append("Content-Type: ${entry.mime}\r\n")
        hdr.append("Accept-Ranges: bytes\r\n")
        hdr.append("Content-Length: $length\r\n")
        if (status == 206) hdr.append("Content-Range: bytes $start-$end/$totalSize\r\n")
        hdr.append("Connection: close\r\n\r\n")
        output.write(hdr.toString().toByteArray(Charsets.US_ASCII))
        output.flush()
        if (headOnly || length == 0L) return

        val ctx = appContext ?: return
        val buf = ByteArray(128 * 1024)
        when (val backing = entry.backing) {
            is MediaBacking.DirectUri -> {
                ctx.contentResolver.openAssetFileDescriptor(backing.uri, "r")?.use { afd ->
                    FileInputStream(afd.fileDescriptor).use { fis ->
                        val baseOff = if (afd.startOffset > 0L) afd.startOffset else 0L
                        fis.channel.position(baseOff + start)
                        copyBounded(fis, output, length, buf)
                    }
                }
            }
            is MediaBacking.RawRes -> {
                ctx.resources.openRawResourceFd(backing.resId).use { afd ->
                    FileInputStream(afd.fileDescriptor).use { fis ->
                        fis.channel.position(afd.startOffset + start)
                        copyBounded(fis, output, length, buf)
                    }
                }
            }
            is MediaBacking.CacheFile -> {
                RandomAccessFile(backing.file, "r").use { raf ->
                    raf.seek(start)
                    var rem = length
                    while (rem > 0L) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        rem -= n
                    }
                    output.flush()
                }
            }
        }
    }

    private fun copyBounded(inp: InputStream, out: OutputStream, length: Long, buf: ByteArray) {
        var rem = length
        while (rem > 0L) {
            val n = inp.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (n <= 0) break
            out.write(buf, 0, n)
            rem -= n
        }
        out.flush()
    }

    private fun windowSnapshotLocked(b: RoomState, monoNow: Long): JSONObject {
        val w = b.window ?: return JSONObject()
        val snap = JSONObject(w.toString())
        val hostAgeMs = if (b.hostLastSeenMonoMs > 0L) (monoNow - b.hostLastSeenMonoMs) else 0L
        val hostAlive = b.hostLastSeenMonoMs == 0L || hostAgeMs <= PEER_STALE_MS
        if (!hostAlive && snap.optBoolean("open", false)) {
            snap.put("open", false)
            snap.put("hostExpired", true)
        }
        snap.put("hostAlive", hostAlive)
        b.expireScan(monoNow)
        snap.put("scanScope", b.scanScope)
        snap.put("scanRevision", b.scanRevision)
        val hasFrame = b.frameBytes != null && b.frameMonoMs > 0L && (monoNow - b.frameMonoMs) <= FRAME_STALE_MS
        snap.put("frameSeq", if (hasFrame) b.frameSeq else 0L)
        snap.put("frameAgeMs", if (hasFrame) (monoNow - b.frameMonoMs).toInt() else -1)
        snap.put("frameWidth", if (hasFrame) b.frameWidth else 0)
        snap.put("frameHeight", if (hasFrame) b.frameHeight else 0)
        snap.put("frameSource", if (hasFrame) b.frameSource else "")
        return snap
    }

    private fun presenceSnapshotLocked(b: RoomState, monoNow: Long): JSONObject {
        val it = b.peers.entries.iterator()
        while (it.hasNext()) {
            if (monoNow - it.next().value.updatedMonoMs > PEER_STALE_MS) it.remove()
        }
        val arr = JSONArray()
        var hostAlive = false
        for (p in b.peers.values) {
            if (p.role == "sender") hostAlive = true
            arr.put(
                JSONObject()
                    .put("deviceId", p.deviceId)
                    .put("name", p.name)
                    .put("role", p.role)
                    .put("aligned", p.aligned)
                    .put("viewMode", p.viewMode)
                    .put("audioMode", p.audioMode)
                    .put("ready", p.ready)
                    .put("ageMs", (monoNow - p.updatedMonoMs).toInt())
            )
        }
        if (!hostAlive && b.hostLastSeenMonoMs > 0L && (monoNow - b.hostLastSeenMonoMs) <= PEER_STALE_MS) {
            hostAlive = true
        }
        return JSONObject()
            .put("ok", true)
            .put("roomId", b.roomId)
            .put("roomCode", b.roomCode)
            .put("roomName", b.roomName)
            .put("hostName", b.hostName)
            .put("hostAlive", hostAlive)
            .put("participants", arr)
    }

    private fun castSnapshotLocked(roomId: String, b: RoomState, monoNow: Long): JSONObject {
        val ageMs = if (b.castMonoMs > 0L) (monoNow - b.castMonoMs).toInt() else -1
        val alive = b.castActive && b.castBytes != null && ageMs >= 0 && ageMs <= FRAME_STALE_MS
        val streaming = alive && ageMs <= CAST_STREAMING_MS
        val ip = LanCinemaDiscovery.detectLocalLanIpv4()
        val urls = JSONArray().put("http://$ip:$boundPort/cast")
        return JSONObject()
            .put("ok", true)
            .put("active", alive)
            .put("streaming", streaming)
            .put("senderName", if (alive) b.castSender else "")
            .put("windowLabel", if (alive) b.castLabel else "")
            .put("width", if (alive) b.castWidth else 0)
            .put("height", if (alive) b.castHeight else 0)
            .put("fps", if (streaming) b.castFps else 0.0)
            .put("seq", if (alive) b.castSeq else 0L)
            .put("ageMs", if (alive) ageMs else -1)
            .put("source", if (alive) b.castSource else "")
            .put("wallOpen", b.window?.optBoolean("open", false) == true)
            .put("castUrls", urls)
    }

    private fun buildHealthJson(): JSONObject {
        val ip = LanCinemaDiscovery.detectLocalLanIpv4()
        val roomsObj = JSONObject()
        synchronized(lock) {
            for ((id, b) in rooms) {
                roomsObj.put(
                    id,
                    JSONObject()
                        .put("roomCode", b.roomCode)
                        .put("roomName", b.roomName)
                        .put("hasAnchor", b.anchor != null)
                        .put("windowOpen", b.window?.optBoolean("open", false) == true)
                        .put("movieTitle", b.mediaSync?.optString("title", "") ?: "")
                )
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("service", "pico-living-cinema-hub")
            .put("hostIp", ip)
            .put("port", boundPort)
            .put("roomCode", SyncState.roomCode)
            .put("activeRoomId", SyncState.roomId)
            .put("lanUrls", JSONArray().put("http://$ip:$boundPort/"))
            .put("rooms", roomsObj)
    }

    private fun buildRoomsJson(): JSONObject {
        val ip = LanCinemaDiscovery.detectLocalLanIpv4()
        val arr = JSONArray()
        val monoNow = SystemClock.elapsedRealtime()
        synchronized(lock) {
            for ((id, b) in rooms) {
                if (b.hostLastSeenMonoMs == 0L || monoNow - b.hostLastSeenMonoMs > PEER_STALE_MS) continue
                val activePeers = b.peers.values.count { (monoNow - it.updatedMonoMs) <= PEER_STALE_MS }.coerceAtLeast(1)
                arr.put(
                    JSONObject()
                        .put("roomId", id)
                        .put("showingId", b.showingId)
                        .put("roomCode", b.roomCode)
                        .put("roomName", b.roomName)
                        .put("hostName", b.hostName)
                        .put("movieTitle", b.mediaSync?.optString("title", "").orEmpty().ifBlank { b.window?.optString("contentLabel").orEmpty() })
                        .put("hostIp", ip)
                        .put("port", boundPort)
                        .put("participantCount", activePeers)
                        .put("playing", b.mediaSync?.optBoolean("playing", false) == true)
                        .put("open", b.window?.optBoolean("open", false) == true)
                )
            }
        }
        return JSONObject().put("ok", true).put("rooms", arr)
    }

    private fun readAsciiLine(inp: InputStream): String? {
        val baos = ByteArrayOutputStream(128)
        var prev = -1
        while (true) {
            val ch = inp.read()
            if (ch == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8").trimEnd('\r')
            }
            if (ch == '\n'.code) {
                val str = baos.toString("UTF-8")
                return if (prev == '\r'.code && str.isNotEmpty()) str.dropLast(1) else str
            }
            baos.write(ch)
            prev = ch
        }
    }

    private fun readFixedBody(inp: InputStream, headers: Map<String, String>, maxBytes: Int): ByteArray? {
        val len = headers["content-length"]?.toIntOrNull() ?: return null
        if (len < 0 || len > maxBytes) return null
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(buf, off, len - off)
            if (n <= 0) break
            off += n
        }
        return if (off == len) buf else null
    }

    private fun readJsonBody(inp: InputStream, headers: Map<String, String>): JSONObject? {
        val raw = readFixedBody(inp, headers, MAX_JSON_BYTES) ?: return null
        return runCatching { JSONObject(String(raw, Charsets.UTF_8)) }.getOrNull()
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in q.split('&')) {
            val eq = pair.indexOf('=')
            if (eq > 0) {
                map[decodeUtf8(pair.substring(0, eq))] = decodeUtf8(pair.substring(eq + 1))
            }
        }
        return map
    }

    private fun decodeUtf8(s: String?): String =
        if (s.isNullOrBlank()) "" else runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun errJson(msg: String): JSONObject = JSONObject().put("ok", false).put("error", msg)

    private fun sendJson(out: OutputStream, code: Int, body: JSONObject) {
        sendBinary(out, code, "application/json; charset=utf-8", body.toString().toByteArray(Charsets.UTF_8))
    }

    private fun sendHtml(out: OutputStream, html: String) {
        sendBinary(out, 200, "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
    }

    private fun sendEmpty(out: OutputStream, code: Int, reason: String, extra: Map<String, String> = emptyMap()) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Methods: GET, POST, HEAD, OPTIONS\r\n")
        sb.append("Access-Control-Allow-Headers: Content-Type, Range, X-Frame-Width, X-Frame-Height, X-Frame-Source, X-Cast-Sender, X-Cast-Label, X-Cast-Fps, X-Media-Name, X-Media-Mime, X-Media-Autoplay\r\n")
        for ((k, v) in extra) sb.append("$k: $v\r\n")
        sb.append("Content-Length: 0\r\nConnection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        out.flush()
    }

    private fun sendBinary(
        out: OutputStream,
        code: Int,
        contentType: String,
        data: ByteArray,
        extra: Map<String, String> = emptyMap()
    ) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Expose-Headers: Accept-Ranges, Content-Range, Content-Length, X-Frame-Seq, X-Scan-Revision\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: ${data.size}\r\n")
        for ((k, v) in extra) sb.append("$k: $v\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.flush()
    }

    /**
     * PICO OS 6 frosted-alabaster Companion Web App served directly from Host A's headset:
     * Lets anyone on home Wi-Fi push a movie file or video URL from Phone/Mac/PC straight onto
     * BOTH PICO headsets in native 60fps hardware-decoded sync, AND control playback remotely!
     */
    private fun buildCompanionWebHtml(): String = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>客厅影院 · 手机 / 电脑选片与遥控</title>
<style>
  :root {
    --bg: #eceff3;
    --card: rgba(244,246,249,0.90);
    --well: rgba(232,236,242,0.78);
    --stroke: rgba(24,28,36,0.09);
    --text: #1c2026;
    --sub: #646c78;
    --primary: #3b4048;
    --primary-hover: #2c3138;
    --green: #16a36e;
    --red: #d94848;
  }
  * { box-sizing: border-box; }
  body {
    margin: 0; min-height: 100vh;
    font-family: -apple-system, BlinkMacSystemFont, "SF Pro Display", "PingFang SC", sans-serif;
    background: radial-gradient(circle at 20% 10%, #f5f7fa 0%, #eaedf2 55%, #e3e7ee 100%);
    color: var(--text); display: flex; justify-content: center; padding: 20px;
  }
  .shell {
    width: min(820px, 100%); background: var(--card); backdrop-filter: blur(24px);
    border: 1px solid rgba(255,255,255,0.9); border-radius: 28px;
    box-shadow: 0 24px 64px rgba(18,32,64,0.10); padding: 24px;
    display: flex; flex-direction: column; gap: 18px;
  }
  .header { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; }
  .brand { display: flex; align-items: center; gap: 12px; }
  .logo { width: 42px; height: 42px; border-radius: 14px; background: var(--primary); color: #fff; display: grid; place-items: center; font-weight: 700; }
  h1 { margin: 0; font-size: 20px; }
  .sub { font-size: 13px; color: var(--sub); margin-top: 2px; }
  .pill { display: inline-flex; align-items: center; gap: 8px; padding: 7px 14px; border-radius: 999px; background: var(--well); border: 1px solid var(--stroke); font-size: 13px; }
  .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--green); }
  .card { background: rgba(248,250,252,0.86); border: 1px solid var(--stroke); border-radius: 20px; padding: 18px; display: flex; flex-direction: column; gap: 12px; }
  .card h2 { margin: 0; font-size: 15px; }
  .row { display: flex; gap: 10px; flex-wrap: wrap; align-items: center; }
  input[type="text"] {
    flex: 1; min-width: 220px; padding: 11px 14px; border-radius: 999px;
    border: 1px solid var(--stroke); background: rgba(255,255,255,0.82); color: var(--text); font-size: 14px; outline: none;
  }
  .btn {
    border: none; border-radius: 999px; padding: 10px 18px; font-size: 14px; font-weight: 600; cursor: pointer;
    display: inline-flex; align-items: center; justify-content: center; gap: 6px;
  }
  .btn-primary { background: var(--primary); color: #fff; }
  .btn-primary:hover { background: var(--primary-hover); }
  .btn-sec { background: var(--well); color: var(--text); border: 1px solid var(--stroke); }
  .progress-wrap { width: 100%; height: 8px; background: var(--well); border-radius: 999px; overflow: hidden; display: none; }
  .progress-fill { height: 100%; width: 0%; background: var(--primary); transition: width .15s; }
  .status { font-size: 13px; color: var(--sub); }
</style>
</head>
<body>
<div class="shell">
  <div class="header">
    <div class="brand">
      <div class="logo">影</div>
      <div>
        <h1>客厅影院 · 随身选片台</h1>
        <div class="sub">从手机或电脑推送影片到客厅巨幕</div>
      </div>
    </div>
    <div class="pill"><span class="dot"></span><span id="roomInfo">已连接放映设备</span></div>
  </div>

  <div class="card">
    <h2>1. 推送本机电影到客厅巨幕（双端 60fps 原生硬解同步）</h2>
    <div class="row">
      <input id="fileInput" type="file" accept="video/*" style="display:none" />
      <button id="btnPickFile" class="btn btn-primary">选择手机 / 电脑影片并立即同步放映</button>
      <span id="fileMeta" class="status">支持 MP4 / MKV / MOV，推送后两台头显同步起播</span>
    </div>
    <div id="progWrap" class="progress-wrap"><div id="progFill" class="progress-fill"></div></div>
  </div>

  <div class="card">
    <h2>2. 粘贴局域网 NAS / 影视直链（MP4 / HLS .m3u8）</h2>
    <div class="row">
      <input id="urlInput" type="text" placeholder="http://nas.local/movie.mp4 或 https://.../playlist.m3u8" />
      <button id="btnPushUrl" class="btn btn-primary">推送播放</button>
    </div>
  </div>

  <div class="card">
    <h2>3. 客厅遥控器 & 共看互动</h2>
    <div class="row">
      <button class="btn btn-sec" onclick="sendCtrl('seek_by', {deltaMs:-10000})">快退 10 秒</button>
      <button class="btn btn-primary" onclick="sendCtrl('toggle', {})">播放 / 暂停</button>
      <button class="btn btn-sec" onclick="sendCtrl('seek_by', {deltaMs:10000})">快进 10 秒</button>
      <button class="btn btn-sec" onclick="sendReact('LOVE','好看')">好看</button>
      <button class="btn btn-sec" onclick="sendReact('LAUGH','哈哈')">哈哈</button>
      <button class="btn btn-sec" onclick="sendReact('WAIT','等我一下')">等我一下</button>
    </div>
    <div id="remoteStatus" class="status">准备就绪</div>
  </div>
</div>
<script>
const qs = new URLSearchParams(location.search);
const room = qs.get("room") || "${SyncState.roomId}";
const base = "/room/" + encodeURIComponent(room);
const fileInput = document.getElementById("fileInput");
const progWrap = document.getElementById("progWrap");
const progFill = document.getElementById("progFill");
const fileMeta = document.getElementById("fileMeta");
const remoteStatus = document.getElementById("remoteStatus");

document.getElementById("btnPickFile").onclick = () => fileInput.click();
fileInput.onchange = () => {
  const f = fileInput.files && fileInput.files[0];
  if (!f) return;
  progWrap.style.display = "block";
  progFill.style.width = "0%";
  fileMeta.textContent = "正在推送：" + f.name + " ...";
  const xhr = new XMLHttpRequest();
  xhr.open("POST", base + "/media", true);
  xhr.setRequestHeader("Content-Type", f.type || "video/mp4");
  xhr.setRequestHeader("X-Media-Mime", f.type || "video/mp4");
  xhr.setRequestHeader("X-Media-Name", encodeURIComponent(f.name));
  xhr.setRequestHeader("X-Media-Autoplay", "1");
  xhr.upload.onprogress = (e) => {
    if (e.lengthComputable) {
      const pct = Math.round((e.loaded / e.total) * 100);
      progFill.style.width = pct + "%";
      fileMeta.textContent = "正在推送 " + f.name + " (" + pct + "%)";
    }
  };
  xhr.onload = () => {
    if (xhr.status === 200) {
      progFill.style.width = "100%";
      fileMeta.textContent = "已推送至客厅巨幕：" + f.name;
    } else {
      fileMeta.textContent = "推送失败 (HTTP " + xhr.status + ")";
    }
  };
  xhr.onerror = () => { fileMeta.textContent = "网络连接中断，请检查是否与头显在同一 Wi-Fi"; };
  xhr.send(f);
};

document.getElementById("btnPushUrl").onclick = async () => {
  const url = document.getElementById("urlInput").value.trim();
  if (!url) return;
  const title = url.split("/").pop().split("?")[0] || "网络影片";
  await sendCtrl("load_media", { mediaUrl: url, title });
};

async function sendCtrl(action, extra) {
  try {
    const r = await fetch(base + "/media_control", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action, senderName: "随身遥控", ...extra })
    });
    remoteStatus.textContent = r.ok ? "已发送指令：" + action : "指令发送失败";
  } catch (e) {
    remoteStatus.textContent = "连接异常：" + e.message;
  }
}

async function sendReact(kind, text) {
  try {
    await fetch(base + "/reaction", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ kind, text, senderName: "客厅遥控", role: "receiver" })
    });
    remoteStatus.textContent = "已发送互动：" + text;
  } catch (_) {}
}
</script>
</body>
</html>"""
}
