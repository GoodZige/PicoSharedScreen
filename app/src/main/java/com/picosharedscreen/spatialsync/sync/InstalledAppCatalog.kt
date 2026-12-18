package com.picosharedscreen.spatialsync.sync

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Log

/**
 * Three zero-crop, zero-loop sharing routes for Host A:
 *  - DESKTOP_CAST:  Route 2 (Consumer & Enterprise) — PC/Mac/Phone single-window cast over LAN
 *  - HEADSET_APPS:  Route 4 (Consumer & Enterprise) — In-headset isolated VirtualDisplay WebApps + Local Video/PDF/Images
 *  - ENTERPRISE_VD: Route 1 (PICO Enterprise real headsets) — Official PICO ToBService VirtualDisplay hosting any 2D APK
 */
enum class OpenSourceTab(val title: String) {
    DESKTOP_CAST("电脑投屏"),
    HEADSET_APPS("头显应用"),
    ENTERPRISE_VD("企业虚拟屏")
}

enum class HeadsetContentMode(val label: String) {
    WEB_APP("开放网页应用"),
    LOCAL_VIDEO("本机视频"),
    LOCAL_DOCUMENT("本机 PDF / 图片")
}

enum class EnterpriseVdState(val label: String) {
    CHECKING("正在检测企业版虚拟屏服务..."),
    UNAVAILABLE_CONSUMER_OS("当前为消费级系统（未预装企业版 ToBService）"),
    BINDING("正在连接企业版 ToBService..."),
    READY("企业版虚拟屏已就绪（ToBService 已连接）"),
    RUNNING("企业虚拟屏独立渲染中"),
    ERROR("企业虚拟屏启动异常")
}

enum class AppCategory(val label: String) {
    ALL("全部"),
    MEDIA("影音浏览"),
    TOOLS("效率工具"),
    OTHER("更多应用")
}

data class InstalledPicoApp(
    val packageName: String,
    val activityName: String,
    val label: String,
    val badge: String,
    val category: AppCategory,
    val isSystemApp: Boolean,
    val iconBitmap: Bitmap?
)

data class WebAppBookmark(
    val id: String,
    val title: String,
    val subtitle: String,
    val url: String
)

data class DesktopCastStatus(
    val active: Boolean = false,
    val streaming: Boolean = false,
    val senderName: String = "",
    val windowLabel: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val seq: Long = 0L,
    val ageMs: Int = -1,
    val source: String = "",
    val castUrls: List<String> = emptyList()
)

object InstalledAppCatalog {
    private val PRIORITY_PACKAGES = listOf(
        "com.picoxr.browser",
        "com.picoxr.videoplayer",
        "com.picoxr.viewer",
        "com.android.documentsui",
        "com.android.settings",
        "com.picovr.settings"
    )

    val OPEN_WEB_BOOKMARKS: List<WebAppBookmark> = listOf(
        WebAppBookmark("pico_dev", "PICO 开发者", "官方文档", "https://developer.picoxr.com"),
        WebAppBookmark("bilibili", "哔哩哔哩", "在线视频", "https://www.bilibili.com"),
        WebAppBookmark("baidu", "百度搜索", "网页检索", "https://www.baidu.com"),
        WebAppBookmark("figma", "Figma", "在线设计", "https://www.figma.com"),
        WebAppBookmark("feishu", "飞书文档", "云端协作", "https://www.feishu.cn"),
        WebAppBookmark("github", "GitHub", "代码仓库", "https://github.com")
    )

    fun loadInstalledApps(context: Context): List<InstalledPicoApp> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        } catch (t: Throwable) {
            Log.w(SYNC_TAG, "QUERY_APPS_ERR ${t.message}")
            emptyList()
        }

        val byPkg = LinkedHashMap<String, InstalledPicoApp>()
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName ?: continue
            if (pkg == selfPkg || byPkg.containsKey(pkg)) continue

            val rawLabel = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault(pkg)
            val label = when (pkg) {
                "com.android.settings" -> "系统设置"
                "com.android.documentsui" -> "本机文件"
                else -> rawLabel.ifBlank { pkg.substringAfterLast('.') }
            }
            val isSys = (ai.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
            val badge = classifyBadge(pkg, isSys)
            val category = classifyCategory(pkg, isSys)
            val iconBmp = runCatching { drawableToBitmap(ri.loadIcon(pm), 120) }.getOrNull()

            byPkg[pkg] = InstalledPicoApp(
                packageName = pkg,
                activityName = ai.name ?: "",
                label = label,
                badge = badge,
                category = category,
                isSystemApp = isSys,
                iconBitmap = iconBmp
            )
        }

        val sorted = byPkg.values.sortedWith(
            compareBy<InstalledPicoApp>(
                { pkg ->
                    val idx = PRIORITY_PACKAGES.indexOf(pkg.packageName)
                    if (idx >= 0) idx else 100
                },
                { it.isSystemApp },
                { it.label.lowercase() }
            )
        )
        Log.i(SYNC_TAG, "APP_CATALOG_LOADED count=${sorted.size} pkgs=${sorted.joinToString(",") { it.packageName }}")
        return sorted
    }

    fun buildLaunchIntent(context: Context, app: InstalledPicoApp): Intent {
        val explicit = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            if (app.activityName.isNotBlank()) {
                component = ComponentName(app.packageName, app.activityName)
            } else {
                setPackage(app.packageName)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        return context.packageManager.getLaunchIntentForPackage(app.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: explicit
    }

    private fun classifyBadge(pkg: String, isSys: Boolean): String = when {
        pkg.contains("browser") -> "PICO 浏览器"
        pkg.contains("video") -> "视频播放"
        pkg.contains("viewer") -> "文件媒体"
        pkg.contains("documentsui") -> "系统文件"
        pkg.contains("settings") -> "系统设置"
        !isSys -> "第三方 2D 应用"
        else -> "系统应用"
    }

    private fun classifyCategory(pkg: String, isSys: Boolean): AppCategory = when {
        pkg.contains("browser") || pkg.contains("video") || pkg.contains("viewer") ||
            pkg.contains("music") || pkg.contains("bilibili") || pkg.contains("youtube") -> AppCategory.MEDIA
        pkg.contains("documentsui") || pkg.contains("settings") || pkg.contains("office") ||
            pkg.contains("wps") || pkg.contains("feishu") || pkg.contains("docs") -> AppCategory.TOOLS
        !isSys -> AppCategory.OTHER
        else -> AppCategory.OTHER
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bmp
    }
}
