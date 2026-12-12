package com.maxx.anchor

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar

/** 一个阶段 = 词库里的一个层级，下载的拓展包也算一个阶段。 */
class Stage(
    val id: String,
    val name: String,
    val sub: String,
    val pack: Boolean = false
)

/** 语言模式：中国人学英语 / 中国人学日语 / 外国人学中文 */
class LangMode(
    val id: String,
    val name: String,
    val nativeName: String,
    val asset: String,
    val stages: List<Stage>
)

object Repo {
    lateinit var ctx: Context
    var ready = false
        private set

    val modes = arrayListOf(
        LangMode(
            "en", "英语", "English", "words.anp", arrayListOf(
                Stage("p", "小学", "PEP 3–6"),
                Stage("j", "初中", "PEP 7–9"),
                Stage("h", "高中", "必修 + 选修"),
                Stage("u", "大学", "CET4 / CET6"),
                Stage("i", "考研·留学", "考研 / 雅思 / 托福 / SAT"),
                Stage("g", "学术", "GRE / GMAT / 专八"),
                Stage("x", "扩展", "语料高频，不进考试但常见"),
                Stage("c", "程序员", "工程语境")
            )
        ),
        LangMode(
            "ja", "日语", "日本語", "words_ja.anp", arrayListOf(
                Stage("n5", "入门", "N5 · 732"),
                Stage("n4", "进阶", "N4 · 770"),
                Stage("n3", "熟练", "N3 · 1887"),
                Stage("n2", "进阶+", "N2 · 3204"),
                Stage("n1", "精通", "N1 · 4047")
            )
        ),
        LangMode(
            "zh", "中文", "中文 · 给外国人", "words_zh.anp", arrayListOf(
                Stage("h1", "起步", "HSK1"),
                Stage("h2", "日常", "HSK2"),
                Stage("h3", "出行", "HSK3"),
                Stage("h4", "工作", "HSK4"),
                Stage("h5", "阅读", "HSK5"),
                Stage("h6", "报刊", "HSK6"),
                Stage("h7", "高级", "HSK7–9")
            )
        )
    )

    var langId = "en"
    var stageId = "p"
    var n = 0
    var word = arrayOf<String>()
    var mean = arrayOf<String>()
    var lv = arrayOf<String>()

    /* 音标/例句/搭配只在真要显示的时候去 C 里取，15k 词不是一个一个搬进 Kotlin 的 */
    private val extraCache = HashMap<Int, Array<String>>()

    fun extra(i: Int): Array<String> {
        extraCache[i]?.let { return it }
        val a = arrayOf(
            NativeCore.field(i, NativeCore.F_PHON),
            NativeCore.field(i, NativeCore.F_POS),
            NativeCore.field(i, NativeCore.F_EX),
            NativeCore.field(i, NativeCore.F_EXCN),
            NativeCore.field(i, NativeCore.F_PHRASE),
            NativeCore.field(i, NativeCore.F_EXTRA)
        )
        if (extraCache.size > 4000) extraCache.clear()
        extraCache[i] = a
        return a
    }

    fun phonOf(i: Int): String = extra(i)[0]
    fun posOf(i: Int): String = extra(i)[1]

    /** 词性翻成人话：中文用「名词/动词」，英文保留 n./v. 的写法 */
    private val zhPos = mapOf(
        "n" to "名词", "v" to "动词", "a" to "形容词", "d" to "副词",
        "m" to "数量词", "q" to "量词", "t" to "时间词", "f" to "方位词",
        "p" to "介词", "c" to "连词", "r" to "代词", "u" to "助词",
        "e" to "叹词", "o" to "拟声词", "i" to "成语", "l" to "习语",
        "j" to "简称", "g" to "语素", "h" to "前缀", "k" to "后缀",
        "nr" to "人名", "ns" to "地名", "nz" to "专名", "x" to "其他"
    )

    fun posLabel(i: Int): String {
        val raw = posOf(i).trim()
        if (raw.isEmpty()) return ""
        if (langId == "zh") {
            return raw.split(",", " ").mapNotNull { zhPos[it.trim()] }.distinct()
                .joinToString("／").ifEmpty { raw }
        }
        if (langId == "en") {
            return raw.split(",", " ").map {
                when (it.trim().lowercase()) {
                    "n" -> "n."; "v" -> "v."; "a", "adj" -> "adj."
                    "ad", "adv" -> "adv."; "prep" -> "prep."; "conj" -> "conj."
                    "pron" -> "pron."; "num" -> "num."; "art" -> "art."
                    "int" -> "int."; "vt" -> "vt."; "vi" -> "vi."
                    else -> it.trim()
                }
            }.filter { it.isNotEmpty() }.distinct().joinToString(" ")
        }
        return raw
    }
    fun exOf(i: Int): String = extra(i)[2]
    fun exCnOf(i: Int): String = extra(i)[3]
    fun phrOf(i: Int): String = extra(i)[4]
    fun extOf(i: Int): String = extra(i)[5]

    /** 英语模式下可以切成英文释义（给学英语的外国人用） */
    var glossEn = false

    /** 搜索和高频取义用这个：不碰 JNI，直接吃内存里的数组 */
    fun glossFast(i: Int): String =
        if (langId == "en" && glossEn) extOf(i) else mean[i]

    fun glossOf(i: Int): String {
        if (langId == "en" && glossEn) {
            val d = extOf(i)
            if (d.isNotEmpty()) return d
        }
        return mean[i]
    }
    var stageOf = IntArray(0)

    /** 下载来的词包：id -> 显示名 */
    val packs = linkedMapOf<String, String>()

    /** 已装词包的内容版本（读 ANPK 头拿的） */
    val packVer = HashMap<String, Int>()

    private var stageIds: List<String> = emptyList()
    private var stageIdx = HashMap<String, IntArray>()

    var queue: IntArray = IntArray(0)
    var load = 1f

    var dayNew = 0
    var dayReview = 0
    var dayRight = 0
    var dayWrong = 0
    var streak = 0
    var lastDay = ""
    private var dayKey = ""

    fun mode(): LangMode = modes.firstOrNull { it.id == langId } ?: modes[0]

    /** 当前语言下可选的阶段：内置层级 + 已下载的词包 */
    private var stagesCache: List<Stage>? = null
    private var stagesKey = ""

    fun stages(): List<Stage> {
        val key = langId + "|" + packs.size + "|" + packs.keys.joinToString(",") + "|" +
            (packs.values.joinToString(","))
        stagesCache?.let { if (stagesKey == key) return it }
        val base = mode().stages
        val list = if (packs.isEmpty()) base else base + packs.map { Stage(it.key, it.value, "拓展包", true) }
        stagesCache = list
        stagesKey = key
        return list
    }

    fun stage(): Stage = stages().firstOrNull { it.id == stageId } ?: stages()[0]

    fun init(c: Context) {
        ctx = c.applicationContext
        langId = Pref.p(ctx).getString("lang", "en") ?: "en"
        glossEn = Pref.p(ctx).getBoolean("glossEn", false)
        if (modes.none { it.id == langId }) langId = "en"
        scanPacks()
        val m = mode()
        stageId = Pref.p(ctx).getString("stage_$langId", "") ?: ""
        if (stages().none { it.id == stageId }) stageId = m.stages[0].id
        load(false)
    }

    fun scanPacks() {
        packs.clear()
        val dir = File(ctx.filesDir, "packs/$langId")
        if (!dir.isDirectory) return
        dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            val id = when {
                f.name.endsWith(".anp") -> f.name.removeSuffix(".anp")
                f.name.endsWith(".tsv") -> f.name.removeSuffix(".tsv")
                else -> null
            }
            if (id != null) packs[id] = Pref.p(ctx).getString("packname_$id", null) ?: id
        }
    }

    /**
     * 载入当前语言：assets 底库 + 已下载词包，拼成一块交给 C 解析。
     * 之前所有阶段过滤会被清空，重建索引。
     */
    fun load(restore: Boolean = true) {
        ready = false
        NativeCore.beginPack()
        try {
            NativeCore.addPack(ctx.assets.open(mode().asset).readBytes(), null)
        } catch (t: Throwable) {
            n = 0
            return
        }
        packVer.clear()
        val dir = File(ctx.filesDir, "packs/$langId")
        if (dir.isDirectory) {
            dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
                val id = when {
                    f.name.endsWith(".anp") -> f.name.removeSuffix(".anp")
                    f.name.endsWith(".tsv") -> f.name.removeSuffix(".tsv")
                    else -> return@forEach
                }
                try {
                    val b = f.readBytes()
                    // 载荷可能是 JSON（1.5 起）也可能是老的 TSV，按首字符分流；
                    // 解密仍在 C 里做，这里只把明文转成 C 能吃的 9 列。
                    val text = String(plainOf(b), Charsets.UTF_8)
                    val tsv = if (PackJson.looksLikeJson(text)) PackJson.toTsv(text) else text
                    if (NativeCore.addPack(tsv.toByteArray(Charsets.UTF_8), id) > 0) {
                        NativeCore.packInfo(b)?.let { packVer[id] = it[1] }
                    }
                } catch (_: Throwable) {
                }
            }
        }
        val total = NativeCore.endPack()
        if (total <= 0) { n = 0; return }
        n = total

        word = Array(n) { "" }
        mean = Array(n) { "" }
        lv = Array(n) { "" }
        extraCache.clear()
        stageOf = IntArray(n)

        val stageList = stages()
        stageIds = stageList.map { it.id }
        val stageMap = HashMap<String, Int>(stageList.size * 2)
        stageIds.forEachIndexed { idx, id -> stageMap[id] = idx }

        val buf = java.nio.ByteBuffer.wrap(NativeCore.indexBlob()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val cnt = buf.int
        val m = minOf(cnt, n)
        val counts = IntArray(stageIds.size + 1)
        // 一遍读进来，顺便数一下每层有多少词；用基本类型数组，省掉 5 万个装箱
        for (i in 0 until m) {
            val lb = ByteArray(buf.get().toInt() and 0xff)
            buf.get(lb)
            val k = String(lb, Charsets.UTF_8)
            val wb = ByteArray(buf.short.toInt() and 0xffff)
            buf.get(wb)
            word[i] = String(wb, Charsets.UTF_8)
            val mb = ByteArray(buf.short.toInt() and 0xffff)
            buf.get(mb)
            mean[i] = String(mb, Charsets.UTF_8)
            lv[i] = k
            val si = stageMap[k] ?: -1
            stageOf[i] = si
            counts[if (si < 0) stageIds.size else si]++
        }
        // 再按计数分桶，一次填满，不用反复扩容
        val slots = Array(counts.size) { IntArray(counts[it]) }
        val cursor = IntArray(counts.size)
        for (i in 0 until m) {
            val si = stageOf[i]
            val b = if (si < 0) stageIds.size else si
            slots[b][cursor[b]++] = i
        }
        stageIdx = HashMap(stageIds.size * 2)
        stageIds.forEachIndexed { idx, id -> stageIdx[id] = slots[idx] }
        if (counts[stageIds.size] > 0) stageIdx[""] = slots[stageIds.size]

        restoreState()
        NativeCore.setFilter(null)
        queue = IntArray(0)
        load = 1f
        loadDay()
        ready = true
    }

    fun switchLang(id: String) {
        if (id == langId) return
        saveState()
        langId = id
        Pref.p(ctx).edit().putString("lang", id).apply()
        scanPacks()
        val m = mode()
        val saved = Pref.p(ctx).getString("stage_$langId", "") ?: ""
        stageId = if (stages().any { it.id == saved }) saved else m.stages[0].id
        load()
    }

    fun setStage(id: String) {
        onlyIds = null
        stageId = id
        Pref.p(ctx).edit().putString("stage_$langId", id).apply()
        queue = IntArray(0)
    }

    /** 当前阶段的词索引集合，交给 C 做过滤 */
    fun stageFilter(): IntArray {
        if (stageIdx.containsKey(stageId)) return stageIdx[stageId] ?: IntArray(0)
        // 拓展包是按包名当层级写进来的
        return stageIdx[stageId] ?: IntArray(0)
    }

    fun stageCount(id: String): Int = stageIdx[id]?.size ?: 0

    /** 只练指定的一批词（每日回忆里的错词）；null = 回到正常阶段 */
    var onlyIds: IntArray? = null

    /** 组队。规模上去以后这一步放到后台线程跑。 */
    fun buildQueue(newLimit: Int, reviewLimit: Int, ratio: Int) {
        val f = onlyIds ?: stageFilter()
        NativeCore.setFilter(if (f.isEmpty()) null else f)
        val now = System.currentTimeMillis()
        val pack = NativeCore.buildQueue(newLimit, reviewLimit, ratio, now)
        if (pack.size >= 2) {
            load = pack[pack.size - 1] / 1000f
            queue = pack.copyOfRange(0, pack.size - 2)
        } else {
            load = 1f
            queue = IntArray(0)
        }
    }

    fun dueCount(): Int = try {
        NativeCore.stats(-1, System.currentTimeMillis())[3]
    } catch (t: Throwable) {
        0
    }

    fun learnedCount(): Int = try {
        NativeCore.stats(-1, System.currentTimeMillis())[1]
    } catch (t: Throwable) {
        0
    }

    fun masteredCount(): Int = try {
        NativeCore.stats(-1, System.currentTimeMillis())[2]
    } catch (t: Throwable) {
        0
    }

    private fun stateFile(): File = File(ctx.filesDir, "state_$langId.bin")

    fun saveState() {
        try {
            stateFile().writeBytes(NativeCore.exportState())
        } catch (_: Throwable) {
        }
    }

    private fun restoreState() {
        val f = stateFile()
        if (!f.exists()) { NativeCore.resetAll(); return }
        try {
            val b = f.readBytes()
            val r = NativeCore.importState(b)
            if (r >= 0) return
            if (r == -4) {
                /* 1.2.x 的老存档是按位置存的，用旧的词序指纹表翻译一遍 */
                val map = try {
                    NativeCore.decryptBytes(ctx.assets.open("map_$langId.anp").readBytes())
                } catch (t: Throwable) {
                    null
                }
                if (map != null && NativeCore.importLegacyState(b, map) >= 0) {
                    saveState()
                    return
                }
            }
            NativeCore.resetAll()
        } catch (t: Throwable) {
            NativeCore.resetAll()
        }
    }

    fun export(): ByteArray = NativeCore.exportState()

    fun importBytes(b: ByteArray): Boolean = try {
        val r = NativeCore.importState(b)
        val ok = if (r >= 0) true else if (r == -4) {
            val map = NativeCore.decryptBytes(ctx.assets.open("map_$langId.anp").readBytes())
            map != null && NativeCore.importLegacyState(b, map) >= 0
        } else false
        if (ok) saveState()
        ok
    } catch (t: Throwable) {
        false
    }

    fun resetAll() {
        NativeCore.resetAll()
        saveState()
        dayNew = 0; dayReview = 0; dayRight = 0; dayWrong = 0
        saveDay()
    }

    fun todayKey(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}-${c.get(Calendar.DAY_OF_MONTH)}"
    }

    private fun yesterdayKey(): String {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -1)
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}-${c.get(Calendar.DAY_OF_MONTH)}"
    }

    fun loadDay() {
        val sp = Pref.p(ctx)
        dayKey = todayKey()
        if ((sp.getString("dayKey_$langId", "") ?: "") == dayKey) {
            dayNew = sp.getInt("dayNew_$langId", 0)
            dayReview = sp.getInt("dayReview_$langId", 0)
            dayRight = sp.getInt("dayRight_$langId", 0)
            dayWrong = sp.getInt("dayWrong_$langId", 0)
            todayLog.clear()
            todayLog.addAll(decodeLog(sp.getString("log_$langId", "") ?: ""))
        } else {
            dayNew = 0; dayReview = 0; dayRight = 0; dayWrong = 0
            todayLog.clear()
            sp.edit().remove("log_$langId").apply()
        }
        streak = sp.getInt("streak_$langId", 0)
        lastDay = sp.getString("lastDay_$langId", "") ?: ""
        if (lastDay.isNotEmpty() && lastDay != dayKey && lastDay != yesterdayKey()) streak = 0
    }

    fun saveDay() {
        Pref.p(ctx).edit()
            .putString("dayKey_$langId", dayKey)
            .putInt("dayNew_$langId", dayNew).putInt("dayReview_$langId", dayReview)
            .putInt("dayRight_$langId", dayRight).putInt("dayWrong_$langId", dayWrong)
            .putInt("streak_$langId", streak).putString("lastDay_$langId", lastDay)
            .apply()
    }

    /** 今日流水：谁、哪个通道、对不对、什么时候。给「每日回忆」页用。 */
    class Answer(val idx: Int, val ch: Int, val ok: Boolean, val ts: Long)

    val todayLog = ArrayList<Answer>()

    private var logDirty = false
    private var logWrites = 0

    fun logAnswer(idx: Int, ch: Int, ok: Boolean) {
        if (todayLog.size >= 4 && todayLog.last().idx == idx && todayLog.last().ok == ok) return
        todayLog.add(Answer(idx, ch, ok, System.currentTimeMillis()))
        if (todayLog.size > 400) todayLog.removeAt(0)
        logDirty = true
        // 每道题都把整串流水写一遍太浪费，攒 8 题再落盘
        if (++logWrites % 8 == 0) flushLog()
    }

    /** 把攒着的答题流水写下去；离开页面、切后台时也要调 */
    fun flushLog() {
        if (!logDirty) return
        logDirty = false
        try {
            Pref.p(ctx).edit().putString("log_$langId", encodeLog()).apply()
        } catch (_: Throwable) {
        }
    }

    private fun encodeLog(): String =
        todayLog.joinToString("|") { "${it.idx},${it.ch},${if (it.ok) 1 else 0},${it.ts}" }

    private fun decodeLog(raw: String): ArrayList<Answer> {
        val out = ArrayList<Answer>()
        for (part in raw.split("|")) {
            val f = part.split(",")
            if (f.size != 4) continue
            val idx = f[0].toIntOrNull() ?: continue
            val ch = f[1].toIntOrNull() ?: 0
            val ts = f[3].toLongOrNull() ?: 0L
            if (idx in 0 until n) out.add(Answer(idx, ch, f[2] == "1", ts))
        }
        return out
    }

    /** 今天错过的词（去重，按最后一次错的时间倒序） */
    fun missedToday(): List<Int> {
        val seen = LinkedHashMap<Int, Boolean>()
        for (a in todayLog) {
            if (!a.ok) seen[a.idx] = true else if (seen[a.idx] == true) seen.remove(a.idx)
        }
        return seen.keys.toList().reversed()
    }

    fun bumpStreak() {
        if (lastDay == dayKey) return
        streak = if (lastDay == yesterdayKey()) streak + 1 else 1
        lastDay = dayKey
    }

    /** 装好的词包：写文件 + 立刻重建索引 */
    /** 容器解密；不是 ANPK 的原样返回（兼容别人给的裸 tsv） */
    fun plainOf(bytes: ByteArray): ByteArray {
        if (bytes.size < 4 || bytes[0] != 0x41.toByte() || bytes[1] != 0x4E.toByte() ||
            bytes[2] != 0x50.toByte() || bytes[3] != 0x4B.toByte()
        ) return bytes
        return try {
            NativeCore.decryptBytes(bytes) ?: ByteArray(0)
        } catch (t: Throwable) {
            ByteArray(0)
        }
    }

    /** 词包第一列统一改成包 id，外层怎么写的都不影响阶段 */
    private fun retag(text: ByteArray, id: String): ByteArray {
        if (text.isEmpty()) return text
        val out = StringBuilder(text.size + 32)
        String(text, Charsets.UTF_8).lineSequence().forEach { line ->
            if (line.isEmpty()) return@forEach
            val tab = line.indexOf('\t')
            out.append(id).append(if (tab >= 0) line.substring(tab) else "").append('\n')
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    fun countPack(bytes: ByteArray): Int {
        val t = String(plainOf(bytes), Charsets.UTF_8)
        if (PackJson.looksLikeJson(t)) return PackJson.count(t, 0)
        return t.count { it == '\n' } + if (t.isNotEmpty() && !t.endsWith("\n")) 1 else 0
    }

    fun isContainer(bytes: ByteArray): Boolean =
        bytes.size > 28 && bytes[0] == 0x41.toByte() && bytes[1] == 0x4E.toByte() &&
            bytes[2] == 0x50.toByte() && bytes[3] == 0x4B.toByte()

    fun installPack(id: String, title: String, bytes: ByteArray): Boolean {
        val plain = plainOf(bytes)
        if (plain.isEmpty()) return false
        val text = String(plain, Charsets.UTF_8)
        val usable =
            if (PackJson.looksLikeJson(text)) PackJson.toTsv(text).isNotEmpty() else text.isNotBlank()
        if (!usable) return false
        return try {
            val dir = File(ctx.filesDir, "packs/$langId")
            if (!dir.isDirectory) dir.mkdirs()
            val ext = if (isContainer(bytes)) "anp" else "tsv"
            File(dir, "$id.$ext").writeBytes(bytes)
            Pref.p(ctx).edit().putString("packname_$id", title).apply()
            scanPacks()
            load()
            setStage(id)
            true
        } catch (t: Throwable) {
            false
        }
    }

    fun removePack(id: String) {
        try {
            File(ctx.filesDir, "packs/$langId/$id.anp").delete()
            File(ctx.filesDir, "packs/$langId/$id.tsv").delete()
        } catch (_: Throwable) {
        }
        packs.remove(id)
        Pref.p(ctx).edit().remove("packname_$id").apply()
        if (stageId == id) stageId = mode().stages[0].id
        load()
    }
}