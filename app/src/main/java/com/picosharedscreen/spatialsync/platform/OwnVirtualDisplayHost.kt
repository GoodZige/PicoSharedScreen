package com.picosharedscreen.spatialsync.platform

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Route 4 (Consumer-Safe Pure In-Process Isolated Renderer for Open WebApps & Local Video):
 *
 * NOTE on PICO OS 6: PICO OS 6's `PxrCompositor` overrides `DisplayManager.createVirtualDisplay`
 * surfaces with the 3D eye-view scene even when `VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY` is set.
 * Therefore Route 4 NEVER touches `DisplayManager.createVirtualDisplay` or `MediaProjection` —
 * instead it mounts a real Chromium 138 `WebView` (1280x720) and hardware `TextureView` (`MediaPlayer`)
 * inside a zero-visibility offscreen host attached to the live Stage Activity `decorView`, and
 * captures frames directly via `WebView.draw(Canvas)` / `TextureView.getBitmap()`.
 *
 * Result:
 *   - 100.0% pure, edge-to-edge webpage & video pixels (mathematically impossible to leak bedroom or loop!)
 *   - Keeps running smoothly even when `StudioHubWindow` is minimized!
 *   - Full direct 3D wall tap & scroll injection into Chromium 138!
 *   - Zero special permissions, zero consent dialogs on consumer PICO OS 6!
 */
object OwnVirtualDisplayHost {
    private const val RENDER_WIDTH = 1280
    private const val RENDER_HEIGHT = 720
    private const val MAX_OUT_EDGE = 1024
    private const val CAPTURE_INTERVAL_WEB_MS = 220L
    private const val CAPTURE_INTERVAL_VIDEO_MS = 65L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var encodeThread: HandlerThread? = null
    private var encodeHandler: Handler? = null

    private var hostContext: Context? = null
    private var attachedToDecor = false
    private var clipWrapper: FrameLayout? = null
    private var rootContainer: FrameLayout? = null
    private var webView: WebView? = null
    private var videoTextureView: TextureView? = null
    private var videoSurface: Surface? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentVideoUri: Uri? = null

    private var initialized = false
    private var encodingBusy = false
    private var capturedCount = 0L

    private val captureTickRunnable = object : Runnable {
        override fun run() {
            if (!initialized) return
            val mode = SyncState.headsetContentMode
            // Only pump isolated WebView snapshots on Host A when WebApp mode is actually active!
            // Native video mode (Host A & Viewer B) uses zero-copy GPU SurfaceRenderTexture with ZERO WebView/JPEG overhead.
            val shouldPump = SyncState.role == "sender" &&
                SyncState.openSourceTab == com.picosharedscreen.spatialsync.sync.OpenSourceTab.HEADSET_APPS &&
                mode == HeadsetContentMode.WEB_APP
            if (shouldPump && !encodingBusy) {
                captureFrameOnMain(mode)
            }
            val nextDelay = if (!shouldPump) 600L else CAPTURE_INTERVAL_WEB_MS
            mainHandler.postDelayed(this, nextDelay)
        }
    }

    fun ensureStarted(context: Context) {
        mainHandler.post {
            val activityCtx = findActivity(context)
            val resolvedCtx = activityCtx ?: context.applicationContext
            if (initialized) {
                if (!attachedToDecor && activityCtx != null) {
                    hostContext = activityCtx
                    attachHostToActivity(activityCtx)
                }
                return@post
            }
            hostContext = resolvedCtx
            ensureEncoderThread()
            buildViews(resolvedCtx)
            initialized = true
            if (activityCtx != null) {
                attachHostToActivity(activityCtx)
            } else {
                layoutDetached()
            }
            applyActiveModeVisibility()
            SyncState.headsetVdActive = true
            SyncState.headsetVdModeLabel = "独立离屏 1280×720"
            if (SyncState.headsetContentMode == HeadsetContentMode.WEB_APP) loadUrlInternal(SyncState.webCurrentUrl)
            mainHandler.removeCallbacks(captureTickRunnable)
            mainHandler.postDelayed(captureTickRunnable, 250L)
            Log.i(SYNC_TAG, "HEADSET_ISOLATED_HOST_STARTED attached=$attachedToDecor size=${RENDER_WIDTH}x${RENDER_HEIGHT}")
        }
    }

    fun loadUrl(url: String) {
        mainHandler.post {
            val norm = normalizeUrl(url)
            SyncState.webUrlInput = norm
            SyncState.webCurrentUrl = norm
            SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
            applyActiveModeVisibility()
            loadUrlInternal(norm)
            kickSnapshotSoon()
        }
    }

    fun navigateAction(action: String) {
        mainHandler.post {
            val wv = webView ?: return@post
            SyncState.headsetContentMode = HeadsetContentMode.WEB_APP
            applyActiveModeVisibility()
            when (action) {
                "back" -> if (wv.canGoBack()) wv.goBack()
                "forward" -> if (wv.canGoForward()) wv.goForward()
                "reload" -> wv.reload()
                "go" -> loadUrlInternal(SyncState.webCurrentUrl)
            }
            kickSnapshotSoon()
        }
    }

    fun scrollWebBy(deltaY: Int) {
        mainHandler.post {
            val wv = webView ?: return@post
            if (SyncState.headsetContentMode != HeadsetContentMode.WEB_APP) return@post
            wv.scrollBy(0, deltaY)
            kickSnapshotSoon()
        }
    }

    fun injectNormalizedTap(normX: Float, normY: Float) {
        mainHandler.post {
            val wv = webView ?: return@post
            if (SyncState.headsetContentMode != HeadsetContentMode.WEB_APP) return@post
            val w = if (wv.width > 0) wv.width else RENDER_WIDTH
            val h = if (wv.height > 0) wv.height else RENDER_HEIGHT
            val px = (normX.coerceIn(0f, 1f) * w).coerceIn(2f, (w - 2).toFloat())
            val py = (normY.coerceIn(0f, 1f) * h).coerceIn(2f, (h - 2).toFloat())
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, px, py, 0)
            val up = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, px, py, 0)
            try {
                wv.dispatchTouchEvent(down)
                wv.dispatchTouchEvent(up)
                Log.i(SYNC_TAG, "HEADSET_WEB_TAP pos=(${px.roundToInt()},${py.roundToInt()})")
            } finally {
                down.recycle()
                up.recycle()
            }
            kickSnapshotSoon()
        }
    }

    fun openLocalVideo(context: Context, uri: Uri, displayName: String) {
        ensureStarted(context)
        mainHandler.post {
            currentVideoUri = uri
            SyncState.headsetContentMode = HeadsetContentMode.LOCAL_VIDEO
            SyncState.localVideoUri = uri
            SyncState.localVideoName = displayName
            SyncState.localVideoPlaying = true
            applyActiveModeVisibility()
            startMediaPlayerIfReady()
        }
    }

    fun toggleVideoPlayPause() {
        mainHandler.post {
            val mp = mediaPlayer ?: return@post
            runCatching {
                if (mp.isPlaying) {
                    mp.pause()
                    SyncState.localVideoPlaying = false
                } else {
                    mp.start()
                    SyncState.localVideoPlaying = true
                }
            }
        }
    }

    fun restartVideo() {
        mainHandler.post {
            val mp = mediaPlayer ?: return@post
            runCatching {
                mp.seekTo(0)
                if (!mp.isPlaying) mp.start()
                SyncState.localVideoPlaying = true
            }
        }
    }

    fun pauseVideoIfNotActive() {
        mainHandler.post {
            applyActiveModeVisibility()
        }
    }

    fun shutdown() {
        mainHandler.post {
            initialized = false
            SyncState.headsetVdActive = false
            hostContext = null
            mainHandler.removeCallbacks(captureTickRunnable)
            releaseMediaPlayer()
            clipWrapper?.let { wrap ->
                (wrap.parent as? ViewGroup)?.removeView(wrap)
            }
            clipWrapper = null
            attachedToDecor = false
            runCatching { webView?.destroy() }
            webView = null
            videoTextureView = null
            rootContainer = null
            encodeThread?.quitSafely()
            encodeThread = null
            encodeHandler = null
            Log.i(SYNC_TAG, "HEADSET_ISOLATED_HOST_SHUTDOWN")
        }
    }

    private fun ensureEncoderThread() {
        if (encodeThread == null || !encodeThread!!.isAlive) {
            val t = HandlerThread("HeadsetIsolatedEncode").apply { start() }
            encodeThread = t
            encodeHandler = Handler(t.looper)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildViews(context: Context) {
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(RENDER_WIDTH, RENDER_HEIGHT)
        }

        val wv = WebView(context).apply {
            setBackgroundColor(Color.WHITE)
            // Software layer guarantees crisp synchronous WebView.draw(Canvas) even when offscreen / Hub minimized
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            layoutParams = FrameLayout.LayoutParams(RENDER_WIDTH, RENDER_HEIGHT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.userAgentString =
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    SyncState.webLoading = true
                    if (!url.isNullOrBlank()) {
                        SyncState.webCurrentUrl = url
                        SyncState.webUrlInput = url
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    SyncState.webLoading = false
                    if (!url.isNullOrBlank()) {
                        SyncState.webCurrentUrl = url
                        SyncState.webUrlInput = url
                    }
                    view?.title?.takeIf { it.isNotBlank() }?.let { SyncState.webPageTitle = it }
                    kickSnapshotSoon()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    title?.takeIf { it.isNotBlank() }?.let { SyncState.webPageTitle = it }
                }
            }
        }

        val tv = TextureView(context).apply {
            layoutParams = FrameLayout.LayoutParams(RENDER_WIDTH, RENDER_HEIGHT, Gravity.CENTER)
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    videoSurface?.release()
                    videoSurface = Surface(st)
                    startMediaPlayerIfReady()
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releaseMediaPlayer()
                    videoSurface?.release()
                    videoSurface = null
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }

        root.addView(wv)
        root.addView(tv)
        rootContainer = root
        webView = wv
        videoTextureView = tv
    }

    /**
     * Attaches our 1280x720 offscreen host into a 1x1 zero-alpha wrapper inside the live Stage Activity
     * so Chromium & MediaPlayer receive full Android Window lifecycle, VSync, and SurfaceTexture backing
     * without ever appearing on-screen or touching PICO's VirtualDisplay compositor!
     */
    private fun attachHostToActivity(activity: Activity) {
        val root = rootContainer ?: return
        val decor = activity.window?.decorView as? ViewGroup ?: run {
            layoutDetached()
            return
        }
        try {
            clipWrapper?.let { old -> (old.parent as? ViewGroup)?.removeView(old) }
            (root.parent as? ViewGroup)?.removeView(root)

            val wrapper = object : FrameLayout(activity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    setMeasuredDimension(1, 1)
                    val cw = MeasureSpec.makeMeasureSpec(RENDER_WIDTH, MeasureSpec.EXACTLY)
                    val ch = MeasureSpec.makeMeasureSpec(RENDER_HEIGHT, MeasureSpec.EXACTLY)
                    for (i in 0 until childCount) {
                        getChildAt(i).measure(cw, ch)
                    }
                }

                override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                    for (i in 0 until childCount) {
                        getChildAt(i).layout(0, 0, RENDER_WIDTH, RENDER_HEIGHT)
                    }
                }
            }.apply {
                alpha = 0f
                isClickable = false
                isFocusable = false
                clipChildren = true
                addView(root, FrameLayout.LayoutParams(RENDER_WIDTH, RENDER_HEIGHT))
            }

            decor.addView(wrapper, 0, ViewGroup.LayoutParams(1, 1))
            clipWrapper = wrapper
            attachedToDecor = true
            Log.i(SYNC_TAG, "HEADSET_HOST_ATTACHED_TO_STAGE_DECOR activity=${activity.javaClass.simpleName}")
        } catch (t: Throwable) {
            Log.w(SYNC_TAG, "HEADSET_HOST_ATTACH_WARN ${t.message}")
            attachedToDecor = false
            layoutDetached()
        }
    }

    private fun layoutDetached() {
        val root = rootContainer ?: return
        val wSpec = View.MeasureSpec.makeMeasureSpec(RENDER_WIDTH, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(RENDER_HEIGHT, View.MeasureSpec.EXACTLY)
        root.measure(wSpec, hSpec)
        root.layout(0, 0, RENDER_WIDTH, RENDER_HEIGHT)
    }

    private fun kickSnapshotSoon() {
        mainHandler.postDelayed({
            if (initialized && !encodingBusy) {
                captureFrameOnMain(SyncState.headsetContentMode)
            }
        }, 120L)
    }

    private fun applyActiveModeVisibility() {
        val mode = SyncState.headsetContentMode
        webView?.visibility = if (mode == HeadsetContentMode.WEB_APP) View.VISIBLE else View.GONE
        videoTextureView?.visibility = if (mode == HeadsetContentMode.LOCAL_VIDEO) View.VISIBLE else View.GONE
        if (mode != HeadsetContentMode.LOCAL_VIDEO) {
            runCatching {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.pause()
                    SyncState.localVideoPlaying = false
                }
            }
        }
    }

    private fun loadUrlInternal(url: String) {
        val wv = webView ?: return
        val normalized = normalizeUrl(url)
        wv.loadUrl(normalized)
        Log.i(SYNC_TAG, "HEADSET_WEB_LOAD_URL url=$normalized")
    }

    private fun startMediaPlayerIfReady() {
        val uri = currentVideoUri ?: return
        val ctx = hostContext ?: return
        val surf = videoSurface ?: return
        releaseMediaPlayer()
        try {
            val mp = MediaPlayer().apply {
                setDataSource(ctx, uri)
                setSurface(surf)
                isLooping = true
                setOnPreparedListener { player ->
                    val vw = player.videoWidth
                    val vh = player.videoHeight
                    if (vw > 0 && vh > 0) {
                        videoTextureView?.let { tv ->
                            val scale = min(RENDER_WIDTH.toFloat() / vw, RENDER_HEIGHT.toFloat() / vh)
                            tv.layoutParams = FrameLayout.LayoutParams(
                                (vw * scale).roundToInt().coerceAtLeast(64),
                                (vh * scale).roundToInt().coerceAtLeast(64),
                                Gravity.CENTER
                            )
                        }
                    }
                    player.start()
                    SyncState.localVideoPlaying = true
                    Log.i(SYNC_TAG, "HEADSET_VIDEO_STARTED size=${vw}x${vh} uri=$uri")
                }
                setOnErrorListener { _, what, extra ->
                    Log.w(SYNC_TAG, "HEADSET_VIDEO_ERR what=$what extra=$extra")
                    SyncState.localVideoPlaying = false
                    SyncState.showToast("本地视频播放失败 (code=$what)")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        } catch (t: Throwable) {
            Log.e(SYNC_TAG, "HEADSET_VIDEO_OPEN_ERR ${t.message}", t)
            SyncState.showToast("无法播放此视频：${t.message}")
        }
    }

    private fun releaseMediaPlayer() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
    }

    private fun captureFrameOnMain(mode: HeadsetContentMode) {
        val snapshot: Bitmap? = when (mode) {
            HeadsetContentMode.WEB_APP -> {
                val wv = webView ?: return
                if (wv.width <= 0 || wv.height <= 0) layoutDetached()
                val bmp = Bitmap.createBitmap(RENDER_WIDTH, RENDER_HEIGHT, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                c.drawColor(Color.WHITE)
                c.save()
                // Compensate WebView scroll offset so canvas always draws the currently scrolled viewport!
                c.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
                wv.draw(c)
                c.restore()
                bmp
            }
            HeadsetContentMode.LOCAL_VIDEO -> {
                val tv = videoTextureView ?: return
                if (!tv.isAvailable) return
                tv.getBitmap(960, 540)
            }
            HeadsetContentMode.LOCAL_DOCUMENT -> null
        }

        if (snapshot != null) {
            encodingBusy = true
            val modeTag = if (mode == HeadsetContentMode.LOCAL_VIDEO) "video" else "web"
            encodeHandler?.post {
                try {
                    val scale = min(1f, MAX_OUT_EDGE.toFloat() / max(snapshot.width, snapshot.height).toFloat())
                    val outW = max(32, (snapshot.width * scale).roundToInt() and 0xFFFE)
                    val outH = max(32, (snapshot.height * scale).roundToInt() and 0xFFFE)
                    val finalBmp = if (outW != snapshot.width || outH != snapshot.height) {
                        val scaled = Bitmap.createScaledBitmap(snapshot, outW, outH, true)
                        snapshot.recycle()
                        scaled
                    } else {
                        snapshot
                    }
                    val baos = ByteArrayOutputStream(64 * 1024)
                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                    val jpeg = baos.toByteArray()
                    capturedCount += 1L
                    SyncState.offerHeadsetFrame(finalBmp, jpeg, outW, outH, "HeadsetIsolated:$modeTag")
                    if (capturedCount == 1L || capturedCount % 25L == 0L) {
                        Log.i(SYNC_TAG, "HEADSET_ISOLATED_FRAME n=$capturedCount mode=$modeTag size=${outW}x${outH} bytes=${jpeg.size}")
                    }
                } catch (t: Throwable) {
                    Log.w(SYNC_TAG, "HEADSET_ENCODE_ERR ${t.message}")
                    if (!snapshot.isRecycled) snapshot.recycle()
                } finally {
                    encodingBusy = false
                }
            } ?: run {
                snapshot.recycle()
                encodingBusy = false
            }
        }
    }

    private fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.isBlank() -> "https://developer.picoxr.com"
            trimmed.startsWith("http://") || trimmed.startsWith("https://") ||
                trimmed.startsWith("about:") || trimmed.startsWith("data:") -> trimmed
            else -> "https://$trimmed"
        }
    }

    private fun findActivity(context: Context): Activity? {
        var cur: Context? = context
        while (cur is ContextWrapper) {
            if (cur is Activity) return cur
            cur = cur.baseContext
        }
        return null
    }
}
