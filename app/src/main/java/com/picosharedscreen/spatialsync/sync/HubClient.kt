package com.picosharedscreen.spatialsync.sync

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

private val SCAN_SCOPE = Regex("[a-fA-F0-9-]{36}[.][a-fA-F0-9-]{32,36}")

data class RemoteWindowState(
    val revision: Long,
    val windowId: String,
    val open: Boolean,
    val roomPos: Vec3,
    val roomQuat: Quat4,
    val widthMeters: Float,
    val heightMeters: Float,
    val widthPx: Int,
    val heightPx: Int,
    val contentLabel: String,
    val frameSeq: Long,
    val frameAgeMs: Int,
    val frameSource: String,
    val placementMode: String = "FLOATING",
    val mountedWallId: String = "",
    val contentKind: String = "NATIVE_VIDEO",
    val hostDragging: Boolean = false,
    val cinemaDimLevel: String = CinemaDimLevel.BRIGHT.name,
    val hostAlive: Boolean = true,
    val hasReferenceField: Boolean = false,
    val reference: WallSignature? = null,
    /** The screen in the sender's own Stage frame. Only senders that publish a room scan send it. */
    val stagePose: Pose3D? = null,
    /** Revision of the sender's room scan the hub holds; 0 when there is none. */
    val scanRevision: Long = 0L,
    val scanScope: String = ""
)

data class PublishedWindow(val revision: Long, val scanScope: String)

class RemoteScan(val revision: Long, val cloud: ScanCloud)

data class RemoteFrame(
    val jpegBytes: ByteArray,
    val seq: Long,
    val width: Int,
    val height: Int,
    val ageMs: Int,
    val source: String,
    val senderName: String = "",
    val windowLabel: String = ""
)

data class MediaSyncState(
    val active: Boolean = false,
    val mediaId: String = "",
    val mediaUrl: String = "",
    val mediaPath: String = "",
    val title: String = "",
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val seekEpoch: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val allowCoControl: Boolean = true,
    val cinemaDimLevel: String = CinemaDimLevel.BRIGHT.name,
    val syncSeq: Long = 0L,
    val publishedHubMs: Long = 0L
)

data class MediaSyncEnvelope(
    val serverNowMs: Long,
    val rttMs: Long,
    val state: MediaSyncState?
)

data class UploadedMediaResult(
    val mediaId: String,
    val mediaPath: String,
    val sizeBytes: Long,
    val mime: String
)

class HubClient(
    private val host: String,
    private val port: Int,
    private val room: String
) {
    private val origin get() = "http://$host:$port"
    private val base get() = "$origin/room/$room"

    fun fetchRooms(): List<DiscoveredCinemaRoom> {
        val resp = getJson("$origin/rooms") ?: return emptyList()
        if (!resp.optBoolean("ok", false)) return emptyList()
        val arr = resp.optJSONArray("rooms") ?: return emptyList()
        val out = ArrayList<DiscoveredCinemaRoom>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rId = o.optString("roomId", "")
            if (!rId.matches(Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))) continue
            out.add(
                DiscoveredCinemaRoom(
                    roomId = rId,
                    roomCode = o.optString("roomCode", RoomCodeCodec.shortCodeFromRoomUuid(rId)),
                    roomName = o.optString("roomName", "客厅影院"),
                    hostName = o.optString("hostName", "放映设备"),
                    movieTitle = o.optString("movieTitle", "待选影片").ifBlank { "客厅影院" },
                    hostIp = host,
                    port = port,
                    participantCount = o.optInt("participantCount", 1),
                    playing = o.optBoolean("playing", false),
                    open = o.optBoolean("open", false),
                    showingId = o.optString("showingId", ""),
                    source = "Hub"
                )
            )
        }
        return out
    }

    private fun referenceJson(frame: RoomFrame): JSONObject {
        val auxArr = JSONArray()
        for (aux in frame.signature.auxiliaryWalls) {
            auxArr.put(
                JSONObject()
                    .put("width", aux.width.toDouble())
                    .put("height", aux.height.toDouble())
                    .put("relX", aux.relX.toDouble())
                    .put("relZ", aux.relZ.toDouble())
                    .put("normalDot", aux.normalDot.toDouble())
                    .put("normalX", aux.normalX?.toDouble())
            )
        }
        val body = JSONObject().apply {
            put("wallWidth", frame.signature.wallWidth.toDouble())
            put("wallHeight", frame.signature.wallHeight.toDouble())
            put("wallCenterElevation", frame.signature.wallCenterElevation.toDouble())
            put("floorY", frame.signature.floorY.toDouble())
            put("semantic", frame.signature.semantic)
            put("referenceId", frame.signature.referenceId)
            put("floorObserved", frame.signature.floorObserved)
            put("auxiliaryWalls", auxArr)
            put("openings", JSONArray().apply {
                for (h in frame.signature.openings) put(JSONObject()
                    .put("kind", h.kind).put("x", h.x.toDouble())
                    .put("z", h.z.toDouble()).put("width", h.width.toDouble()))
            })
        }
        return body
    }

    fun publishAnchor(frame: RoomFrame): Boolean =
        postJson("$base/anchor", referenceJson(frame))?.optBoolean("ok", false) == true

    fun fetchAnchor(): WallSignature? {
        val resp = getJson("$base/anchor") ?: return null
        if (!resp.optBoolean("ok", false)) return null
        return parseReference(resp.optJSONObject("anchor"))
    }

    private fun parseReference(obj: JSONObject?): WallSignature? {
        if (obj == null) return null
        val auxList = mutableListOf<AuxiliaryWallHint>()
        val auxArr = obj.optJSONArray("auxiliaryWalls")
        if (auxArr != null) {
            for (i in 0 until minOf(6, auxArr.length())) {
                val a = auxArr.optJSONObject(i) ?: continue
                auxList.add(
                    AuxiliaryWallHint(
                        width = a.optDouble("width", 0.0).toFloat(),
                        height = a.optDouble("height", 0.0).toFloat(),
                        relX = a.optDouble("relX", 0.0).toFloat(),
                        relZ = a.optDouble("relZ", 0.0).toFloat(),
                        normalDot = a.optDouble("normalDot", 0.0).toFloat(),
                        normalX = a.optDouble("normalX").takeIf { it.isFinite() }?.toFloat()
                    )
                )
            }
        }
        if (listOf("wallWidth", "wallHeight", "wallCenterElevation").any { !obj.optDouble(it).isFinite() }) return null
        val openings = mutableListOf<OpeningHint>()
        val hints = obj.optJSONArray("openings")
        if (hints != null) for (i in 0 until minOf(6, hints.length())) {
            val item = hints.optJSONObject(i) ?: continue
            val kind = item.optString("kind")
            if (kind != "DOOR" && kind != "WINDOW") continue
            val hint = OpeningHint(kind, item.optDouble("x").toFloat(), item.optDouble("z").toFloat(),
                item.optDouble("width").toFloat())
            if (hint.x.isFinite() && hint.z.isFinite() && hint.width.isFinite()) openings.add(hint)
        }
        return WallSignature(
            wallWidth = obj.getDouble("wallWidth").toFloat(),
            wallHeight = obj.getDouble("wallHeight").toFloat(),
            wallCenterElevation = obj.getDouble("wallCenterElevation").toFloat(),
            floorY = obj.optDouble("floorY", 0.0).toFloat(),
            semantic = obj.optString("semantic", "WALL"),
            auxiliaryWalls = auxList,
            floorObserved = obj.optBoolean("floorObserved", false),
            referenceId = obj.optString("referenceId", ""),
            openings = openings
        )
    }

    fun publishWindowOpen(
        windowId: String,
        roomPose: Pose3D,
        widthMeters: Float,
        heightMeters: Float,
        widthPx: Int,
        heightPx: Int,
        contentLabel: String,
        placementMode: String = "FLOATING",
        mountedWallId: String = "",
        contentKind: String = "NATIVE_VIDEO",
        hostDragging: Boolean = false,
        cinemaDimLevel: String = CinemaDimLevel.BRIGHT.name,
        reference: RoomFrame? = null,
        stagePose: Pose3D? = null,
        scanEpoch: String = ""
    ): PublishedWindow? {

        val body = JSONObject().apply {
            put("windowId", windowId)
            put("open", true)
            put("scanEpoch", scanEpoch)
            // A pose must never be interpreted in the previous wall's coordinate system.
            put("reference", reference?.let { referenceJson(it) } ?: JSONObject.NULL)
            // The same screen in this headset's Stage frame, for peers that register the room instead.
            if (stagePose != null) put("stagePose", JSONArray().apply {
                put(stagePose.position.x.toDouble()); put(stagePose.position.y.toDouble()); put(stagePose.position.z.toDouble())
                put(stagePose.rotation.x.toDouble()); put(stagePose.rotation.y.toDouble())
                put(stagePose.rotation.z.toDouble()); put(stagePose.rotation.w.toDouble())
            })
            put("roomPos", JSONArray().apply {
                put(roomPose.position.x.toDouble())
                put(roomPose.position.y.toDouble())
                put(roomPose.position.z.toDouble())
            })
            put("roomQuat", JSONArray().apply {
                put(roomPose.rotation.x.toDouble())
                put(roomPose.rotation.y.toDouble())
                put(roomPose.rotation.z.toDouble())
                put(roomPose.rotation.w.toDouble())
            })
            put("widthMeters", widthMeters.toDouble())
            put("heightMeters", heightMeters.toDouble())
            put("widthPx", widthPx)
            put("heightPx", heightPx)
            put("contentLabel", contentLabel)
            put("placementMode", placementMode)
            put("mountedWallId", mountedWallId)
            put("contentKind", contentKind)
            put("hostDragging", hostDragging)
            put("cinemaDimLevel", cinemaDimLevel)
        }
        val window = postJson("$base/window", body)?.optJSONObject("window") ?: return null
        return PublishedWindow(window.optLong("revision", -1L), window.optString("scanScope"))
    }

    fun publishWindowClosed(windowId: String): Long {
        val body = JSONObject().apply {
            put("windowId", windowId)
            put("open", false)
        }
        val resp = postJson("$base/window", body) ?: return -1L
        return resp.optJSONObject("window")?.optLong("revision", -1L) ?: -1L
    }

    fun fetchWindow(): RemoteWindowState? {
        val resp = getJson("$base/window") ?: return null
        if (!resp.optBoolean("ok", false)) return null
        val obj = resp.optJSONObject("window") ?: return null
        val open = obj.optBoolean("open", false)
        val rev = obj.optLong("revision", 0L)
        if (rev <= 0L) return null
        val hostAlive = obj.optBoolean("hostAlive", true)
        if (!open) {
            return RemoteWindowState(
                revision = rev,
                windowId = obj.optString("windowId", "main"),
                open = false,
                roomPos = Vec3(0f, 0f, 0f),
                roomQuat = Quat4.IDENTITY,
                widthMeters = 0f,
                heightMeters = 0f,
                widthPx = 0,
                heightPx = 0,
                contentLabel = "",
                frameSeq = 0L,
                frameAgeMs = -1,
                frameSource = "",
                hostAlive = hostAlive
            )
        }
        val posArr = obj.optJSONArray("roomPos") ?: return null
        val quatArr = obj.optJSONArray("roomQuat") ?: return null
        if ((0..2).any { !posArr.optDouble(it).isFinite() } ||
            (0..3).any { !quatArr.optDouble(it).isFinite() } ||
            obj.optDouble("widthMeters") !in 0.05..10.0 ||
            obj.optDouble("heightMeters") !in 0.05..10.0) return null
        return RemoteWindowState(
            revision = rev,
            windowId = obj.optString("windowId", "main"),
            open = true,
            roomPos = Vec3(posArr.getDouble(0).toFloat(), posArr.getDouble(1).toFloat(), posArr.getDouble(2).toFloat()),
            roomQuat = Quat4(
                quatArr.getDouble(0).toFloat(),
                quatArr.getDouble(1).toFloat(),
                quatArr.getDouble(2).toFloat(),
                quatArr.getDouble(3).toFloat()
            ).normalized(),
            widthMeters = obj.getDouble("widthMeters").toFloat(),
            heightMeters = obj.getDouble("heightMeters").toFloat(),
            widthPx = obj.optInt("widthPx", 0),
            heightPx = obj.optInt("heightPx", 0),
            contentLabel = obj.optString("contentLabel", ""),
            frameSeq = obj.optLong("frameSeq", 0L),
            frameAgeMs = obj.optInt("frameAgeMs", -1),
            frameSource = obj.optString("frameSource", ""),
            placementMode = obj.optString("placementMode", "FLOATING"),
            mountedWallId = obj.optString("mountedWallId", ""),
            contentKind = obj.optString("contentKind", "NATIVE_VIDEO"),
            hostDragging = obj.optBoolean("hostDragging", false),
            cinemaDimLevel = obj.optString("cinemaDimLevel", CinemaDimLevel.BRIGHT.name),
            hostAlive = hostAlive,
            hasReferenceField = obj.has("reference"),
            reference = parseReference(obj.optJSONObject("reference")),
            stagePose = parseStagePose(obj),
            scanRevision = obj.optLong("scanRevision", 0L),
            scanScope = obj.optString("scanScope").takeIf { SCAN_SCOPE.matches(it) }.orEmpty()
        )
    }

    /** [x, y, z, qx, qy, qz, qw] in the sender's Stage frame, or null when absent or malformed. */
    private fun parseStagePose(obj: JSONObject): Pose3D? {
        val arr = obj.optJSONArray("stagePose") ?: return null
        if (arr.length() != 7 || (0 until 7).any { !arr.optDouble(it).isFinite() }) return null
        val q = Quat4(arr.getDouble(3).toFloat(), arr.getDouble(4).toFloat(), arr.getDouble(5).toFloat(), arr.getDouble(6).toFloat()).normalized()
        return Pose3D(Vec3(arr.getDouble(0).toFloat(), arr.getDouble(1).toFloat(), arr.getDouble(2).toFloat()), q.normalized())
    }

    /** Upload this headset's room scan; returns the hub's revision, or -1 when it was refused. */
    fun publishScan(cloud: ScanCloud, scope: String): Long {
        if (!SCAN_SCOPE.matches(scope)) return -1L
        val bytes = cloud.encode()
        val conn = (URL("$base/scan").openConnection() as HttpURLConnection).apply {
            setRequestProperty("X-Scan-Scope", scope)
            useCaches = false
            instanceFollowRedirects = false
            requestMethod = "POST"
            connectTimeout = 3000
            readTimeout = 3000
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
            setRequestProperty("Content-Length", bytes.size.toString())
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode != 200) return -1L
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text).optLong("scanRevision", -1L)
        } catch (_: Exception) {
            -1L
        } finally {
            conn.disconnect()
        }
    }

    fun fetchScan(scope: String): RemoteScan? {
        if (!SCAN_SCOPE.matches(scope)) return null
        val conn = (URL("$base/scan").openConnection() as HttpURLConnection).apply {
            setRequestProperty("X-Scan-Scope", scope)
            useCaches = false
            instanceFollowRedirects = false
            requestMethod = "GET"
            connectTimeout = 3000
            readTimeout = 3000
        }
        return try {
            if (conn.responseCode != 200) return null
            val revision = conn.getHeaderField("X-Scan-Revision")?.toLongOrNull() ?: return null
            val length = conn.contentLength
            if (length !in 8..(2 * 1024 * 1024)) return null
            val bytes = ByteArray(length)
            java.io.DataInputStream(conn.inputStream).use { it.readFully(bytes) }
            RemoteScan(revision, ScanCloud.decode(bytes) ?: return null)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun postPresence(
        deviceId: String,
        name: String,
        role: String,
        aligned: Boolean,
        viewMode: String,
        audioMode: String,
        ready: Boolean,
        roomCode: String = SyncState.roomCode,
        roomName: String = SyncState.roomName
    ): RoomPresenceSnapshot? {
        val body = JSONObject().apply {
            put("deviceId", deviceId)
            put("name", name)
            put("role", role)
            put("aligned", aligned)
            put("viewMode", viewMode)
            put("audioMode", audioMode)
            put("ready", ready)
            put("roomCode", roomCode)
            put("roomName", roomName)
        }
        val resp = postJson("$base/presence", body) ?: return null
        return parsePresence(resp)
    }

    fun fetchPresence(): RoomPresenceSnapshot? {
        val resp = getJson("$base/presence") ?: return null
        return parsePresence(resp)
    }

    private fun parsePresence(resp: JSONObject): RoomPresenceSnapshot? {
        if (!resp.optBoolean("ok", false)) return null
        val arr = resp.optJSONArray("participants")
        val list = ArrayList<RoomParticipant>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                list.add(
                    RoomParticipant(
                        deviceId = p.optString("deviceId", ""),
                        name = p.optString("name", "影迷"),
                        role = p.optString("role", "receiver"),
                        aligned = p.optBoolean("aligned", false),
                        viewMode = p.optString("viewMode", ViewerDisplayMode.ROOM_ALIGNED.name),
                        audioMode = p.optString("audioMode", CinemaAudioMode.BOTH_HEADPHONES.name),
                        ready = p.optBoolean("ready", false),
                        ageMs = p.optInt("ageMs", 0)
                    )
                )
            }
        }
        return RoomPresenceSnapshot(
            roomId = resp.optString("roomId", ""),
            roomCode = resp.optString("roomCode", RoomCodeCodec.shortCodeFromRoomUuid(room)),
            roomName = resp.optString("roomName", "客厅影院"),
            hostName = resp.optString("hostName", "放映端"),
            hostAlive = resp.optBoolean("hostAlive", false),
            participants = list
        )
    }

    fun postMediaControl(
        action: String,
        deltaMs: Long = 0L,
        positionMs: Long = 0L,
        rate: Float = 1.0f,
        mediaId: String = "",
        mediaUrl: String = "",
        mediaPath: String = "",
        title: String = "",
        senderName: String = SyncState.deviceDisplayName
    ): Boolean {
        val body = JSONObject().apply {
            put("action", action)
            put("deltaMs", deltaMs)
            put("positionMs", positionMs)
            put("rate", rate.toDouble())
            if (mediaId.isNotBlank()) put("mediaId", mediaId)
            if (mediaUrl.isNotBlank()) put("mediaUrl", mediaUrl)
            if (mediaPath.isNotBlank()) put("mediaPath", mediaPath)
            if (title.isNotBlank()) put("title", title)
            put("senderName", senderName)
        }
        return postJson("$base/media_control", body)?.optBoolean("ok", false) == true
    }

    fun fetchMediaControls(afterSeq: Long): Pair<Long, List<MediaControlCommand>>? {
        val resp = getJson("$base/media_control?after=$afterSeq") ?: return null
        if (!resp.optBoolean("ok", false)) return null
        val latest = resp.optLong("latestSeq", afterSeq)
        val arr = resp.optJSONArray("commands") ?: return latest to emptyList()
        val list = ArrayList<MediaControlCommand>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                MediaControlCommand(
                    seq = o.optLong("seq", 0L),
                    action = o.optString("action", ""),
                    deltaMs = o.optLong("deltaMs", 0L),
                    positionMs = o.optLong("positionMs", 0L),
                    rate = o.optDouble("rate", 1.0).toFloat(),
                    mediaId = o.optString("mediaId", ""),
                    mediaUrl = o.optString("mediaUrl", ""),
                    mediaPath = o.optString("mediaPath", ""),
                    title = o.optString("title", ""),
                    senderName = o.optString("senderName", "")
                )
            )
        }
        return latest to list
    }

    fun postReaction(kind: CinemaReactionKind, senderName: String, role: String): Boolean {
        val body = JSONObject().apply {
            put("kind", kind.name)
            put("text", kind.label)
            put("senderName", senderName)
            put("role", role)
        }
        return postJson("$base/reaction", body)?.optBoolean("ok", false) == true
    }

    fun fetchReactions(afterSeq: Long): Pair<Long, List<CinemaReactionEvent>>? {
        val resp = getJson("$base/reaction?after=$afterSeq") ?: return null
        if (!resp.optBoolean("ok", false)) return null
        val latest = resp.optLong("latestSeq", afterSeq)
        val arr = resp.optJSONArray("reactions") ?: return latest to emptyList()
        val list = ArrayList<CinemaReactionEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val kind = runCatching { CinemaReactionKind.valueOf(o.optString("kind", "LOVE")) }
                .getOrDefault(CinemaReactionKind.LOVE)
            list.add(
                CinemaReactionEvent(
                    seq = o.optLong("seq", 0L),
                    senderName = o.optString("senderName", "影迷"),
                    role = o.optString("role", "receiver"),
                    kind = kind,
                    text = o.optString("text", kind.label),
                    hubMs = o.optLong("hubMs", 0L)
                )
            )
        }
        return latest to list
    }

    fun fetchMediaLibrary(): List<CinemaLibraryItem> {
        val resp = getJson("$base/media_library") ?: return emptyList()
        if (!resp.optBoolean("ok", false)) return emptyList()
        val arr = resp.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<CinemaLibraryItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("mediaId", "")
            val path = o.optString("mediaPath", "")
            val name = o.optString("name", "局域网影片")
            val size = o.optLong("sizeBytes", 0L)
            if (id.isBlank() || path.isBlank()) continue
            val sizeStr = if (size >= 1024 * 1024) String.format("%.0f MB", size / (1024f * 1024f)) else "局域网片源"
            out.add(
                CinemaLibraryItem(
                    id = id,
                    title = name,
                    subtitle = "局域网免拷贝直推 · $sizeStr",
                    durationLabel = sizeStr,
                    url = resolveMediaUrl("", path),
                    mediaPath = path,
                    isBundledDemo = id == "bundled-cinema-demo",
                    isLanHosted = true
                )
            )
        }
        return out
    }

    fun uploadFrame(jpeg: ByteArray, width: Int, height: Int, source: String): Long {
        val conn = (URL("$base/frame").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 2000
            readTimeout = 2000
            doOutput = true
            setRequestProperty("Content-Type", "image/jpeg")
            setRequestProperty("Content-Length", jpeg.size.toString())
            setRequestProperty("X-Frame-Width", width.toString())
            setRequestProperty("X-Frame-Height", height.toString())
            setRequestProperty("X-Frame-Source", source)
        }
        return try {
            conn.outputStream.use { it.write(jpeg) }
            if (conn.responseCode != 200) return -1L
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text).optLong("seq", -1L)
        } catch (_: Exception) {
            -1L
        } finally {
            conn.disconnect()
        }
    }

    fun resolveMediaUrl(mediaUrl: String, mediaPath: String): String {
        if (mediaUrl.trim() == BUNDLED_DEMO_URI) {
            return BUNDLED_DEMO_URI
        }
        if (mediaPath.isNotBlank()) {
            val clean = if (mediaPath.startsWith("/")) mediaPath else "/$mediaPath"
            return "$origin$clean"
        }
        return mediaUrl.trim()
    }

    fun uploadMediaFromUri(
        context: Context,
        uri: Uri,
        displayName: String,
        mime: String,
        onProgress: ((Int) -> Unit)? = null
    ): UploadedMediaResult? {
        val resolver = context.contentResolver
        val fileLen = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)

        val stream = resolver.openInputStream(uri) ?: return null
        val conn = (URL("$base/media").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", mime.ifBlank { "video/mp4" })
            setRequestProperty("X-Media-Mime", mime.ifBlank { "video/mp4" })
            setRequestProperty("X-Media-Name", URLEncoder.encode(displayName, "UTF-8"))
            if (fileLen > 0L) {
                setFixedLengthStreamingMode(fileLen)
            } else {
                setChunkedStreamingMode(256 * 1024)
            }
        }
        return try {
            var sent = 0L
            var lastPct = -1
            stream.use { inp ->
                conn.outputStream.use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        sent += n
                        if (fileLen > 0L && onProgress != null) {
                            val pct = ((sent * 100L) / fileLen).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val obj = JSONObject(text)
            if (!obj.optBoolean("ok", false)) return null
            UploadedMediaResult(
                mediaId = obj.optString("mediaId", ""),
                mediaPath = obj.optString("mediaPath", ""),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                mime = obj.optString("mime", mime)
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun publishMediaSync(state: MediaSyncState): Long {
        val body = JSONObject().apply {
            put("active", state.active)
            put("mediaId", state.mediaId)
            put("mediaUrl", state.mediaUrl)
            put("mediaPath", state.mediaPath)
            put("title", state.title)
            put("playing", state.playing)
            put("positionMs", state.positionMs)
            put("durationMs", state.durationMs)
            put("playbackRate", state.playbackRate.toDouble())
            put("seekEpoch", state.seekEpoch)
            put("videoWidth", state.videoWidth)
            put("videoHeight", state.videoHeight)
            put("allowCoControl", state.allowCoControl)
            put("cinemaDimLevel", state.cinemaDimLevel)
        }
        val resp = postJson("$base/media_sync", body) ?: return -1L
        return resp.optJSONObject("mediaSync")?.optLong("syncSeq", -1L) ?: -1L
    }

    fun fetchMediaSync(): MediaSyncEnvelope? {
        val t0 = SystemClock.elapsedRealtime()
        val resp = getJson("$base/media_sync") ?: return null
        val rtt = (SystemClock.elapsedRealtime() - t0).coerceIn(0L, 4000L)
        if (!resp.optBoolean("ok", false)) return null
        val serverNow = resp.optLong("serverNowMs", 0L)
        val obj = resp.optJSONObject("mediaSync")
        val state = if (obj != null) {
            MediaSyncState(
                active = obj.optBoolean("active", false),
                mediaId = obj.optString("mediaId", ""),
                mediaUrl = obj.optString("mediaUrl", ""),
                mediaPath = obj.optString("mediaPath", ""),
                title = obj.optString("title", ""),
                playing = obj.optBoolean("playing", false),
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                playbackRate = obj.optDouble("playbackRate", 1.0).toFloat(),
                seekEpoch = obj.optInt("seekEpoch", 0),
                videoWidth = obj.optInt("videoWidth", 0),
                videoHeight = obj.optInt("videoHeight", 0),
                allowCoControl = obj.optBoolean("allowCoControl", true),
                cinemaDimLevel = obj.optString("cinemaDimLevel", CinemaDimLevel.BRIGHT.name),
                syncSeq = obj.optLong("syncSeq", 0L),
                publishedHubMs = obj.optLong("publishedHubMs", serverNow)
            )
        } else null
        return MediaSyncEnvelope(serverNowMs = serverNow, rttMs = rtt, state = state)
    }

    fun fetchCastSource(): DesktopCastStatus? {
        val resp = getJson("$base/cast_source") ?: return null
        if (!resp.optBoolean("ok", false)) return null
        val urls = mutableListOf<String>()
        val arr = resp.optJSONArray("castUrls")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val u = arr.optString(i, "")
                if (u.isNotBlank()) urls.add(u)
            }
        }
        return DesktopCastStatus(
            active = resp.optBoolean("active", false),
            streaming = resp.optBoolean("streaming", false),
            senderName = resp.optString("senderName", ""),
            windowLabel = resp.optString("windowLabel", ""),
            width = resp.optInt("width", 0),
            height = resp.optInt("height", 0),
            fps = resp.optDouble("fps", 0.0).toFloat(),
            seq = resp.optLong("seq", 0L),
            ageMs = resp.optInt("ageMs", -1),
            source = resp.optString("source", ""),
            castUrls = urls
        )
    }

    fun fetchCastFrame(afterSeq: Long): RemoteFrame? {
        val conn = (URL("$base/cast_frame?after=$afterSeq").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 2000
            readTimeout = 2000
        }
        return try {
            if (conn.responseCode != 200) return null
            val bytes = conn.inputStream.use { inp ->
                val out = ByteArrayOutputStream()
                inp.copyTo(out)
                out.toByteArray()
            }
            RemoteFrame(
                jpegBytes = bytes,
                seq = conn.getHeaderField("X-Frame-Seq")?.toLongOrNull() ?: (afterSeq + 1),
                width = conn.getHeaderField("X-Frame-Width")?.toIntOrNull() ?: 0,
                height = conn.getHeaderField("X-Frame-Height")?.toIntOrNull() ?: 0,
                ageMs = conn.getHeaderField("X-Frame-Age-Ms")?.toIntOrNull() ?: 0,
                source = decodeHeader(conn.getHeaderField("X-Frame-Source")),
                senderName = decodeHeader(conn.getHeaderField("X-Cast-Sender")),
                windowLabel = decodeHeader(conn.getHeaderField("X-Cast-Label"))
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun fetchFrame(afterSeq: Long): RemoteFrame? {
        val conn = (URL("$base/frame?after=$afterSeq").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 2000
            readTimeout = 2000
        }
        return try {
            if (conn.responseCode != 200) return null
            val bytes = conn.inputStream.use { inp ->
                val out = ByteArrayOutputStream()
                inp.copyTo(out)
                out.toByteArray()
            }
            RemoteFrame(
                jpegBytes = bytes,
                seq = conn.getHeaderField("X-Frame-Seq")?.toLongOrNull() ?: (afterSeq + 1),
                width = conn.getHeaderField("X-Frame-Width")?.toIntOrNull() ?: 0,
                height = conn.getHeaderField("X-Frame-Height")?.toIntOrNull() ?: 0,
                ageMs = conn.getHeaderField("X-Frame-Age-Ms")?.toIntOrNull() ?: 0,
                source = decodeHeader(conn.getHeaderField("X-Frame-Source"))
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeHeader(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    private fun getJson(url: String): JSONObject? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 2000
            readTimeout = 2000
        }
        return try {
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun postJson(url: String, body: JSONObject): JSONObject? {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 2000
            readTimeout = 2000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Content-Length", bytes.size.toString())
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            if (conn.responseCode != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
