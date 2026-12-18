package com.picosharedscreen.spatialsync.sync

import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Primary top-level user intent tabs for the Living Room Co-Watching Spatial Cinema.
 * Secondary sharing routes (Desktop / Web / PDF) live cleanly under MORE_CAST, while
 * Enterprise ToBService VirtualDisplay is dynamically revealed only on PICO Enterprise OS.
 */
enum class CinemaPrimaryTab(val label: String) {
    LIVING_CINEMA("客厅放映"),
    WATCHING("一起看"),
    MORE_CAST("更多投屏"),
    ENTERPRISE_VD("企业虚拟屏")
}

/**
 * Acoustic anti-echo strategy for two people sharing the same physical living room.
 */
enum class CinemaAudioMode(val label: String, val shortLabel: String, val description: String) {
    BOTH_HEADPHONES(
        label = "双人耳机同步",
        shortLabel = "双人出声",
        description = "双方各自独立出声，佩戴耳机或蓝牙耳机时推荐"
    ),
    HOST_SPEAKER_ONLY(
        label = "客厅防回声",
        shortLabel = "防回声静音",
        description = "同室外放时仅放映端发声，避免回声"
    ),
    LOCAL_MUTED(
        label = "仅本机静音",
        shortLabel = "已静音",
        description = "临时静音当前头显，不影响另一位观影伙伴"
    )
}

/**
 * Ambient cinema lighting dimming preset for the 3D wall screen backdrop.
 */
enum class CinemaDimLevel(
    val label: String,
    val shortLabel: String,
    val backdropOpacity: Float,
    val bezelOpacity: Float
) {
    BRIGHT("明亮客厅", "明亮", 0.0f, 0.54f),
    CINEMA_SOFT("柔和影院", "柔和暗场", 0.44f, 0.46f),
    THEATER_DARK("暗场巨幕", "影院熄灯", 0.74f, 0.36f)
}

/**
 * Viewer B display alignment mode:
 *  - ROOM_ALIGNED: locked onto the exact same physical room wall as Host A
 *  - PERSONAL_THEATER: graceful fallback when walls cannot be matched or watching remotely
 */
enum class ViewerDisplayMode(val label: String) {
    ROOM_ALIGNED("同空间墙面同步"),
    PERSONAL_THEATER("眼前随身巨幕")
}

/**
 * Lightweight co-watching reactions rendered as calm PICO frosted glass pills above the screen.
 */
enum class CinemaReactionKind(val label: String, val badge: String) {
    LOVE("好看", "赞"),
    LAUGH("哈哈", "笑"),
    WOW("震撼", "赞叹"),
    WAIT("等一下", "暂停")
}

data class CinemaReactionEvent(
    val seq: Long,
    val senderName: String,
    val role: String,
    val kind: CinemaReactionKind,
    val text: String,
    val hubMs: Long,
    val receivedAtLocalMs: Long = System.currentTimeMillis()
)

data class RoomParticipant(
    val deviceId: String,
    val name: String,
    val role: String, // "sender" or "receiver"
    val aligned: Boolean,
    val viewMode: String,
    val audioMode: String,
    val ready: Boolean,
    val ageMs: Int = 0
)

data class RoomPresenceSnapshot(
    val roomId: String,
    val roomCode: String,
    val roomName: String,
    val hostName: String,
    val hostAlive: Boolean,
    val participants: List<RoomParticipant>
)

data class MediaControlCommand(
    val seq: Long,
    val action: String, // "toggle" | "play" | "pause" | "seek_by" | "seek_to" | "set_rate" | "load_media"
    val deltaMs: Long = 0L,
    val positionMs: Long = 0L,
    val rate: Float = 1.0f,
    val mediaId: String = "",
    val mediaUrl: String = "",
    val mediaPath: String = "",
    val title: String = "",
    val senderName: String = ""
)

data class DiscoveredCinemaRoom(
    val roomId: String,
    val roomCode: String,
    val roomName: String,
    val hostName: String,
    val movieTitle: String,
    val hostIp: String,
    val port: Int,
    val participantCount: Int = 1,
    val playing: Boolean = false,
    val source: String = "LAN",
    val lastSeenMs: Long = System.currentTimeMillis(),
    val open: Boolean = false,
    val showingId: String = ""
) {
    val screeningKey get() = "$roomId/$showingId"
    val endpointKey: String get() = "$hostIp:$port/$roomId"
}

data class CinemaLibraryItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val durationLabel: String,
    val url: String,
    val mediaPath: String = "",
    val isBundledDemo: Boolean = false,
    val isLanHosted: Boolean = false
)

/** Legacy metadata for older hubs and debug launch overrides. */
object RoomCodeCodec {
    fun generateRoomCode(): String {
        val n = (1000..9999).random()
        return n.toString()
    }

    fun roomUuidFromCode(rawCode: String): String {
        val digits = rawCode.filter { it.isDigit() }.take(6)
        if (digits.isEmpty()) return DEFAULT_ROOM_UUID
        return UUID.nameUUIDFromBytes("pico-living-cinema-room-$digits".toByteArray(StandardCharsets.UTF_8)).toString()
    }

    fun shortCodeFromRoomUuid(roomUuid: String): String {
        val clean = roomUuid.trim()
        if (clean.length == 4 && clean.all { it.isDigit() }) return clean
        val hash = clean.hashCode().toUInt()
        return ((hash % 9000u) + 1000u).toString()
    }
}
