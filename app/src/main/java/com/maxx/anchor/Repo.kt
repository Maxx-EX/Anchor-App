package com.maxx.anchor

import android.content.Context
import java.io.File
import java.util.Calendar

/**
 * 词库与进度的数据层。
 * 词库来自 assets/words.tsv（9000+ 词），解析交给 C；状态的持久化是 C 导出的二进制。
 */
object Repo {
    lateinit var ctx: Context
    var ready = false

    val levelNames = arrayOf("小学", "初中", "高中", "大学", "程序员")
    val levelKeys = arrayOf("p", "j", "h", "u", "c")

    var n = 0
    var word = arrayOf<String>()
    var mean = arrayOf<String>()
    var phon = arrayOf<String>()
    var ex = arrayOf<String>()
    var exCn = arrayOf<String>()
    var lv = IntArray(0)
    var byLevel = Array(5) { IntArray(0) }
    var levelCount = IntArray(5)

    // 今日
    var dayKey = ""
    var dayNew = 0
    var dayReview = 0
    var dayRight = 0
    var dayWrong = 0
    var streak = 0
    var lastDay = ""

    fun init(c: Context) {
        if (ready) return
        ctx = c.applicationContext
        val bytes = ctx.assets.open("words.tsv").readBytes()
        n = NativeCore.loadData(bytes)
        if (n <= 0) return

        word = arrayOfNulls<String>(n).map { "" }.toTypedArray()
        mean = arrayOfNulls<String>(n).map { "" }.toTypedArray()
        phon = arrayOfNulls<String>(n).map { "" }.toTypedArray()
        ex = arrayOfNulls<String>(n).map { "" }.toTypedArray()
        exCn = arrayOfNulls<String>(n).map { "" }.toTypedArray()
        lv = IntArray(n)

        val buckets = Array(5) { ArrayList<Int>() }
        for (i in 0 until n) {
            word[i] = NativeCore.field(i, NativeCore.F_WORD)
            phon[i] = NativeCore.field(i, NativeCore.F_PHON)
            mean[i] = NativeCore.field(i, NativeCore.F_MEAN).trim()
            ex[i] = NativeCore.field(i, NativeCore.F_EX)
            exCn[i] = NativeCore.field(i, NativeCore.F_EXCN)
            val k = NativeCore.field(i, NativeCore.F_LEVEL)
            val l = when (k.firstOrNull()) {
                'p' -> 0; 'j' -> 1; 'h' -> 2; 'u' -> 3; else -> 4
            }
            lv[i] = l
            buckets[l].add(i)
        }
        for (l in 0..4) {
            byLevel[l] = buckets[l].toIntArray()
            levelCount[l] = byLevel[l].size
        }

        restore()
        loadDay()
        ready = true
    }

    fun saveState() {
        try {
            val f = File(ctx.filesDir, "anchor.state")
            f.writeBytes(NativeCore.exportState())
        } catch (_: Throwable) {
        }
    }

    private fun restore() {
        val f = File(ctx.filesDir, "anchor.state")
        if (!f.exists()) return
        try {
            val r = NativeCore.importState(f.readBytes())
            if (r != 0) NativeCore.resetAll()
        } catch (_: Throwable) {
            NativeCore.resetAll()
        }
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
        val savedKey = sp.getString("dayKey", "") ?: ""
        if (savedKey == dayKey) {
            dayNew = sp.getInt("dayNew", 0)
            dayReview = sp.getInt("dayReview", 0)
            dayRight = sp.getInt("dayRight", 0)
            dayWrong = sp.getInt("dayWrong", 0)
        } else {
            dayNew = 0; dayReview = 0; dayRight = 0; dayWrong = 0
        }
        streak = sp.getInt("streak", 0)
        lastDay = sp.getString("lastDay", "") ?: ""
        if (lastDay.isNotEmpty() && lastDay != dayKey && lastDay != yesterdayKey()) streak = 0
    }

    fun saveDay() {
        Pref.p(ctx).edit()
            .putString("dayKey", dayKey)
            .putInt("dayNew", dayNew).putInt("dayReview", dayReview)
            .putInt("dayRight", dayRight).putInt("dayWrong", dayWrong)
            .putInt("streak", streak).putString("lastDay", lastDay)
            .apply()
    }

    fun bumpStreak() {
        if (lastDay == dayKey) return
        streak = if (lastDay == yesterdayKey()) streak + 1 else 1
        lastDay = dayKey
    }

    fun dueCount(): Int {
        val st = NativeCore.stats(-1, System.currentTimeMillis())
        return st[3]
    }

    fun resetAll() {
        NativeCore.resetAll()
        saveState()
        dayNew = 0; dayReview = 0; dayRight = 0; dayWrong = 0
        saveDay()
    }
}