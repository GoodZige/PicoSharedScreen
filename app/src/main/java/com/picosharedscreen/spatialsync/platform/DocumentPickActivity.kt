package com.picosharedscreen.spatialsync.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import com.picosharedscreen.spatialsync.sync.HeadsetContentMode
import com.picosharedscreen.spatialsync.sync.OpenSourceTab
import com.picosharedscreen.spatialsync.sync.SYNC_TAG
import com.picosharedscreen.spatialsync.sync.SyncState
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Opens Android's real system file picker (ACTION_OPEN_DOCUMENT) so users can pick any real local
 * PDF, Image, or Video stored on the PICO headset and project it cleanly through Route 4's
 * isolated offscreen renderer (ZERO eye-view cropping, ZERO loop).
 */
class DocumentPickActivity : Activity() {
    companion object {
        private const val REQ_DOC = 6201
        private const val EXTRA_MEDIA_FILTER = "media_filter" // "all" | "video" | "doc"

        fun openPicker(context: Context, filter: String = "all") {
            val intent = Intent(context, DocumentPickActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(EXTRA_MEDIA_FILTER, filter)
            }
            SyncState.pickingFile = true
            runCatching { context.startActivity(intent) }.onFailure {
                SyncState.pickingFile = false
                SyncState.showToast("文件选择器暂时不可用")
            }
        }

        fun renderDocumentPage(context: Context, uri: Uri, pageIndex: Int): Pair<Bitmap, Int>? {
            val mime = context.contentResolver.getType(uri) ?: ""
            return if (mime.contains("pdf", ignoreCase = true) || uri.toString().endsWith(".pdf", true)) {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val count = renderer.pageCount
                        if (count <= 0) return null
                        val idx = pageIndex.coerceIn(0, count - 1)
                        renderer.openPage(idx).use { page ->
                            val scale = min(1280f / max(1, page.width), 960f / max(1, page.height)).coerceAtLeast(0.5f)
                            val w = (page.width * scale).roundToInt().coerceAtLeast(64)
                            val h = (page.height * scale).roundToInt().coerceAtLeast(64)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp to count
                        }
                    }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    val raw = BitmapFactory.decodeStream(inp) ?: return null
                    val scale = min(1f, 1280f / max(raw.width, raw.height).toFloat())
                    val out = if (scale < 0.99f) {
                        val s = Bitmap.createScaledBitmap(
                            raw,
                            max(32, (raw.width * scale).roundToInt()),
                            max(32, (raw.height * scale).roundToInt()),
                            true
                        )
                        raw.recycle()
                        s
                    } else {
                        raw
                    }
                    out to 1
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) SyncState.pickingFile = false
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = intent?.getStringExtra(EXTRA_MEDIA_FILTER) ?: "all"
        val mimeTypes = when (filter) {
            "video" -> arrayOf("video/*")
            "doc" -> arrayOf("application/pdf", "image/*")
            else -> arrayOf("application/pdf", "image/*", "video/*")
        }
        val pickIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(pickIntent, REQ_DOC)
        } catch (t: Throwable) {
            Log.e(SYNC_TAG, "DOC_PICK_OPEN_ERR ${t.message}", t)
            SyncState.showToast("无法打开系统文件选择器：${t.message}")
            finish()
        }
    }

    @Deprecated("Standard Activity result bridge for ACTION_OPEN_DOCUMENT")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_DOC) return
        val uri = if (resultCode == RESULT_OK) data?.data else null
        if (uri == null) {
            finish()
            return
        }
        try {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val displayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "本机文件"
            val mime = contentResolver.getType(uri) ?: ""
            val isVideo = mime.startsWith("video/", ignoreCase = true) ||
                displayName.endsWith(".mp4", true) ||
                displayName.endsWith(".mkv", true) ||
                displayName.endsWith(".webm", true) ||
                displayName.endsWith(".mov", true)

            SyncState.openSourceTab = OpenSourceTab.HEADSET_APPS
            if (isVideo) {
                SyncState.primaryTab = com.picosharedscreen.spatialsync.sync.CinemaPrimaryTab.LIVING_CINEMA
                NativeVideoSyncPlayer.loadLocalFileAsHost(applicationContext, uri, displayName)
                SyncState.showToast("已加载影片：$displayName")
                Log.i(SYNC_TAG, "LOCAL_VIDEO_PICKED name=$displayName uri=$uri")
            } else {
                val rendered = renderDocumentPage(this, uri, 0)
                if (rendered != null) {
                    val (bmp, pageCount) = rendered
                    SyncState.headsetContentMode = HeadsetContentMode.LOCAL_DOCUMENT
                    SyncState.localDocUri = uri
                    SyncState.localDocName = displayName
                    SyncState.localDocPageIndex = 0
                    SyncState.localDocPageCount = pageCount
                    SyncState.offerCleanDocumentBitmap(bmp, "LocalDoc:$displayName")
                    SyncState.showToast("已打开本机文件：$displayName" + if (pageCount > 1) " ($pageCount 页)" else "")
                    Log.i(SYNC_TAG, "DOC_PICKED name=$displayName pages=$pageCount uri=$uri")
                } else {
                    SyncState.showToast("不支持的文件格式或读取失败")
                }
            }
        } catch (t: Throwable) {
            Log.e(SYNC_TAG, "DOC_READ_ERR ${t.message}", t)
            SyncState.showToast("读取本机文件失败：${t.message}")
        }
        finish()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
