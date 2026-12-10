package com.maxx.anchor

import android.content.Context
import android.graphics.Color
import android.os.Build

/** 双主题调色板：深色是墨蓝夜，浅色是米白纸。 */
class Pal(val dark: Boolean) {
    val bg = if (dark) 0xFF0B0D12.toInt() else 0xFFF7F6F2.toInt()
    val surf = if (dark) 0xFF151922.toInt() else 0xFFFFFFFF.toInt()
    val surf2 = if (dark) 0xFF1D2330.toInt() else 0xFFF0EEE7.toInt()
    val line = if (dark) 0xFF252E40.toInt() else 0xFFE3DFD4.toInt()
    val text = if (dark) 0xFFEDF1F8.toInt() else 0xFF171A21.toInt()
    val dim = if (dark) 0xFF8C99B0.toInt() else 0xFF6C7280.toInt()
    val accent = if (dark) 0xFF57E3B8.toInt() else 0xFF0E9F86.toInt()
    val accent2 = if (dark) 0xFF7C8CFF.toInt() else 0xFF4C5BE0.toInt()
    val warn = if (dark) 0xFFFF8A6B.toInt() else 0xFFE2603C.toInt()
    val onAccent = if (dark) 0xFF06121A.toInt() else 0xFFFFFFFF.toInt()

    fun alpha(c: Int, a: Float): Int = Color.argb((255 * a).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    fun mix(a: Int, b: Int, t: Float): Int {
        return Color.rgb(
            (Color.red(a) * (1 - t) + Color.red(b) * t).toInt(),
            (Color.green(a) * (1 - t) + Color.green(b) * t).toInt(),
            (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        )
    }

    companion object {
        fun resolve(ctx: Context, mode: Int): Pal {
            val sysDark = when {
                Build.VERSION.SDK_INT >= 30 -> (ctx.resources.configuration.uiMode and 0x30) == 0x20
                else -> true
            }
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

    fun load(ctx: Context) {
        val sp = p(ctx)
        themeMode = sp.getInt("theme", 0)
        newLimit = sp.getInt("newLimit", 20)
        reviewLimit = sp.getInt("reviewLimit", 120)
        voice = sp.getBoolean("voice", true)
        dayGoal = sp.getInt("goal", 30)
        onboarded = sp.getBoolean("onboarded", false)
    }

    fun save(ctx: Context) {
        p(ctx).edit().putInt("theme", themeMode).putInt("newLimit", newLimit)
            .putInt("reviewLimit", reviewLimit).putBoolean("voice", voice)
            .putInt("goal", dayGoal).putBoolean("onboarded", onboarded).apply()
    }
}