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

class PackOffer(
    val lang: String,
    val id: String,
    val title: String,
    val note: String,
    val url: String
)

object PackCatalog {
    private const val BASE = "https://raw.githubusercontent.com/Maxx-EX/Anchor-App/main/packs/"

    val all = listOf(
        PackOffer("en", "phr", "短语动词", "240 条 · 动词 + 介词的老搭配，阅读里最容易被卡住的那批", BASE + "phrasal.anp"),
        PackOffer("en", "biz", "商务邮件", "60 条 · 开会、报价、催进度、道歉，写邮件直接抄", BASE + "biz.anp"),
        PackOffer("en", "root", "词根词缀", "166 条 · re-/un-/trans-/inter- 前缀挨个拆，认词速度靠它", BASE + "root.anp"),
        PackOffer("en", "confus", "易混词", "150 条 · 拼写差一两个字母、意思两码事，专治看错", BASE + "confus.anp"),
        PackOffer("en", "adv", "长难词", "300 条 · 九个字母以上，论文和雅思阅读绕不开的高阶词", BASE + "adv.anp"),
        PackOffer("ja", "otk", "二次元口语", "59 条 · 雑魚、ご主人様、草、エモい，看番和弹幕用", BASE + "ja-otaku.anp"),
        PackOffer("zh", "h3", "HSK3", "39 条 · 给外国朋友的中文扩展，日常对话高频", BASE + "zh-hsk3.anp")
    )

    fun forLang(lang: String): List<PackOffer> = all.filter { it.lang == lang }
}