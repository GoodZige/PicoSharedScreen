package com.picosharedscreen.spatialsync.platform

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.picosharedscreen.spatialsync.R
import com.picosharedscreen.spatialsync.sync.BUNDLED_DEMO_URI
import com.picosharedscreen.spatialsync.sync.CinemaAudioMode
import com.picosharedscreen.spatialsync.sync.CinemaDimLevel
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.HubClient
import com.picosharedscreen.spatialsync.sync.MediaControlCommand
import com.picosharedscreen.spatialsync.sync.MediaSyncEnvelope
import com.picosharedscreen.spatialsync.sync.MediaSyncState
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

/**
 * Pure PLL clock-sync math helper (unit-testable on JVM).
 */
object CinemaClockSyncMath {
    const val LOCK_DEADBAND_MS = 35L
    const val HARD_SEEK_THRESHOLD_MS = 650L
    const val MAX_MICRO_NUDGE_FRACTION = 0.045f

    fun wrapPositionMs(rawMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return rawMs.coerceAtLeast(0L)
        val mod = rawMs % durationMs
        return if (mod < 0L) mod + durationMs else mod
    }

    fun circularDriftMs(expectedPosMs: Long, localPosMs: Long, durationMs: Long): Long {
        var drift = expectedPosMs - localPosMs
        if (durationMs > 2000L) {
            val half = durationMs / 2L
            if (drift > half) drift -= durationMs
            else if (drift < -half) drift += durationMs
        }
        return drift
    }

    /**
     * Computes gentle PLL micro-speed adjustment to smoothly pull Viewer B within +/-35ms of Host A
     * without triggering harsh seeks or audible pitch glitches.
     */
    fun computePllTargetRate(nominalRate: Float, driftMs: Long): Float {
        if (abs(driftMs) <= LOCK_DEADBAND_MS) return nominalRate
        val norm = (driftMs.toFloat() / 2200f).coerceIn(-MAX_MICRO_NUDGE_FRACTION, MAX_MICRO_NUDGE_FRACTION)
        return (nominalRate * (1f + norm)).coerceIn(0.5f, 2.0f)
    }
}

/**
 * Native Hardware Cinema Player & Precision Living-Room Clock-Sync Engine (Host A & Partner B).
 *
 * Highlights for real two-person co-located living-room movie watching:
 *   1. Zero-copy GPU `SurfaceRenderTexture` hardware decoding at full native framerate (up to 60fps).
 *   2. Bundled offline 720p H.264+AAC living-room demo (`R.raw.cinema_demo`) plays instantly on BOTH
 *      headsets with zero external internet dependency!
 *   3. Local 4K/multi-GB movies on Host A stream zero-copy via `EmbeddedCinemaHub` HTTP 206 Range
 *      with 0s upload delay (or stream once with live % progress when connected to an external Hub).
 *   4. Dual-stage PLL clock sync (`<=35ms` locked deadband + gentle micro-speed pull + adaptive
 *      `SEEK_CLOSEST` jump) keeps dialogue & laughter tightly synchronized.
 *   5. Living-Room Anti-Echo Acoustic Engine detects headphones and supports `HOST_SPEAKER_ONLY`
 *      auto-mute on Partner B when watching on speakers in the same room!
 */
object NativeVideoSyncPlayer {
    private const val PAUSED_SEEK_THRESHOLD_MS = 160L
    private const val MIN_HARD_SEEK_INTERVAL_MS = 3800L
    private const val POST_SEEK_SETTLE_MS = 1800L
    private const val MIN_PLL_NUDGE_INTERVAL_MS = 1400L
    private const val SEEK_IN_PROGRESS_TIMEOUT_MS = 4200L
    private const val BUFFERING_TIMEOUT_MS = 8500L
    private const val RENDER_PREROLL_BONUS_MS = 160L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var player: MediaPlayer? = null
    private var outputSurface: Surface? = null
    private var prepared = false
    private var desiredPlaying = false
    private var desiredRate = 1.0f
    private var appliedRate = 1.0f
    private var pendingSeekMs = -1L

    private var seekingInProgress = false
    private var bufferingInProgress = false
    private var seekIssuedAtMs = 0L
    private var lastSeekDurationMs = 420L
    private var bufferingStartedAtMs = 0L
    private var lastSeekCompleteAtMs = 0L
    private var estimatedSeekLeadMs = 700L
    private var lastPllNudgeAtMs = 0L

    private var currentSourceKey = ""
    private var currentLocalUri: Uri? = null
    private var currentResolvedUrl: String = ""
    private var currentIsBundledDemo: Boolean = false
    private var lastAppliedSeekEpoch = -1
    private var lastHardSeekAtMs = 0L
    private var lastDriftLogAtMs = 0L

    private val progressTicker = object : Runnable {
        override fun run() {
            val mp = player
            if (mp != null && prepared) {
                runCatching {
                    val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                    val dur = mp.duration.toLong().coerceAtLeast(0L)
                    SyncState.nativeVideoPositionMs = pos
                    if (dur > 0L) SyncState.nativeVideoDurationMs = dur
                    val playingNow = mp.isPlaying
                    SyncState.nativeVideoPlaying = playingNow
                    SyncState.localVideoPlaying = playingNow
                }
            }
            mainHandler.postDelayed(this, 220L)
        }
    }

    init {
        mainHandler.postDelayed(progressTicker, 300L)
    }

    fun attachSurface(surface: Surface?) {
        mainHandler.post {
            outputSurface = surface
            runCatching {
                player?.setSurface(surface)
            }.onFailure {
                Log.w(SYNC_TAG, "NATIVE_VIDEO_SET_SURFACE_WARN ${it.message}")
            }
            Log.i(SYNC_TAG, "NATIVE_VIDEO_SURFACE_ATTACHED valid=${surface?.isValid == true}")
        }
    }

    /**
     * Probes Android AudioManager for Bluetooth/USB/wired headphones and updates living-room anti-echo state.
     */
    fun refreshAudioRouting(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val hasHeadphones = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
                    else -> false
                }
            }
        }.getOrDefault(false)
        mainHandler.post {
            SyncState.headphonesConnected = hasHeadphones
            applyEffectiveAudioVolumeLocked()
        }
    }

    fun setAudioMode(mode: CinemaAudioMode) {
        mainHandler.post {
            SyncState.cinemaAudioMode = mode
            SyncState.localAudioMuted = (mode == CinemaAudioMode.LOCAL_MUTED)
            applyEffectiveAudioVolumeLocked()
            Log.i(SYNC_TAG, "CINEMA_AUDIO_MODE mode=$mode role=${SyncState.role} muted=${effectiveShouldMute()}")
        }
    }

    fun toggleLocalMute() {
        mainHandler.post {
            SyncState.localAudioMuted = !SyncState.localAudioMuted
            if (SyncState.localAudioMuted) {
                SyncState.cinemaAudioMode = CinemaAudioMode.LOCAL_MUTED
            } else if (SyncState.cinemaAudioMode == CinemaAudioMode.LOCAL_MUTED) {
                SyncState.cinemaAudioMode = CinemaAudioMode.BOTH_HEADPHONES
            }
            applyEffectiveAudioVolumeLocked()
            Log.i(SYNC_TAG, "CINEMA_AUDIO_MUTE muted=${SyncState.localAudioMuted}")
        }
    }

    fun effectiveShouldMute(): Boolean {
        if (SyncState.localAudioMuted) return true
        return when (SyncState.cinemaAudioMode) {
            CinemaAudioMode.LOCAL_MUTED -> true
            CinemaAudioMode.HOST_SPEAKER_ONLY -> SyncState.role == "receiver"
            CinemaAudioMode.BOTH_HEADPHONES -> false
        }
    }

    private fun applyEffectiveAudioVolumeLocked() {
        val mp = player ?: return
        val vol = if (effectiveShouldMute()) 0f else 1f
        runCatching { mp.setVolume(vol, vol) }
    }

    /**
     * Host A: load the bundled 720p H.264+AAC living-room demo instantly (zero internet required!).
     */
    fun loadBundledDemoAsHost(context: Context, title: String = "客厅影院 · 声画同步样片") {
        val appCtx = context.applicationContext
        mainHandler.post {
            SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
            SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
            SyncState.localVideoUri = null
            SyncState.localVideoName = title
            SyncState.nativeVideoTitle = title
            SyncState.nativeVideoMediaId = "bundled-cinema-demo"
            SyncState.nativeVideoRemoteUrl = BUNDLED_DEMO_URI
            SyncState.nativeVideoRemotePath = ""
            SyncState.nativeVideoUploading = false
            SyncState.nativeVideoUploadPercent = -1
            SyncState.nativeVideoRate = 1.0f
            SyncState.nativeVideoSeekEpoch += 1
            SyncState.nativeVideoStatus = "内置样片已就绪"

            desiredPlaying = true
            desiredRate = 1.0f
            pendingSeekMs = 0L
            currentLocalUri = null
            currentResolvedUrl = BUNDLED_DEMO_URI
            currentIsBundledDemo = true
            preparePlayerInternal(appCtx, localUri = null, url = null, isBundledDemo = true, sourceKey = "bundled:demo")
        }
    }

    /**
     * Host A: load a local movie picked via Android SAF (`ACTION_OPEN_DOCUMENT`).
     *   - On Embedded Hub: zero-copy direct HTTP 206 Range streaming (instant start even for 10GB 4K!)
     *   - On External Hub: streams once in background with live % progress indicator.
     */
    fun loadLocalFileAsHost(context: Context, uri: Uri, displayName: String) {
        val appCtx = context.applicationContext
        val mediaId = "local-${UUID.randomUUID().toString().take(8)}"
        mainHandler.post {
            SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
            SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
            SyncState.localVideoUri = uri
            SyncState.localVideoName = displayName
            SyncState.nativeVideoTitle = displayName
            SyncState.nativeVideoMediaId = mediaId
            SyncState.nativeVideoRemoteUrl = ""
            SyncState.nativeVideoRemotePath = ""
            SyncState.nativeVideoRate = 1.0f
            SyncState.nativeVideoSeekEpoch += 1

            desiredPlaying = true
            desiredRate = 1.0f
            pendingSeekMs = 0L
            currentLocalUri = uri
            currentResolvedUrl = ""
            currentIsBundledDemo = false
            preparePlayerInternal(appCtx, localUri = uri, url = null, isBundledDemo = false, sourceKey = "local:$uri")
        }

        val mime = appCtx.contentResolver.getType(uri) ?: "video/mp4"
        val roomId = SyncState.roomId
        val version = SyncState.sessionVersion
        if (SyncState.useEmbeddedHub) {
            // Zero-copy direct streaming straight from Host A's EmbeddedCinemaHub!
            ioScope.launch {
                if (version != SyncState.sessionVersion) return@launch
                EmbeddedCinemaHub.ensureStarted(appCtx)
                val hosted = EmbeddedCinemaHub.registerLocalUriMedia(appCtx, roomId, uri, displayName, mime)
                mainHandler.post {
                    if (version != SyncState.sessionVersion) return@post
                    SyncState.nativeVideoUploading = false
                    SyncState.nativeVideoUploadPercent = -1
                    if (hosted != null && SyncState.nativeVideoMediaId == mediaId) {
                        SyncState.nativeVideoMediaId = hosted.first
                        SyncState.nativeVideoRemotePath = hosted.second
                        SyncState.nativeVideoStatus = "本机影片已就绪 · 通过局域网共享"
                        Log.i(SYNC_TAG, "HOST_LOCAL_DIRECT_STREAM id=${hosted.first} path=${hosted.second}")
                    }
                }
            }
        } else {
            mainHandler.post {
                SyncState.nativeVideoUploading = true
                SyncState.nativeVideoUploadPercent = 0
                SyncState.nativeVideoStatus = "正在准备共享原片 (0%)..."
            }
            val hub = SyncState.hubClient()
            ioScope.launch {
                if (version != SyncState.sessionVersion) return@launch
                val uploaded = hub.uploadMediaFromUri(appCtx, uri, displayName, mime) { pct ->
                    mainHandler.post {
                        if (SyncState.nativeVideoMediaId == mediaId) {
                            SyncState.nativeVideoUploadPercent = pct
                            SyncState.nativeVideoStatus = "正在同步原片至客厅服务 ($pct%)..."
                        }
                    }
                }
                mainHandler.post {
                    if (version != SyncState.sessionVersion) return@post
                    SyncState.nativeVideoUploading = false
                    SyncState.nativeVideoUploadPercent = -1
                    if (uploaded != null && SyncState.nativeVideoMediaId == mediaId) {
                        SyncState.nativeVideoMediaId = uploaded.mediaId
                        SyncState.nativeVideoRemotePath = uploaded.mediaPath
                        SyncState.nativeVideoStatus = "原片已就绪 (${formatBytes(uploaded.sizeBytes)}) · 双端同步硬解"
                        Log.i(SYNC_TAG, "HOST_MEDIA_UPLOADED id=${uploaded.mediaId} path=${uploaded.mediaPath} bytes=${uploaded.sizeBytes}")
                    } else if (SyncState.nativeVideoMediaId == mediaId) {
                        SyncState.nativeVideoStatus = "本机放映中（原片同步失败，请检查网络连接）"
                    }
                }
            }
        }
    }

    /**
     * Host A: load any LAN NAS / WebDAV / HTTP / HLS video URL or Hub-hosted mediaPath.
     */
    fun loadNetworkUrlAsHost(context: Context, rawUrl: String, title: String? = null, hostedMediaPath: String = "") {
        val appCtx = context.applicationContext
        val trimmed = rawUrl.trim()
        if (trimmed == BUNDLED_DEMO_URI) {
            loadBundledDemoAsHost(appCtx, title ?: "客厅影院 · 声画同步样片")
            return
        }
        val effectiveUrl = if (hostedMediaPath.isNotBlank()) {
            SyncState.hubClient().resolveMediaUrl(trimmed, hostedMediaPath)
        } else trimmed
        if (effectiveUrl.isBlank()) return

        val resolvedTitle = title?.takeIf { it.isNotBlank() }
            ?: effectiveUrl.substringAfterLast('/').substringBefore('?').ifBlank { "客厅影片" }
        val mediaId = "url-${effectiveUrl.hashCode().toUInt().toString(16)}"

        mainHandler.post {
            SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
            SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
            if (hostedMediaPath.isBlank()) SyncState.nativeVideoUrlInput = effectiveUrl
            SyncState.localVideoUri = null
            SyncState.localVideoName = resolvedTitle
            SyncState.nativeVideoTitle = resolvedTitle
            SyncState.nativeVideoMediaId = mediaId
            SyncState.nativeVideoRemoteUrl = if (hostedMediaPath.isBlank()) effectiveUrl else ""
            SyncState.nativeVideoRemotePath = hostedMediaPath
            SyncState.nativeVideoUploading = false
            SyncState.nativeVideoUploadPercent = -1
            SyncState.nativeVideoRate = 1.0f
            SyncState.nativeVideoSeekEpoch += 1
            SyncState.nativeVideoStatus = "正在加载影片..."

            desiredPlaying = true
            desiredRate = 1.0f
            pendingSeekMs = 0L
            currentLocalUri = null
            currentResolvedUrl = effectiveUrl
            currentIsBundledDemo = false
            preparePlayerInternal(appCtx, localUri = null, url = effectiveUrl, isBundledDemo = false, sourceKey = "url:$effectiveUrl")
        }
    }

    /**
     * Executes a co-control command sent by Partner B or the Phone/PC Cinema Remote on Host A!
     */
    fun applyCoControlAsHost(context: Context, cmd: MediaControlCommand) {
        val who = cmd.senderName.ifBlank { "同看者" }
        Log.i(SYNC_TAG, "HOST_CO_CONTROL action=${cmd.action} sender=$who delta=${cmd.deltaMs} pos=${cmd.positionMs} title=${cmd.title}")
        when (cmd.action) {
            "toggle" -> {
                togglePlayPause()
                SyncState.showToast(if (desiredPlaying) "${who}恢复了放映" else "${who}暂停了放映")
            }
            "play" -> {
                play()
                SyncState.showToast("${who}继续了放映")
            }
            "pause" -> {
                pause()
                SyncState.showToast("${who}暂停了放映")
            }
            "seek_by" -> {
                seekBy(cmd.deltaMs)
                val sec = cmd.deltaMs / 1000L
                SyncState.showToast(if (sec >= 0) "${who}快进了 ${sec} 秒" else "${who}快退了 ${-sec} 秒")
            }
            "seek_to" -> {
                seekTo(cmd.positionMs, bumpEpoch = true)
                SyncState.showToast("${who}调整了观影进度")
            }
            "set_rate" -> {
                setPlaybackRate(cmd.rate)
                SyncState.showToast(String.format("%s切换至 %.2gx 倍速", who, cmd.rate))
            }
            "load_media" -> {
                val title = cmd.title.ifBlank { "新推送影片" }
                if (cmd.mediaPath.isNotBlank() || cmd.mediaUrl.isNotBlank()) {
                    loadNetworkUrlAsHost(context, cmd.mediaUrl, title, hostedMediaPath = cmd.mediaPath)
                    if (!SyncState.hostScreenActive) {
                        SyncState.issueCommand("minimize_hub")
                        SyncState.issueCommand("cast_wall", argInt = SyncState.preferredWallIndex)
                    }
                    SyncState.showToast("${who}已切换影片：$title")
                }
            }
        }
    }

    fun play() {
        mainHandler.post {
            desiredPlaying = true
            val mp = player ?: return@post
            if (prepared && !mp.isPlaying) {
                runCatching {
                    mp.start()
                    applyPlaybackRateLocked(mp, desiredRate)
                    applyEffectiveAudioVolumeLocked()
                    SyncState.nativeVideoPlaying = true
                    SyncState.localVideoPlaying = true
                }
            }
        }
    }

    fun pause() {
        mainHandler.post {
            desiredPlaying = false
            val mp = player ?: return@post
            if (prepared && mp.isPlaying) {
                runCatching {
                    mp.pause()
                    SyncState.nativeVideoPlaying = false
                    SyncState.localVideoPlaying = false
                }
            }
        }
    }

    fun togglePlayPause() {
        if (desiredPlaying) pause() else play()
    }

    fun seekTo(targetMs: Long, bumpEpoch: Boolean = true) {
        mainHandler.post {
            val mp = player
            val dur = SyncState.nativeVideoDurationMs
            val clamped = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
            if (bumpEpoch) {
                SyncState.nativeVideoSeekEpoch += 1
            }
            SyncState.nativeVideoPositionMs = clamped
            if (mp != null && prepared) {
                seekingInProgress = true
                seekIssuedAtMs = SystemClock.elapsedRealtime()
                runCatching {
                    mp.seekTo(clamped, MediaPlayer.SEEK_CLOSEST)
                }.onFailure {
                    runCatching { mp.seekTo(clamped.toInt()) }
                }
            } else {
                pendingSeekMs = clamped
            }
            Log.i(SYNC_TAG, "NATIVE_VIDEO_SEEK pos=${clamped}ms epoch=${SyncState.nativeVideoSeekEpoch}")
        }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(SyncState.nativeVideoPositionMs + deltaMs, bumpEpoch = true)
    }

    fun restart() {
        seekTo(0L, bumpEpoch = true)
        play()
    }

    fun setPlaybackRate(rate: Float) {
        val safeRate = rate.coerceIn(0.5f, 2.0f)
        mainHandler.post {
            desiredRate = safeRate
            SyncState.nativeVideoRate = safeRate
            val mp = player
            if (mp != null && prepared && mp.isPlaying) {
                applyPlaybackRateLocked(mp, safeRate)
            }
            Log.i(SYNC_TAG, "NATIVE_VIDEO_RATE rate=$safeRate")
        }
    }

    fun cyclePlaybackRate() {
        val presets = listOf(0.75f, 1.0f, 1.25f, 1.5f)
        val idx = presets.indexOfFirst { abs(it - SyncState.nativeVideoRate) < 0.05f }
        val next = presets[(idx + 1) % presets.size]
        setPlaybackRate(next)
    }

    fun snapshotHostMediaSync(active: Boolean): MediaSyncState {
        val mp = player
        val pos = if (mp != null && prepared) {
            runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(SyncState.nativeVideoPositionMs)
        } else SyncState.nativeVideoPositionMs
        val dur = if (mp != null && prepared) {
            runCatching { mp.duration.toLong().coerceAtLeast(0L) }.getOrDefault(SyncState.nativeVideoDurationMs)
        } else SyncState.nativeVideoDurationMs
        val isPlayingNow = if (mp != null && prepared) {
            runCatching { mp.isPlaying }.getOrDefault(desiredPlaying)
        } else desiredPlaying

        return MediaSyncState(
            active = active && (SyncState.nativeVideoRemoteUrl.isNotBlank() || SyncState.nativeVideoRemotePath.isNotBlank()),
            mediaId = SyncState.nativeVideoMediaId,
            mediaUrl = SyncState.nativeVideoRemoteUrl,
            mediaPath = SyncState.nativeVideoRemotePath,
            title = SyncState.nativeVideoTitle,
            playing = active && isPlayingNow,
            positionMs = pos,
            durationMs = dur,
            playbackRate = SyncState.nativeVideoRate,
            seekEpoch = SyncState.nativeVideoSeekEpoch,
            videoWidth = SyncState.nativeVideoWidth,
            videoHeight = SyncState.nativeVideoHeight,
            allowCoControl = SyncState.allowPartnerCoControl,
            cinemaDimLevel = SyncState.cinemaDimLevel.name
        )
    }

    /**
     * Viewer B: decodes the exact same movie locally and locks clock to Host A with dual-stage PLL sync!
     */
    fun applyRemoteSyncAsViewer(context: Context, hub: HubClient, envelope: MediaSyncEnvelope) {
        val remote = envelope.state
        val version = SyncState.sessionVersion
        mainHandler.post {
            if (version != SyncState.sessionVersion || !SyncState.hostAlive) return@post
            SyncState.remoteMediaSync = remote
            if (remote == null || !remote.active) {
                if (currentSourceKey.startsWith("viewer:")) pause()
                return@post
            }

            SyncState.remoteAllowCoControl = remote.allowCoControl
            runCatching { CinemaDimLevel.valueOf(remote.cinemaDimLevel) }.getOrNull()?.let { dim ->
                SyncState.cinemaDimLevel = dim
            }

            val resolvedUrl = hub.resolveMediaUrl(remote.mediaUrl, remote.mediaPath)
            if (resolvedUrl.isBlank()) {
                SyncState.nativeVideoStatus = "等待放映端准备好影片..."
                return@post
            }
            val isBundled = resolvedUrl == BUNDLED_DEMO_URI || remote.mediaId == "bundled-cinema-demo"

            val elapsedSincePublishMs = ((envelope.serverNowMs - remote.publishedHubMs).coerceAtLeast(0L)) +
                (envelope.rttMs / 2L)
            val rawExpected = remote.positionMs +
                if (remote.playing) (elapsedSincePublishMs * remote.playbackRate).toLong() else 0L
            val durForWrap = remote.durationMs.takeIf { it > 0L } ?: SyncState.nativeVideoDurationMs
            val expectedPosMs = CinemaClockSyncMath.wrapPositionMs(rawExpected, durForWrap)

            SyncState.nativeVideoTitle = remote.title
            if (remote.durationMs > 0L) SyncState.nativeVideoDurationMs = remote.durationMs
            if (remote.videoWidth > 32 && remote.videoHeight > 32) {
                SyncState.nativeVideoWidth = remote.videoWidth
                SyncState.nativeVideoHeight = remote.videoHeight
            }
            SyncState.nativeVideoRate = remote.playbackRate
            desiredPlaying = remote.playing
            desiredRate = remote.playbackRate

            val targetKey = "viewer:${remote.mediaId}:$resolvedUrl"
            if (currentSourceKey != targetKey || player == null) {
                currentLocalUri = null
                currentResolvedUrl = resolvedUrl
                currentIsBundledDemo = isBundled
                pendingSeekMs = expectedPosMs
                lastAppliedSeekEpoch = remote.seekEpoch
                estimatedSeekLeadMs = if (isBundled) 220L else 680L
                SyncState.nativeVideoStatus = "正在准备同步放映..."
                preparePlayerInternal(
                    context.applicationContext,
                    localUri = null,
                    url = if (isBundled) null else resolvedUrl,
                    isBundledDemo = isBundled,
                    sourceKey = targetKey
                )
                return@post
            }

            val mp = player ?: return@post
            if (!prepared) {
                pendingSeekMs = expectedPosMs
                return@post
            }

            applyEffectiveAudioVolumeLocked()

            val now = SystemClock.elapsedRealtime()
            val explicitSeek = remote.seekEpoch != lastAppliedSeekEpoch

            if (seekingInProgress && !explicitSeek) {
                if ((now - seekIssuedAtMs) < SEEK_IN_PROGRESS_TIMEOUT_MS) {
                    val curLocal = runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(SyncState.nativeVideoPositionMs)
                    SyncState.nativeVideoPositionMs = curLocal
                    SyncState.nativeVideoStatus = "正在对齐观影进度..."
                    return@post
                } else {
                    seekingInProgress = false
                }
            }
            if (bufferingInProgress && !explicitSeek) {
                if ((now - bufferingStartedAtMs) < BUFFERING_TIMEOUT_MS) {
                    val curLocal = runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(SyncState.nativeVideoPositionMs)
                    SyncState.nativeVideoPositionMs = curLocal
                    SyncState.nativeVideoStatus = "正在缓冲影片流..."
                    return@post
                } else {
                    bufferingInProgress = false
                }
            }

            // 1. Play/Pause alignment
            val currentlyPlaying = runCatching { mp.isPlaying }.getOrDefault(false)
            if (remote.playing && !currentlyPlaying) {
                runCatching {
                    mp.start()
                    if (abs(remote.playbackRate - appliedRate) > 0.008f) {
                        applyPlaybackRateLocked(mp, remote.playbackRate)
                    }
                    applyEffectiveAudioVolumeLocked()
                }
            } else if (!remote.playing && currentlyPlaying) {
                runCatching { mp.pause() }
            }

            // 2. Dual-Stage PLL Drift Control
            val localPosMs = runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(0L)
            val driftMs = CinemaClockSyncMath.circularDriftMs(expectedPosMs, localPosMs, durForWrap)
            SyncState.nativeVideoDriftMs = driftMs
            SyncState.nativeVideoPositionMs = localPosMs
            SyncState.nativeVideoPllLocked = abs(driftMs) <= CinemaClockSyncMath.LOCK_DEADBAND_MS

            val postSeekReady = (now - lastSeekCompleteAtMs) >= POST_SEEK_SETTLE_MS
            val needHardSeek = explicitSeek ||
                (!remote.playing && abs(driftMs) > PAUSED_SEEK_THRESHOLD_MS) ||
                (remote.playing && postSeekReady && abs(driftMs) > CinemaClockSyncMath.HARD_SEEK_THRESHOLD_MS &&
                    (now - lastHardSeekAtMs) >= MIN_HARD_SEEK_INTERVAL_MS)

            if (needHardSeek) {
                lastAppliedSeekEpoch = remote.seekEpoch
                lastHardSeekAtMs = now
                seekingInProgress = true
                seekIssuedAtMs = now
                val leadMs = if (remote.playing) {
                    ((estimatedSeekLeadMs + RENDER_PREROLL_BONUS_MS) * remote.playbackRate).toLong()
                } else 0L
                val seekTarget = CinemaClockSyncMath.wrapPositionMs(expectedPosMs + leadMs, durForWrap)
                runCatching {
                    mp.seekTo(seekTarget, MediaPlayer.SEEK_CLOSEST)
                }.onFailure {
                    runCatching { mp.seekTo(seekTarget.toInt()) }
                }
                Log.i(
                    SYNC_TAG,
                    "VIEWER_VIDEO_HARD_SYNC expected=${expectedPosMs}ms target=${seekTarget}ms lead=${leadMs}ms " +
                        "local=${localPosMs}ms drift=${driftMs}ms explicit=$explicitSeek rtt=${envelope.rttMs}ms"
                )
            } else if (remote.playing && postSeekReady) {
                val targetRate = CinemaClockSyncMath.computePllTargetRate(remote.playbackRate, driftMs)
                if (abs(targetRate - appliedRate) >= 0.008f && (now - lastPllNudgeAtMs) >= MIN_PLL_NUDGE_INTERVAL_MS) {
                    lastPllNudgeAtMs = now
                    applyPlaybackRateLocked(mp, targetRate)
                }
                if ((now - lastDriftLogAtMs) >= 1500L) {
                    lastDriftLogAtMs = now
                    Log.i(
                        SYNC_TAG,
                        "VIEWER_VIDEO_SYNC_PLL expected=${expectedPosMs}ms local=${localPosMs}ms " +
                            "drift=${driftMs}ms locked=${SyncState.nativeVideoPllLocked} rate=${String.format("%.3f", appliedRate)}x"
                    )
                }
            }

            SyncState.nativeVideoStatus = when {
                !remote.playing -> "放映端已暂停"
                SyncState.nativeVideoPllLocked -> "声画已精准锁定"
                abs(driftMs) <= 150L -> "正在平滑微调同步 (${if (driftMs >= 0) "+" else ""}${driftMs}ms)"
                else -> "正在同步观影进度 (${if (driftMs >= 0) "+" else ""}${driftMs}ms)"
            }
        }
    }

    /**
     * Non-blocking IO coroutine snapshot for Viewer B's Clone "冻结画面" feature!
     * Never blocks the UI or SpatialView render thread.
     */
    suspend fun extractCurrentFrameSnapshotAsync(context: Context): Bitmap? = withContext(Dispatchers.IO) {
        val posUs = (SyncState.nativeVideoPositionMs * 1000L).coerceAtLeast(0L)
        val uri = currentLocalUri
        val url = currentResolvedUrl
        val isBundled = currentIsBundledDemo
        val retriever = MediaMetadataRetriever()
        try {
            when {
                isBundled -> {
                    context.resources.openRawResourceFd(R.raw.cinema_demo).use { afd ->
                        retriever.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                }
                uri != null -> retriever.setDataSource(context, uri)
                url.isNotBlank() && url != BUNDLED_DEMO_URI -> retriever.setDataSource(url, emptyMap())
                else -> return@withContext null
            }
            retriever.getFrameAtTime(posUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(posUs)
        } catch (t: Throwable) {
            Log.w(SYNC_TAG, "NATIVE_VIDEO_SNAPSHOT_WARN ${t.message}")
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun stopAndRelease() {
        mainHandler.post {
            releasePlayerInternal()
            currentSourceKey = ""
            currentLocalUri = null
            currentResolvedUrl = ""
            currentIsBundledDemo = false
            desiredPlaying = false
            SyncState.nativeVideoPrepared = false
            SyncState.nativeVideoPlaying = false
            SyncState.localVideoPlaying = false
            SyncState.nativeVideoPositionMs = 0L
        }
    }

    private fun preparePlayerInternal(
        context: Context,
        localUri: Uri?,
        url: String?,
        isBundledDemo: Boolean,
        sourceKey: String
    ) {
        releasePlayerInternal()
        currentSourceKey = sourceKey
        prepared = false
        appliedRate = 1.0f
        seekingInProgress = false
        bufferingInProgress = false
        seekIssuedAtMs = 0L
        lastSeekCompleteAtMs = 0L
        SyncState.nativeVideoPrepared = false

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                isLooping = true
                outputSurface?.let { surf ->
                    if (surf.isValid) setSurface(surf)
                }
                setOnVideoSizeChangedListener { _, w, h ->
                    if (w > 32 && h > 32) {
                        SyncState.nativeVideoWidth = w
                        SyncState.nativeVideoHeight = h
                        Log.i(SYNC_TAG, "NATIVE_VIDEO_SIZE ${w}x${h}")
                    }
                }
                setOnInfoListener { _, what, _ ->
                    when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                            bufferingInProgress = true
                            bufferingStartedAtMs = SystemClock.elapsedRealtime()
                        }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END,
                        MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                            val now = SystemClock.elapsedRealtime()
                            if (bufferingInProgress && bufferingStartedAtMs > 0L) {
                                val bufferPauseMs = (now - bufferingStartedAtMs).coerceIn(0L, 3000L)
                                if (seekIssuedAtMs > 0L && (now - seekIssuedAtMs) < 5000L) {
                                    val observedLead = (lastSeekDurationMs + bufferPauseMs).coerceIn(180L, 2600L)
                                    estimatedSeekLeadMs = ((estimatedSeekLeadMs * 50L + observedLead * 50L) / 100L)
                                        .coerceIn(180L, 2600L)
                                }
                            }
                            bufferingInProgress = false
                            lastSeekCompleteAtMs = now
                        }
                    }
                    false
                }
                setOnSeekCompleteListener { readyPlayer ->
                    if (player !== readyPlayer) return@setOnSeekCompleteListener
                    val now = SystemClock.elapsedRealtime()
                    if (seekIssuedAtMs > 0L) {
                        lastSeekDurationMs = (now - seekIssuedAtMs).coerceIn(80L, 2400L)
                        estimatedSeekLeadMs = ((estimatedSeekLeadMs * 60L + lastSeekDurationMs * 40L) / 100L)
                            .coerceIn(120L, 2400L)
                    }
                    seekingInProgress = false
                    lastSeekCompleteAtMs = now
                    val posNow = runCatching { readyPlayer.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(0L)
                    SyncState.nativeVideoPositionMs = posNow
                    if (desiredPlaying) {
                        runCatching {
                            if (!readyPlayer.isPlaying) readyPlayer.start()
                            if (abs(desiredRate - appliedRate) > 0.008f) {
                                applyPlaybackRateLocked(readyPlayer, desiredRate)
                            }
                            applyEffectiveAudioVolumeLocked()
                            SyncState.nativeVideoPlaying = true
                            SyncState.localVideoPlaying = true
                        }
                    }
                    Log.i(SYNC_TAG, "NATIVE_VIDEO_SEEK_COMPLETE pos=${posNow}ms leadEst=${estimatedSeekLeadMs}ms playing=${readyPlayer.isPlaying}")
                }
                setOnPreparedListener { readyPlayer ->
                    if (player !== readyPlayer) return@setOnPreparedListener
                    prepared = true
                    appliedRate = 1.0f
                    SyncState.nativeVideoPrepared = true
                    val dur = readyPlayer.duration.toLong().coerceAtLeast(0L)
                    if (dur > 0L) SyncState.nativeVideoDurationMs = dur
                    val vw = readyPlayer.videoWidth
                    val vh = readyPlayer.videoHeight
                    if (vw > 32 && vh > 32) {
                        SyncState.nativeVideoWidth = vw
                        SyncState.nativeVideoHeight = vh
                    }
                    outputSurface?.let { surf ->
                        if (surf.isValid) readyPlayer.setSurface(surf)
                    }
                    applyEffectiveAudioVolumeLocked()
                    if (pendingSeekMs > 0L) {
                        val leadMs = if (desiredPlaying) {
                            ((estimatedSeekLeadMs + RENDER_PREROLL_BONUS_MS) * desiredRate).toLong()
                        } else 0L
                        val seekTarget = CinemaClockSyncMath.wrapPositionMs(pendingSeekMs + leadMs, dur)
                        pendingSeekMs = -1L
                        seekingInProgress = true
                        seekIssuedAtMs = SystemClock.elapsedRealtime()
                        runCatching {
                            readyPlayer.seekTo(seekTarget, MediaPlayer.SEEK_CLOSEST)
                        }.onFailure {
                            runCatching { readyPlayer.seekTo(seekTarget.toInt()) }
                        }
                    } else if (desiredPlaying) {
                        readyPlayer.start()
                        if (abs(desiredRate - appliedRate) > 0.008f) {
                            applyPlaybackRateLocked(readyPlayer, desiredRate)
                        }
                        SyncState.nativeVideoPlaying = true
                        SyncState.localVideoPlaying = true
                    } else {
                        SyncState.nativeVideoPlaying = false
                        SyncState.localVideoPlaying = false
                    }
                    if (SyncState.role == "sender" && !SyncState.nativeVideoUploading) {
                        SyncState.nativeVideoStatus = "放映就绪 · ${vw}×${vh}"
                    }
                    Log.i(SYNC_TAG, "NATIVE_VIDEO_PREPARED key=$sourceKey size=${vw}x${vh} dur=${dur}ms playing=$desiredPlaying")
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(SYNC_TAG, "NATIVE_VIDEO_ERR what=$what extra=$extra key=$sourceKey")
                    prepared = false
                    seekingInProgress = false
                    bufferingInProgress = false
                    SyncState.nativeVideoPrepared = false
                    SyncState.nativeVideoPlaying = false
                    SyncState.localVideoPlaying = false
                    SyncState.nativeVideoStatus = "影片加载失败，请检查链接或格式"
                    true
                }
                when {
                    isBundledDemo -> {
                        context.resources.openRawResourceFd(R.raw.cinema_demo).use { afd ->
                            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                        }
                    }
                    localUri != null -> setDataSource(context, localUri)
                    !url.isNullOrBlank() -> setDataSource(url)
                    else -> throw IllegalArgumentException("No video source provided")
                }
                prepareAsync()
            }
            player = mp
            Log.i(SYNC_TAG, "NATIVE_VIDEO_PREPARE_ASYNC key=$sourceKey")
        } catch (t: Throwable) {
            Log.e(SYNC_TAG, "NATIVE_VIDEO_INIT_ERR ${t.message}", t)
            SyncState.nativeVideoStatus = "无法播放此影片：${t.message}"
        }
    }

    private fun applyPlaybackRateLocked(mp: MediaPlayer, speed: Float) {
        val safe = speed.coerceIn(0.5f, 2.0f)
        if (abs(safe - appliedRate) < 0.005f) return
        runCatching {
            val params = mp.playbackParams
            params.speed = safe
            mp.playbackParams = params
            appliedRate = safe
        }.onFailure {
            Log.w(SYNC_TAG, "NATIVE_VIDEO_RATE_WARN speed=$safe err=${it.message}")
        }
    }

    private fun releasePlayerInternal() {
        prepared = false
        appliedRate = 1.0f
        seekingInProgress = false
        bufferingInProgress = false
        val old = player
        player = null
        if (old != null) {
            runCatching { old.setSurface(null) }
            runCatching { old.stop() }
            runCatching { old.release() }
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / (1024f * 1024f))
        bytes >= 1024 -> String.format("%.0f KB", bytes / 1024f)
        else -> "$bytes B"
    }
}
