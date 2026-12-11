package com.maxx.anchor

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * 随包带走的真人读音。常用词的录音（有道那套女声）直接打进 assets，
 * 一个词一个 mp3，文件名是 sha1 前 20 位。命中就放真人，没命中才走 espeak。
 * 好处是不用联网、也不用听电子音；代价是包大了几十兆。
 */
object VoicePack {

    private val index = HashMap<String, HashSet<String>>()

    private fun digest(text: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val b = md.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(20)
        // 注意按字节取值要抹掉符号位，否则会变成 ffffff 开头
        for (i in 0 until 10) sb.append(String.format("%02x", b[i].toInt() and 0xff))
        return sb.toString()
    }

    @Synchronized
    private fun names(ctx: Context, lang: String): HashSet<String> {
        index[lang]?.let { return it }
        val set = HashSet<String>(2048)
        try {
            ctx.assets.list("voice/$lang")?.forEach { if (it.endsWith(".mp3")) set.add(it) }
        } catch (_: Throwable) {
        }
        index[lang] = set
        return set
    }

    fun has(ctx: Context, lang: String, text: String): Boolean =
        names(ctx, lang).contains(digest(text) + ".mp3")

    /** 把词条对应的 mp3 取到缓存目录（只拷一次），返回可播的文件 */
    fun file(ctx: Context, lang: String, text: String): File? {
        if (!has(ctx, lang, text)) return null
        val name = digest(text) + ".mp3"
        val dir = File(ctx.cacheDir, "vp/$lang").apply { mkdirs() }
        val out = File(dir, name)
        if (out.isFile && out.length() > 1200) return out
        return try {
            val tmp = File(dir, name + ".tmp")
            ctx.assets.open("voice/$lang/$name").use { ins ->
                tmp.outputStream().use { fos -> ins.copyTo(fos) }
            }
            if (tmp.length() < 1200) {
                tmp.delete()
                null
            } else {
                if (out.exists()) out.delete()
                if (!tmp.renameTo(out)) {
                    tmp.copyTo(out, overwrite = true)
                    tmp.delete()
                }
                out
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** 启动时后台把索引建好，第一次点朗读不用等 list() */
    fun warm(ctx: Context) {
        Thread {
            try {
                names(ctx, Repo.langId)
            } catch (_: Throwable) {
            }
        }.start()
    }

    fun count(ctx: Context, lang: String): Int = names(ctx, lang).size
}