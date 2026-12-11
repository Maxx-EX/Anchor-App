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
    @Volatile var totalBytes = 0L
    @Volatile var gotBytes = 0L
    @Volatile var speedKbps = 0
    @Volatile var err = ""
    @Volatile var checkedAt = 0L
    @Volatile var file: File? = null
    @Volatile var speed = 0L          // B/s
    @Volatile var received = 0L
    @Volatile var total = 0L
    @Volatile var cancelled = false
    private var sources: List<String> = emptyList()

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
        fetchManifest { bytes ->
            if (bytes == null) {
                err = "连不上，检查下网络"
                state = FAILED
                done(false)
                return@fetchManifest
            }
            try {
                val app = org.json.JSONObject(String(bytes, Charsets.UTF_8)).optJSONObject("app")
                if (app == null) {
                    err = "清单里没有 app 段"
                    state = FAILED
                    done(false)
                    return@fetchManifest
                }
                latestCode = app.optInt("versionCode", 0)
                latestName = app.optString("versionName", "")
                notes = app.optString("notes", "")
                apkUrl = app.optString("apk", fallbackUrl(latestName))
                if (apkUrl.isEmpty()) apkUrl = fallbackUrl(latestName)
                // 直连 GitHub 在国内常常几十 KB/s，清单里给了镜像就先用镜像
                val ms = ArrayList<String>()
                app.optJSONArray("mirrors")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        val u = arr.optString(k)
                        if (u.startsWith("http")) ms.add(u)
                    }
                }
                // 注意：release/*.apk 没进仓库（.gitignore 挡了），jsDelivr 只能拿词包，拿不了 APK
                ms.add(apkUrl)
                for (m in mirrors(apkUrl)) if (ms.size < 6) ms.add(m)
                sources = ms.distinct()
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

    /** 清单优先 raw，超时或 404 就换 jsDelivr（国内通常更快） */
    private fun fetchManifest(done: (ByteArray?) -> Unit) {
        val urls = arrayOf(
            PackCatalog.BASE + "manifest.json",
            "https://cdn.jsdelivr.net/gh/Maxx-EX/Anchor-App@main/packs/manifest.json"
        )
        Thread {
            for (u in urls) {
                var got: ByteArray? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                Remote.fetch(u) { b, _ -> got = b; latch.countDown() }
                try { latch.await(14, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) {}
                if (got != null) { done(got); return@Thread }
            }
            done(null)
        }.start()
    }

    /**
     * 几个镜像先各拉 96 KB 测一下，快的排前面。
     * 直连 GitHub 在国内有时只有几十 KB/s，测速比盲试省事。
     */
    private fun orderBySpeed(list: List<String>): List<String> {
        if (list.size <= 1) return list
        val scored = java.util.Collections.synchronizedList(ArrayList<Pair<String, Long>>())
        val latch = java.util.concurrent.CountDownLatch(list.size)
        for (u in list) {
            Thread {
                var bytes = 0L
                var spent = 1L
                var conn: HttpURLConnection? = null
                try {
                    val t0 = System.currentTimeMillis()
                    conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4500
                        instanceFollowRedirects = true
                        setRequestProperty("Range", "bytes=0-98303")
                        setRequestProperty("User-Agent", "AnchorApp-probe")
                    }
                    if (conn.responseCode in 200..299) {
                        val buf = ByteArray(16384)
                        var total = 0L
                        conn.inputStream.use { ins ->
                            while (total < 98304) {
                                val r = ins.read(buf)
                                if (r <= 0) break
                                total += r
                            }
                        }
                        bytes = total
                    }
                    spent = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                } catch (_: Throwable) {
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) {}
                    scored.add(u to (bytes * 1000L / spent))
                    latch.countDown()
                }
            }.start()
        }
        try { latch.await(8, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) {}
        val ok = scored.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        return if (ok.isEmpty()) list else ok + list.filter { it !in ok }
    }

    private fun fallbackUrl(v: String): String =
        if (v.isEmpty()) "" else
            "https://github.com/Maxx-EX/Anchor-App/releases/download/v$v/Anchor-v$v.apk"

    /** GitHub 直连在国内经常几十 KB/s，按顺序试几个镜像，谁先通谁干活 */
    private fun mirrors(u: String): List<String> = listOf(
        "https://ghfast.top/$u",
        "https://gh-proxy.com/$u",
        "https://ghproxy.net/$u"
    )

    /**
     * 四路并发抓同一个 URL，每路一个 Range。
     * GitHub 单连接在国内常被压到几百 KB/s，四路加起来能到几 MB/s。
     * 不支持 Range 或有一段没抓全就整个放弃，退回单流下载。
     */
    private fun parallelGet(
        src: String, dir: File, out: File, threads: Int, onTick: (Float) -> Unit
    ): Boolean {
        var size = 0L
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(src).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 12000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AnchorApp-updater")
                setRequestProperty("Range", "bytes=0-0")
            }
            val code = conn.responseCode
            if (code == 206) {
                val cr = conn.getHeaderField("Content-Range") ?: ""
                size = cr.substringAfterLast('/', "0").toLongOrNull() ?: 0L
            } else if (code == 200) {
                size = conn.contentLength.toLong()
            }
        } catch (_: Throwable) {
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
        if (size < 2L * 1024 * 1024) return false

        total = size
        totalBytes = size
        received = 0
        gotBytes = 0
        progress = 0f
        val got = java.util.concurrent.atomic.AtomicLong(0)
        val bad = java.util.concurrent.atomic.AtomicInteger(0)
        val latch = java.util.concurrent.CountDownLatch(threads)
        val parts = arrayOfNulls<File>(threads)
        val t0 = System.currentTimeMillis()
        for (k in 0 until threads) {
            val from = size * k / threads
            val to = size * (k + 1) / threads - 1
            Thread {
                val pf = File(dir, "chunk$k")
                parts[k] = pf
                var c: HttpURLConnection? = null
                try {
                    c = (URL(src).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 18000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "AnchorApp-updater")
                        setRequestProperty("Range", "bytes=$from-$to")
                    }
                    if (c.responseCode != 206) throw java.io.IOException("no-range")
                    var lastT = System.currentTimeMillis()
                    var lastB = got.get()
                    c.inputStream.use { ins ->
                        FileOutputStream(pf).use { fos ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (cancelled) throw java.io.IOException("cancelled")
                                val r = ins.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                                val now0 = got.addAndGet(r.toLong())
                                val nowT = System.currentTimeMillis()
                                if (nowT - lastT >= 300) {
                                    speed = (now0 - lastB) * 1000L / (nowT - lastT)
                                    speedKbps = (speed / 1024L).toInt()
                                    lastT = nowT
                                    lastB = now0
                                    received = now0
                                    gotBytes = now0
                                    progress = (now0.toFloat() / size).coerceIn(0f, 1f)
                                    onTick(progress)
                                }
                            }
                        }
                    }
                    val want = to - from + 1
                    if (pf.length() != want) throw java.io.IOException("short")
                } catch (_: Throwable) {
                    bad.incrementAndGet()
                } finally {
                    try { c?.disconnect() } catch (_: Throwable) {}
                    latch.countDown()
                }
            }.start()
        }
        try { latch.await(300, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Throwable) {}
        if (cancelled || bad.get() > 0 || parts.any { it == null || !it.exists() }) {
            parts.forEach { try { it?.delete() } catch (_: Throwable) {} }
            return false
        }
        try {
            if (out.exists()) out.delete()
            FileOutputStream(out).use { fos ->
                for (pf in parts) {
                    pf!!.inputStream().use { it.copyTo(fos) }
                }
            }
            parts.forEach { try { it?.delete() } catch (_: Throwable) {} }
        } catch (_: Throwable) {
            try { out.delete() } catch (_: Throwable) {}
            return false
        }
        if (out.length() != size) {
            try { out.delete() } catch (_: Throwable) {}
            return false
        }
        received = size
        gotBytes = size
        totalBytes = size
        progress = 1f
        speed = 0
        speedKbps = ((size * 1000L / (System.currentTimeMillis() - t0).coerceAtLeast(1L)) / 1024L).toInt()
        return true
    }

    fun cancel() {
        cancelled = true
    }

    /**
     * 下载：多源、断点续传。
     * 先试清单里的镜像（jsDelivr 之类），连不上或太慢就换下一个，
     * 已经下到的部分留在 .part 里，换源时用 Range 接着下，不白费流量。
     */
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
        received = 0
        total = 0
        speed = 0
        totalBytes = 0
        gotBytes = 0
        speedKbps = 0
        cancelled = false
        Thread {
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            val part = File(dir, "Anchor-$latestName.part")
            val out = File(dir, "Anchor-$latestName.apk")
            dir.listFiles()?.forEach {
                if (it.name.endsWith(".apk") && it.name != out.name) it.delete()
            }
            val raw = (sources + url).filter { it.startsWith("http") }.distinct()
            val list = orderBySpeed(raw)
            var lastErr = ""
            // 先按最快的源四路并发；不行再一路一路往下退
            for (fast in list.take(2)) {
                if (cancelled) break
                if (parallelGet(fast, dir, out, 4, onTick)) {
                    file = out
                    state = READY
                    done(out, null)
                    return@Thread
                }
            }
            for (src in list) {
                if (cancelled) break
                var conn: HttpURLConnection? = null
                try {
                    var start = if (part.exists()) part.length() else 0L
                    conn = (URL(src).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000
                        readTimeout = 16000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "AnchorApp-updater")
                        setRequestProperty("Accept-Encoding", "identity")
                        if (start > 0L) setRequestProperty("Range", "bytes=$start-")
                    }
                    val code = conn.responseCode
                    if (code == 416) {
                        part.delete()
                        lastErr = "续传位置对不上"
                        continue
                    }
                    if (code !in 200..299) {
                        lastErr = "服务器回了 $code"
                        continue
                    }
                    val append = code == 206 && start > 0L
                    if (!append) start = 0L
                    total = if (conn.contentLength > 0) start + conn.contentLength else 0L
                    received = start
                    totalBytes = total
                    gotBytes = received
                    progress = if (total > 0) received.toFloat() / total else 0f
                    onTick(progress)

                    val input = conn.inputStream
                    FileOutputStream(part, append).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        var lastT = System.currentTimeMillis()
                        var lastB = received
                        while (true) {
                            if (cancelled) throw java.io.IOException("cancelled")
                            val r = input.read(buf)
                            if (r <= 0) break
                            fos.write(buf, 0, r)
                            received += r
                            val now = System.currentTimeMillis()
                            if (now - lastT >= 350) {
                                speed = (received - lastB) * 1000L / (now - lastT)
                                speedKbps = (speed / 1024L).toInt()
                                lastT = now
                                lastB = received
                                gotBytes = received
                                totalBytes = total
                                if (total > 0) progress = received.toFloat() / total
                                onTick(progress)
                            }
                        }
                        fos.flush()
                    }
                    input.close()

                    if (total > 0 && part.length() < total) {
                        lastErr = "这个源只给了一半"
                        continue
                    }
                    if (out.exists()) out.delete()
                    if (!part.renameTo(out)) {
                        part.copyTo(out, overwrite = true)
                        part.delete()
                    }
                    if (out.length() < 1024 * 1024) {
                        out.delete()
                        lastErr = "下下来的包不对"
                        continue
                    }
                    file = out
                    speed = 0
                    speedKbps = 0
                    received = out.length()
                    gotBytes = received
                    totalBytes = received
                    total = out.length()
                    progress = 1f
                    state = READY
                    done(out, null)
                    return@Thread
                } catch (t: Throwable) {
                    lastErr = if (cancelled) "已取消" else
                        (t.javaClass.simpleName + " · " + (t.message ?: "断线"))
                    // 不删 .part：换下一个源接着续
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) {}
                }
                if (cancelled) break
            }
            speed = 0
            state = if (cancelled) IDLE else FAILED
            err = if (cancelled) "已取消" else lastErr.ifEmpty { "所有源都没下下来" }
            done(null, err)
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