package com.maxx.anchor

import android.media.MediaPlayer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 在线女声。系统自带 TTS 在不少国产机上是男声，或者干脆是十几年前的拼接音，
 * 所以这里给一条在线的路：拿一个女声的 mp3，落盘缓存，第二次就不走网络。
 * 失败就回落到系统 TTS，不会没声音。
 */
object Speech {
    private var mp: MediaPlayer? = null
    private var token = 0

    private fun urls(text: String): List<String> {
        val q = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val enc = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        val tl = when (Repo.langId) {
            "ja" -> "ja"
            "zh" -> "zh-CN"
            else -> "en"
        }
        val out = ArrayList<String>(4)
        // 有道是美音/日语女声，国内直连就通；百度那条做备份；Google 留给海外
        when (Repo.langId) {
            "ja" -> {
                out.add("https://dict.youdao.com/dictvoice?le=jap&audio=$enc&type=2")
                out.add("https://fanyi.baidu.com/gettts?lan=jp&text=$enc&spd=3&source=web")
            }
            "zh" -> {
                out.add("https://dict.youdao.com/dictvoice?le=zh&audio=$enc&type=2")
                out.add("https://fanyi.baidu.com/gettts?lan=zh&text=$enc&spd=3&source=web")
            }
            else -> {
                out.add("https://dict.youdao.com/dictvoice?audio=$enc&type=2")
                out.add("https://fanyi.baidu.com/gettts?lan=en&text=$enc&spd=3&source=web")
            }
        }
        out.add("https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=$tl&q=$enc")
        out.add("https://translate.googleapis.com/translate_tts?ie=UTF-8&client=tw-ob&tl=$tl&q=$enc")
        return out
    }

    private fun cacheFile(a: MainActivity, text: String): File {
        val dir = File(a.cacheDir, "voice").apply { mkdirs() }
        val name = Integer.toHexString((Repo.langId + "|" + text).hashCode()) + ".mp3"
        return File(dir, name)
    }

    /**
     * 没有缓存时：给网络一个很短的窗口，抢到真人就放真人，抢不到再交给调用方去合成。
     * 这样不会出现“第一下是电子音、第二下才正常”的割裂。
     */
    fun playWait(a: MainActivity, text: String, timeoutMs: Int, fail: () -> Unit): Boolean {
        val hit = cached(a, text)
        if (hit != null) {
            start(a, hit) {}
            return true
        }
        val mine = ++token
        Thread {
            val got = fetch(a, text, timeoutMs)
            a.runOnUiThread {
                if (mine != token) return@runOnUiThread
                if (got != null) start(a, got) {} else fail()
            }
        }.start()
        return true
    }

    /** 阻塞式抓一段，超时就放弃；给 playWait 用 */
    private fun fetch(a: MainActivity, text: String, timeoutMs: Int): File? {
        val target = cacheFile(a, text)
        if (target.exists() && target.length() > 1200) return target
        for (u in urls(text)) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(u).openConnection() as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AnchorApp")
                }
                if (conn.responseCode !in 200..299) continue
                val tmp = File(target.parentFile, target.name + ".tmp")
                conn.inputStream.use { ins ->
                    FileOutputStream(tmp).use { fos -> ins.copyTo(fos) }
                }
                if (tmp.length() < 1200) {
                    tmp.delete()
                    continue
                }
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return target
            } catch (_: Throwable) {
            } finally {
                try { conn?.disconnect() } catch (_: Throwable) {}
            }
        }
        return null
    }

    /** 同步抓一段（预热用），最多等 5 秒 */
    fun prefetchNow(a: MainActivity, text: String) {
        if (cached(a, text) != null) return
        fetch(a, text, 5000)
    }

    /** 这段文字有没有现成的录音 */
    fun cached(a: MainActivity, text: String): File? {
        val f = cacheFile(a, text)
        return if (f.exists() && f.length() > 1200) f else null
    }

    /** 已经有了就直接播，不联网 */
    fun playCached(a: MainActivity, f: File) {
        start(a, f) {}
    }

    /** 悄悄把这段录下来，下次就听到真人味了；失败无所谓 */
    fun prefetch(a: MainActivity, text: String) {
        if (cached(a, text) != null) return
        Thread {
            try {
                val target = cacheFile(a, text)
                if (target.exists() && target.length() > 1200) return@Thread
                for (u in urls(text)) {
                    var conn: HttpURLConnection? = null
                    try {
                        conn = (URL(u).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 4000
                            readTimeout = 6000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AnchorApp")
                        }
                        if (conn.responseCode !in 200..299) continue
                        val tmp = File(target.parentFile, target.name + ".tmp")
                        conn.inputStream.use { ins ->
                            FileOutputStream(tmp).use { fos -> ins.copyTo(fos) }
                        }
                        if (tmp.length() < 1200) {
                            tmp.delete()
                            continue
                        }
                        if (target.exists()) target.delete()
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                            tmp.delete()
                        }
                        break
                    } catch (_: Throwable) {
                    } finally {
                        try { conn?.disconnect() } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {
            }
        }.start()
    }

    /**
     * 接受就返回 true（异步播放）；连不上、被墙、文件不对都返回 false，让调用方用系统 TTS。
     */
    fun play(a: MainActivity, text: String, fallback: () -> Unit): Boolean {
        val target = cacheFile(a, text)
        if (target.exists() && target.length() > 1200) {
            start(a, target, fallback)
            return true
        }
        val mine = ++token
        Thread {
            var ok = false
            for (u in urls(text)) {
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 7000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AnchorApp")
                    }
                    if (conn.responseCode !in 200..299) continue
                    val tmp = File(target.parentFile, target.name + ".tmp")
                    conn.inputStream.use { ins ->
                        FileOutputStream(tmp).use { fos -> ins.copyTo(fos) }
                    }
                    if (tmp.length() < 1200) {
                        tmp.delete()
                        continue
                    }
                    if (target.exists()) target.delete()
                    ok = tmp.renameTo(target)
                    if (!ok) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                        ok = true
                    }
                    break
                } catch (_: Throwable) {
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) {}
                }
            }
            a.runOnUiThread {
                if (mine != token) return@runOnUiThread   // 已经念下一句了
                if (ok) start(a, target, fallback) else fallback()
            }
        }.start()
        return true
    }

    /** 慢速再念一遍（0.7 倍），听力跟不上的时候按一下长按 */
    fun slow(a: MainActivity, text: String): Boolean {
        val f = cached(a, text) ?: VoicePack.file(a, Repo.langId, text) ?: return false
        startAt(a, f, 0.7f) {}
        return true
    }

    private fun start(a: MainActivity, f: File, fallback: () -> Unit) = startAt(a, f, 1f, fallback)

    private fun startAt(a: MainActivity, f: File, speed: Float, fallback: () -> Unit) {
        try {
            mp?.release()
            val p = MediaPlayer()
            p.setDataSource(f.absolutePath)
            p.setOnCompletionListener { it.release(); if (mp === it) mp = null }
            p.setOnErrorListener { it2, _, _ ->
                it2.release(); if (mp === it2) mp = null
                fallback(); true
            }
            p.prepare()
            if (speed != 1f) {
                try {
                    p.playbackParams = p.playbackParams.setSpeed(speed)
                } catch (_: Throwable) {
                }
            }
            p.start()
            mp = p
            trim(a)
        } catch (_: Throwable) {
            try { mp?.release() } catch (_: Throwable) {}
            mp = null
            fallback()
        }
    }

    fun stop() {
        try { mp?.stop() } catch (_: Throwable) {}
        try { mp?.release() } catch (_: Throwable) {}
        mp = null
    }

    /** 缓存别无限长：超过 600 个就把旧的清掉一半 */
    private fun trim(a: MainActivity) {
        try {
            val dir = File(a.cacheDir, "voice")
            val fs = dir.listFiles() ?: return
            if (fs.size <= 600) return
            fs.sortedBy { it.lastModified() }.take(fs.size - 300).forEach { it.delete() }
        } catch (_: Throwable) {
        }
    }
}