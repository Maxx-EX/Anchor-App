package com.maxx.anchor

import android.content.Context
import android.graphics.Color
import android.os.Build

/**
 * 双主题。深色是夜航舱（深靛 + 薄荷 + 紫罗兰），浅色是白昼（雾白 + 墨）。
 * 颜色都手调过，不用系统默认色，避免满屏 Material 味。
 */
class Pal(val dark: Boolean) {
    val bg = if (dark) 0xFF05070E.toInt() else 0xFFF4F7FD.toInt()
    val surf = if (dark) 0xFF0C1322.toInt() else 0xFFFFFFFF.toInt()
    val surf2 = if (dark) 0xFF141C2E.toInt() else 0xFFE9F0FA.toInt()
    val line = if (dark) 0xFF212C45.toInt() else 0xFFD8E2F1.toInt()
    val text = if (dark) 0xFFEAF2FF.toInt() else 0xFF0B1322.toInt()
    val dim = if (dark) 0xFF8195B4.toInt() else 0xFF64748B.toInt()
    val accent = if (dark) 0xFF5AF2C4.toInt() else 0xFF00A98B.toInt()
    val accent2 = if (dark) 0xFF9C8CFF.toInt() else 0xFF5B4DE8.toInt()
    val pink = if (dark) 0xFFFF8FB3.toInt() else 0xFFE7548A.toInt()
    val warn = if (dark) 0xFFFF8A6B.toInt() else 0xFFE2603C.toInt()
    val onAccent = if (dark) 0xFF04141A.toInt() else 0xFFFFFFFF.toInt()

    fun alpha(c: Int, a: Float): Int = Color.argb((255 * a).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    fun mix(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
        (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
        (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
    )

    companion object {
        fun resolve(ctx: Context, mode: Int): Pal {
            val sysDark = if (Build.VERSION.SDK_INT >= 30)
                (ctx.resources.configuration.uiMode and 0x30) == 0x20
            else
                (ctx.resources.configuration.uiMode and 0x30) == 0x20
            return Pal(when (mode) { 1 -> false; 2 -> true; else -> sysDark })
        }
    }
}

object Pref {
    private const val NAME = "anchor.prefs"
    fun p(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    var themeMode = 0          // 0 跟随系统 / 1 浅色 / 2 深色
    var newLimit = 20
    var reviewLimit = 120
    var voice = true
    var dayGoal = 30
    var onboarded = false
    var glossEn = false        // 英语模式：释义显示成英文（给学英语的外国人）
    var speechRate = 95        // 朗读语速，百分比
    var voiceFemale = true     // 已固定女声，留着是为兼容老存档
    var voiceStyle = 0         // 0 温柔 / 1 元气 / 2 沉稳，都是女声
    var voiceName = ""         // 手动指定的系统音色，空 = 自动挑
    var voiceSrc = 0   // 0 内置引擎 1 在线女声 2 系统
    var onlineTts = true       // 在线女声（需要联网，音质明显好）
    var autoSpeak = true       // 换到新词自动读一遍
    var skipUpdate = ""        // 这个版本号点过“稍后”，就别再弹

    fun load(ctx: Context) {
        val sp = p(ctx)
        themeMode = sp.getInt("theme", 0)
        newLimit = sp.getInt("newLimit", 20)
        reviewLimit = sp.getInt("reviewLimit", 120)
        voice = sp.getBoolean("voice", true)
        dayGoal = sp.getInt("goal", 30)
        onboarded = sp.getBoolean("onboarded", false)
        glossEn = sp.getBoolean("glossEn", false)
        speechRate = sp.getInt("speechRate", 95)
        voiceFemale = true
        voiceStyle = sp.getInt("voiceStyle", 0)
        voiceName = sp.getString("voiceName", "") ?: ""
        onlineTts = sp.getBoolean("onlineTts", true)
        voiceSrc = sp.getInt("voiceSrc", 0)
        autoSpeak = sp.getBoolean("autoSpeak", true)
        skipUpdate = sp.getString("skipUpdate", "") ?: ""
    }

    fun save(ctx: Context) {
        p(ctx).edit().putInt("theme", themeMode).putInt("newLimit", newLimit)
            .putInt("reviewLimit", reviewLimit).putBoolean("voice", voice)
            .putInt("goal", dayGoal).putBoolean("onboarded", onboarded)
            .putBoolean("glossEn", glossEn).putInt("speechRate", speechRate)
            .putBoolean("autoSpeak", autoSpeak)
            .putInt("voiceStyle", voiceStyle)
            .putString("voiceName", voiceName).putBoolean("onlineTts", onlineTts).putInt("voiceSrc", voiceSrc).putString("skipUpdate", skipUpdate).apply()
    }
}

/** 颜文字。放一处，别在界面里到处硬写。 */
object Kao {
    val hello = arrayOf(
        "(๑•̀ㅂ•́)و✧", "( ･ㅂ･)و̑̑", "ヾ(≧▽≦*)o", "( •̀ ω •́ )✧", "ヽ(•̀ω•́ )ゝ"
    )
    val right = arrayOf(
        "✧*。٩(ˊωˋ*)و✧*。", "(๑˃̵ᴗ˂̵)و", "ヽ(´▽｀)/", "( ﹡ˆoˆ﹡ )", "٩(◕‿◕)۶"
    )
    val close = arrayOf(
        "(´･_･`)", "( ˘･з･)", "(｡•́︿•̀｡)", "( ；∀；)", "(・_・;)"
    )
    val empty = arrayOf(
        "(・∀・)つ 这里空着", "ヽ(￣ω￣(。。 )ゞ 慢慢来", "( ˘ω˘ ) zzZ 还没到复习时间"
    )
    val done = arrayOf(
        "今日份结束啦 (๑•̀ㅂ•́)و✧", "收工 ヽ(•̀ω•́ )ゝ", "打卡完成 ✧(≖ ◡ ≖✿)"
    )
    fun pick(arr: Array<String>): String = arr[(Math.random() * arr.size).toInt().coerceIn(0, arr.size - 1)]
}