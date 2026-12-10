package com.maxx.anchor

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 本体更新：读 packs/manifest.json 里的 app 段，比对 versionCode，
 * 直接下 GitHub release 里的 APK，装的时候走自己的 ContentProvider。
 * 不引 FileProvider，因为整个 App 没有 androidx。
 */
object Updater {
    const val IDLE = 0
    const val CHECKING = 1
    const val AVAILABLE = 2
    const val DOWNLOADING = 3
    const val READY = 4
    const val LATEST = 5
    const val FAILED = 6

    @Volatile var state = IDLE
    @Volatile var latestCode = 0
    @Volatile var latestName = ""
    @Volatile var apkUrl = ""
    @Volatile var notes = ""
    @Volatile var progress = 0f
    @Volatile var err = ""
    @Volatile var checkedAt = 0L
    @Volatile var file: File? = null

    fun localName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (t: Throwable) {
        "?"
    }

    fun localCode(ctx: Context): Int = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else pi.versionCode
    } catch (t: Throwable) {
        0
    }

    fun hasUpdate(): Boolean = state == AVAILABLE || state == DOWNLOADING || state == READY

    /** 检查；done 在后台线程回调 */
    fun check(ctx: Context, done: (Boolean) -> Unit) {
        if (state == CHECKING || state == DOWNLOADING) {
            done(false); return
        }
        state = CHECKING
        Remote.fetch(PackCatalog.BASE + "manifest.json") { bytes, e ->
            if (bytes == null) {
                err = e ?: "连不上"
                state = FAILED
                done(false)
                return@fetch
            }
            try {
                val app = org.json.JSONObject(String(bytes, Charsets.UTF_8)).optJSONObject("app")
                if (app == null) {
                    err = "清单里没有 app 段"
                    state = FAILED
                    done(false)
                    return@fetch
                }
                latestCode = app.optInt("versionCode", 0)
                latestName = app.optString("versionName", "")
                notes = app.optString("notes", "")
                apkUrl = app.optString("apk", fallbackUrl(latestName))
                if (apkUrl.isEmpty()) apkUrl = fallbackUrl(latestName)
                PackCatalog.noteRemoteVersion(latestName)
                checkedAt = System.currentTimeMillis()
                state = if (latestCode > localCode(ctx) && latestName.isNotEmpty()) AVAILABLE else LATEST
                err = ""
                done(true)
            } catch (t: Throwable) {
                err = "清单读不动"
                state = FAILED
                done(false)
            }
        }
    }

    private fun fallbackUrl(v: String): String =
        if (v.isEmpty()) "" else
            "https://github.com/Maxx-EX/Anchor-App/releases/download/v$v/Anchor-v$v.apk"

    /** 下载；onTick 在后台线程，进度 0..1 */
    fun download(ctx: Context, onTick: (Float) -> Unit, done: (File?, String?) -> Unit) {
        val url = apkUrl
        if (url.isEmpty()) {
            state = FAILED
            err = "没有下载地址"
            done(null, err)
            return
        }
        state = DOWNLOADING
        progress = 0f
        Thread {
            var conn: HttpURLConnection? = null
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            // 旧包先清掉，免得占地方也免得装错
            dir.listFiles()?.forEach { if (it.name.endsWith(".apk")) it.delete() }
            val out = File(dir, "Anchor-$latestName.apk")
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 30000
                    setRequestProperty("User-Agent", "AnchorApp-updater")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    state = FAILED; err = "服务器回了 $code"; done(null, err); return@Thread
                }
                val total = conn.contentLength.toLong()
                val input = conn.inputStream
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(16384)
                    var got = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r <= 0) break
                        fos.write(buf, 0, r)
                        got += r
                        if (total > 0) {
                            progress = (got.toFloat() / total).coerceIn(0f, 1f)
                            onTick(progress)
                        }
                    }
                    fos.flush()
                }
                input.close()
                if (out.length() < 1024 * 1024) {
                    out.delete()
                    state = FAILED; err = "下下来的包不对（太小）"; done(null, err); return@Thread
                }
                file = out
                progress = 1f
                state = READY
                done(out, null)
            } catch (t: Throwable) {
                try { out.delete() } catch (_: Throwable) {}
                state = FAILED
                err = t.javaClass.simpleName + " · " + (t.message ?: "下载断了")
                done(null, err)
            } finally {
                try { conn?.disconnect() } catch (_: Throwable) {}
            }
        }.start()
    }

    /** 有「未知来源」限制就先带去开一下，回来再点一次就好 */
    fun install(a: MainActivity, f: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + a.packageName)))
                a.toast("打开「允许安装」，回来再点一次更新")
            } catch (t: Throwable) {
                a.toast("去设置里允许本应用安装未知应用")
            }
            return false
        }
        return try {
            val uri = Uri.parse("content://" + ApkProvider.AUTHORITY + "/" + f.name)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            a.startActivity(i)
            true
        } catch (t: Throwable) {
            a.toast("系统没接住安装请求")
            false
        }
    }
}

/** 只干一件事：把缓存里的 APK 递给系统安装器 */
class ApkProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "com.maxx.anchor.apk"
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val name = uri.lastPathSegment ?: return null
        val dir = File(ctx.cacheDir, "update").canonicalFile
        val f = File(dir, name).canonicalFile
        if (!f.path.startsWith(dir.path + File.separator)) return null
        if (!f.exists()) return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"

    override fun query(
        uri: Uri, projection: Array<String>?, selection: String?,
        selectionArgs: Array<String>?, sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?
    ): Int = 0
}