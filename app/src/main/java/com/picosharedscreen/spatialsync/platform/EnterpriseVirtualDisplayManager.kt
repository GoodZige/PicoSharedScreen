package com.picosharedscreen.spatialsync.platform

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.picoxr.tobservice.ToBServiceUtils
import com.picoxr.tobservice.VirtualDisplay.VirtualDisplayPlugin
import com.picoxr.tobservice.interfaces.BoolCallback
import com.picosharedscreen.spatialsync.sync.EnterpriseVdState
import com.picosharedscreen.spatialsync.sync.InstalledAppCatalog
import com.picosharedscreen.spatialsync.sync.InstalledPicoApp
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Route 1 (Official PICO Enterprise SDK / ToBService VirtualDisplay Host):
 *
 * On PICO Enterprise headsets (which pre-install `com.pvr.tobservice`), this manager creates a
 * true system-backed VirtualDisplay (`VirtualDisplayPlugin.CreateVirtualDisplay`), launches ANY
 * installed 2D Android/PICO APK directly inside that isolated Surface (`StartApp`), captures
 * pure edge-to-edge frames straight from `ImageReader` (ZERO eye-view cropping, ZERO loop!),
 * and injects 3D wall taps/keys directly back into the app (`InjectEvent`).
 *
 * On consumer PICO OS 6 / emulator builds where `com.pvr.tobservice` is absent, it cleanly reports
 * `EnterpriseVdState.UNAVAILABLE_CONSUMER_OS` without crashing so consumer users seamlessly use
 * Route 2 (PC/Mac Single-Window Cast) and Route 4 (Headset Isolated VirtualDisplay WebApps/Media).
 */
object EnterpriseVirtualDisplayManager {
    private const val TOB_PACKAGE = "com.pvr.tobservice"
    private const val DEFAULT_VD_WIDTH = 1280
    private const val DEFAULT_VD_HEIGHT = 720
    private const val DEFAULT_VD_DPI = 240
    private const val MAX_OUTPUT_EDGE = 1024
    private const val MIN_FRAME_INTERVAL_MS = 80L

    private const val VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH = 1 shl 6
    private const val VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT = 1 shl 7
    private const val VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8

    private var bound = false
    private var bindingRequested = false
    private var displayId = -1
    private var activeWidth = DEFAULT_VD_WIDTH
    private var activeHeight = DEFAULT_VD_HEIGHT
    private var activeApp: InstalledPicoApp? = null

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var lastFrameEncodedAt = 0L
    private var frameCount = 0L

    fun isTobServiceInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(TOB_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun probeAndBind(context: Context) {
        val appCtx = context.applicationContext
        if (!isTobServiceInstalled(appCtx)) {
            bound = false
            SyncState.enterpriseVdState = EnterpriseVdState.UNAVAILABLE_CONSUMER_OS
            SyncState.enterpriseVdDetail = "未检测到 com.pvr.tobservice（仅 PICO 企业版真机预装）"
            Log.i(SYNC_TAG, "ENTERPRISE_VD_UNAVAILABLE pkg=$TOB_PACKAGE missing on consumer OS")
            return
        }
        if (bound) {
            SyncState.enterpriseVdState = if (displayId >= 0) EnterpriseVdState.RUNNING else EnterpriseVdState.READY
            return
        }
        if (bindingRequested) return
        bindingRequested = true
        SyncState.enterpriseVdState = EnterpriseVdState.BINDING
        SyncState.enterpriseVdDetail = "正在绑定企业版 ToBService 虚拟屏服务..."
        try {
            val utils = ToBServiceUtils.getInstance()
            utils.setBindCallBack(BoolCallback { ok ->
                val connected = ok == true
                bound = connected
                bindingRequested = false
                if (connected) {
                    SyncState.enterpriseVdState = if (displayId >= 0) EnterpriseVdState.RUNNING else EnterpriseVdState.READY
                    SyncState.enterpriseVdDetail = "ToBService 已连接，可直接在虚拟屏运行任意 2D 应用"
                    Log.i(SYNC_TAG, "ENTERPRISE_TOB_BOUND ok=true")
                } else {
                    SyncState.enterpriseVdState = EnterpriseVdState.ERROR
                    SyncState.enterpriseVdDetail = "ToBService 绑定失败，请确认设备已开启企业版服务权限"
                    Log.w(SYNC_TAG, "ENTERPRISE_TOB_BOUND ok=false")
                }
            })
            utils.bindTobService(appCtx)
        } catch (t: Throwable) {
            bindingRequested = false
            bound = false
            SyncState.enterpriseVdState = EnterpriseVdState.ERROR
            SyncState.enterpriseVdDetail = "绑定 ToBService 异常：${t.message}"
            Log.e(SYNC_TAG, "ENTERPRISE_TOB_BIND_ERR ${t.message}", t)
        }
    }

    fun startAppInVirtualDisplay(
        context: Context,
        app: InstalledPicoApp,
        width: Int = DEFAULT_VD_WIDTH,
        height: Int = DEFAULT_VD_HEIGHT,
        dpi: Int = DEFAULT_VD_DPI
    ): Boolean {
        val appCtx = context.applicationContext
        if (!isTobServiceInstalled(appCtx)) {
            SyncState.enterpriseVdState = EnterpriseVdState.UNAVAILABLE_CONSUMER_OS
            SyncState.showToast("当前为消费级系统，未预装企业版 ToBService；请使用「电脑投屏」或「头显应用」")
            return false
        }
        if (!bound) {
            probeAndBind(appCtx)
            SyncState.showToast("正在连接企业版 ToBService，请稍后再试")
            return false
        }

        ensureWorker()
        try {
            if (displayId < 0 || activeWidth != width || activeHeight != height || imageReader == null) {
                releaseDisplayInternal()
                val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
                reader.setOnImageAvailableListener({ r -> onImageAvailable(r) }, workerHandler)
                val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                    VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH or
                    VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT or
                    VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL

                val createdId = VirtualDisplayPlugin.CreateVirtualDisplay(
                    "SpatialSharedAppVD",
                    reader.surface,
                    width,
                    height,
                    dpi,
                    flags
                )
                if (createdId < 0) {
                    reader.close()
                    SyncState.enterpriseVdState = EnterpriseVdState.ERROR
                    SyncState.enterpriseVdDetail = "CreateVirtualDisplay 失败 (code=$createdId)"
                    Log.e(SYNC_TAG, "ENTERPRISE_VD_CREATE_FAILED code=$createdId")
                    return false
                }
                imageReader = reader
                displayId = createdId
                activeWidth = width
                activeHeight = height
                Log.i(SYNC_TAG, "ENTERPRISE_VD_CREATED displayId=$createdId size=${width}x${height} dpi=$dpi")
            }

            val launchIntent = InstalledAppCatalog.buildLaunchIntent(appCtx, app)
            val ret = VirtualDisplayPlugin.StartApp(displayId, launchIntent)
            if (ret != 0) {
                Log.w(SYNC_TAG, "ENTERPRISE_VD_START_APP_WARN pkg=${app.packageName} ret=$ret")
            }
            activeApp = app
            frameCount = 0L
            SyncState.enterpriseVdState = EnterpriseVdState.RUNNING
            SyncState.enterpriseVdDetail = "虚拟屏 #$displayId 独立运行中：${app.label} (${width}×${height})"
            Log.i(SYNC_TAG, "ENTERPRISE_VD_APP_STARTED displayId=$displayId pkg=${app.packageName} ret=$ret")
            return true
        } catch (t: Throwable) {
            SyncState.enterpriseVdState = EnterpriseVdState.ERROR
            SyncState.enterpriseVdDetail = "企业虚拟屏运行失败：${t.message}"
            Log.e(SYNC_TAG, "ENTERPRISE_VD_START_ERR ${t.message}", t)
            return false
        }
    }

    fun injectNormalizedTap(normX: Float, normY: Float) {
        val id = displayId
        if (id < 0 || !bound) return
        val px = (normX.coerceIn(0f, 1f) * activeWidth).coerceIn(1f, (activeWidth - 1).toFloat())
        val py = (normY.coerceIn(0f, 1f) * activeHeight).coerceIn(1f, (activeHeight - 1).toFloat())
        workerHandler?.post {
            runCatching {
                VirtualDisplayPlugin.InjectEvent(id, MotionEvent.ACTION_DOWN, InputDevice.SOURCE_TOUCHSCREEN, px, py)
                VirtualDisplayPlugin.InjectEvent(id, MotionEvent.ACTION_UP, InputDevice.SOURCE_TOUCHSCREEN, px, py)
                Log.i(SYNC_TAG, "ENTERPRISE_VD_TAP displayId=$id pos=(${px.roundToInt()},${py.roundToInt()})")
            }
        }
    }

    fun injectBackKey() {
        val id = displayId
        if (id < 0 || !bound) return
        workerHandler?.post {
            runCatching {
                VirtualDisplayPlugin.InjectEvent(id, KeyEvent.ACTION_DOWN, InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_BACK)
                VirtualDisplayPlugin.InjectEvent(id, KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD, KeyEvent.KEYCODE_BACK)
                Log.i(SYNC_TAG, "ENTERPRISE_VD_KEY_BACK displayId=$id")
            }
        }
    }

    fun stopSession() {
        releaseDisplayInternal()
        activeApp = null
        if (bound) {
            SyncState.enterpriseVdState = EnterpriseVdState.READY
            SyncState.enterpriseVdDetail = "ToBService 已连接，可随时在虚拟屏启动应用"
        }
    }

    fun shutdown() {
        releaseDisplayInternal()
        if (bound) {
            runCatching { ToBServiceUtils.getInstance().unBindTobService() }
            bound = false
        }
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
    }

    private fun ensureWorker() {
        if (workerThread == null || !workerThread!!.isAlive) {
            val t = HandlerThread("EnterpriseVirtualDisplay").apply { start() }
            workerThread = t
            workerHandler = Handler(t.looper)
        }
    }

    private fun releaseDisplayInternal() {
        val id = displayId
        displayId = -1
        if (id >= 0) {
            runCatching { VirtualDisplayPlugin.ReleaseVirtualDisplay(id) }
            Log.i(SYNC_TAG, "ENTERPRISE_VD_RELEASED displayId=$id frames=$frameCount")
        }
        runCatching { imageReader?.close() }
        imageReader = null
    }

    private fun onImageAvailable(reader: ImageReader) {
        if (reader != imageReader) return
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameEncodedAt < MIN_FRAME_INTERVAL_MS) return
            lastFrameEncodedAt = now

            val imgW = image.width
            val imgH = image.height
            val plane = image.planes.firstOrNull() ?: return
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride < 4 || rowStride < imgW * pixelStride) return

            val paddedW = rowStride / pixelStride
            val rawBmp = Bitmap.createBitmap(paddedW, imgH, Bitmap.Config.ARGB_8888)
            plane.buffer.rewind()
            rawBmp.copyPixelsFromBuffer(plane.buffer)

            val cleanBmp = if (paddedW != imgW) {
                val cropped = Bitmap.createBitmap(rawBmp, 0, 0, imgW, imgH)
                rawBmp.recycle()
                cropped
            } else {
                rawBmp
            }

            val scale = min(1f, MAX_OUTPUT_EDGE.toFloat() / max(imgW, imgH).toFloat())
            val outW = max(32, (imgW * scale).roundToInt() and 0xFFFE)
            val outH = max(32, (imgH * scale).roundToInt() and 0xFFFE)
            val finalBmp = if (outW != imgW || outH != imgH) {
                val scaled = Bitmap.createScaledBitmap(cleanBmp, outW, outH, true)
                cleanBmp.recycle()
                scaled
            } else {
                cleanBmp
            }

            val baos = ByteArrayOutputStream(64 * 1024)
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
            val jpeg = baos.toByteArray()
            frameCount += 1L
            val pkg = activeApp?.packageName ?: "enterprise_app"
            SyncState.offerEnterpriseFrame(finalBmp, jpeg, outW, outH, "EnterpriseVD:$pkg")
            if (frameCount == 1L || frameCount % 30L == 0L) {
                Log.i(SYNC_TAG, "ENTERPRISE_VD_FRAME n=$frameCount pkg=$pkg size=${outW}x${outH} bytes=${jpeg.size}")
            }
        } catch (t: Throwable) {
            if (frameCount < 5L) Log.w(SYNC_TAG, "ENTERPRISE_VD_FRAME_ERR ${t.message}")
        } finally {
            image.close()
        }
    }
}
