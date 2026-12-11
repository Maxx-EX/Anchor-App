package com.maxx.anchor

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 最小的网络层：只要能把一个 TSV 拉下来就够了，不引 okhttp。 */
object Remote {
    private const val MAX = 6 * 1024 * 1024

    fun fetch(url: String, done: (ByteArray?, String?) -> Unit) {
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val u = URL(url)
                conn = (u.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 25000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AnchorApp/1.1")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    done(null, "服务器回了 $code")
                    return@Thread
                }
                val len = conn.contentLength
                if (len > MAX) {
                    done(null, "文件太大（${len / 1024} KB）")
                    return@Thread
                }
                val input = conn.inputStream
                val bos = ByteArrayOutputStream(1 shl 16)
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > MAX) {
                        done(null, "内容超过 6 MB，先别装了")
                        return@Thread
                    }
                    bos.write(buf, 0, r)
                }
                input.close()
                val bytes = bos.toByteArray()
                if (bytes.isEmpty()) done(null, "拿到的是空文件") else done(bytes, null)
            } catch (t: Throwable) {
                done(null, t.javaClass.simpleName + " · " + (t.message ?: "网络不给力"))
            } finally {
                try { conn?.disconnect() } catch (_: Throwable) {}
            }
        }.start()
    }
}

/** 一个地址不通就换下一个，别让用户对着转圈等 */
fun Remote.fetchAny(urls: List<String>, done: (ByteArray?, String?) -> Unit) {
    if (urls.isEmpty()) {
        done(null, "都连不上")
        return
    }
    fetch(urls[0]) { b, e ->
        if (b != null) done(b, null) else fetchAny(urls.drop(1), done)
    }
}

class PackOffer(
    val lang: String,
    val id: String,
    val title: String,
    val note: String,
    val file: String,
    val version: Int,
    val words: Int,
    val size: Int,
    val fmt: String = "json"
) {
    val url: String get() = PackCatalog.BASE + file
    val urls: List<String> get() = listOf(PackCatalog.BASE + file, PackCatalog.MIRROR + file)
}

object PackCatalog {
    const val BASE = "https://raw.githubusercontent.com/Maxx-EX/Anchor-App/main/packs/"

    /** jsDelivr 国内通常比 raw 快，raw 挂了就走它（有十几小时缓存，词包这种不变文件正好） */
    const val MIRROR = "https://cdn.jsdelivr.net/gh/Maxx-EX/Anchor-App@main/packs/"

    /** 离线兜底清单，联网后会被 manifest.json 覆盖 */
    private val defaults = listOf(
        PackOffer("en", "phr", "短语动词", "动词 + 介词的老搭配，阅读里最容易卡住的那批", "phrasal.anp", 3, 164, 0),
        PackOffer("en", "biz", "商务邮件", "开会、报价、催进度、道歉，写邮件直接抄", "biz.anp", 3, 60, 0),
        PackOffer("en", "root", "词根词缀", "re-/un-/trans-/inter- 前缀挨个拆，认词速度靠它", "root.anp", 3, 166, 0),
        PackOffer("en", "confus", "易混词", "拼写差一两个字母、意思两码事，专治看错", "confus.anp", 3, 150, 0),
        PackOffer("en", "adv", "长难词", "九个字母以上，论文和雅思阅读绕不开的高阶词", "adv.anp", 3, 300, 0),
        PackOffer("ja", "otk", "二次元口语", "738 条：敬称、弹幕、手游、中二、口癖、恋爱", "ja-otaku.anp", 5, 738, 0),
        PackOffer("zh", "h3", "HSK3", "给外国朋友的中文扩展，日常对话高频", "zh-hsk3.anp", 3, 39, 0)
    )

    @Volatile
    var all: List<PackOffer> = defaults
        private set

    @Volatile
    var checkedAt: Long = 0L
        private set

    /** 清单里写的 App 版本，词包页会显示，方便判断要不要更新本体 */
    @Volatile
    var appVersion: String = "1.10.1"
        private set

    fun noteRemoteVersion(v: String) {
        if (v.isNotEmpty()) appVersion = v
    }

    @Volatile
    var schema: Int = 1
        private set

    fun forLang(lang: String): List<PackOffer> = all.filter { it.lang == lang }

    /** 拉远端清单；失败就沿用旧清单，不打断界面 */
    fun refresh(done: (Boolean) -> Unit) {
        Remote.fetchAny(listOf(BASE + "manifest.json", MIRROR + "manifest.json")) { bytes, _ ->
            var ok = false
            if (bytes != null) {
                ok = try {
                    val root = org.json.JSONObject(String(bytes, Charsets.UTF_8))
                    root.optJSONObject("app")?.let {
                        appVersion = it.optString("versionName", appVersion)
                    }
                    schema = root.optInt("schema", 1)
                    val arr = root.optJSONArray("packs")
                    if (arr == null || arr.length() == 0) false else {
                        val list = ArrayList<PackOffer>(arr.length())
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            list.add(
                                PackOffer(
                                    o.optString("lang", "en"),
                                    o.optString("id"),
                                    o.optString("name", o.optString("id")),
                                    o.optString("note"),
                                    o.optString("file"),
                                    o.optInt("version", 1),
                                    o.optInt("words", 0),
                                    o.optInt("size", 0),
                                    o.optString("fmt", "json")
                                )
                            )
                        }
                        if (list.isEmpty()) false else { all = list; true }
                    }
                } catch (t: Throwable) {
                    false
                }
            }
            if (ok) checkedAt = System.currentTimeMillis()
            done(ok)
        }
    }
}
