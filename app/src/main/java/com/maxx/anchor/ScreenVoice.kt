package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * 声音页。三条路：
 *   内置引擎 —— espeak-ng 编进 so 里，离线、立刻出声，音色是合成的电子女声；
 *   在线女声 —— 词典那套真人录音，最自然，第一次要联网；
 *   系统音色 —— 手机自带的 TTS，什么机器什么味。
 */
object ScreenVoice {

    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(a.header("声音", "先听，再选"))

        /* 三种来源 */
        col.addView(ui.section("朗读用哪个"))
        val opts = arrayOf(
            Triple("内置引擎", "espeak-ng 已经编进 App，离线也能读，开口就出声。音色是合成的电子女声，胜在稳定。", 0),
            Triple("在线女声", "词典那套真人录音，最像人。第一次要联网，之后走缓存。", 1),
            Triple("系统音色", "手机自带的 TTS。各家差别很大，下面可以逐个试听。", 2)
        )
        for (o in opts) {
            val on = Pref.voiceSrc == o.third
            val c = ui.card(18f)
            val head = LinearLayout(a)
            head.orientation = LinearLayout.HORIZONTAL
            head.gravity = Gravity.CENTER_VERTICAL
            head.addView(ui.tv(o.first, 14.5f, if (on) pal.accent else pal.text, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(ui.pill(if (on) "在用" else "选它", if (on) pal.accent else pal.dim))
            c.addView(head)
            c.addView(ui.space(6f))
            c.addView(ui.tv(o.second, 11.5f, pal.dim))
            c.addView(ui.space(10f))
            val row = LinearLayout(a)
            row.orientation = LinearLayout.HORIZONTAL
            row.addView(ui.ghost("听一句") { listen(a, o.third) },
                LinearLayout.LayoutParams(0, ui.dp(38f), 1f))
            if (!on) {
                val gap = View(a)
                row.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
                row.addView(ui.primary("用这个") {
                    Pref.voiceSrc = o.third
                    Pref.save(a)
                    a.toast("换成" + o.first + "了")
                    listen(a, o.third)
                    a.open(4)
                }, LinearLayout.LayoutParams(0, ui.dp(38f), 1f))
            }
            c.addView(row)
            col.addView(c)
        }

        /* 内置引擎细节 */
        col.addView(ui.section("内置引擎"))
        val eng = ui.card(18f)
        val ok = OfflineTts.available(a)
        eng.addView(ui.tv(
            if (ok) "已就绪：英语、日语、中文都能读，不联网。" else "还没解开语音数据，第一次朗读时会自动解开（约 3.6MB）。",
            12.5f, if (ok) pal.text else pal.dim))
        eng.addView(ui.space(8f))
        eng.addView(ui.tv("英语 en-us / 日语 ja / 中文 cmn，都套了女声变体（+f3）。语速和音高跟着上面「女声风格」的设置走。",
            11.5f, pal.dim))
        eng.addView(ui.space(10f))
        eng.addView(ui.ghost("重新解一次语音数据") {
            try {
                java.io.File(a.filesDir, "espeak.stamp").delete()
                a.toast("下次朗读会重新解开")
            } catch (_: Throwable) {
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        col.addView(eng)

        /* 系统音色列表 */
        col.addView(ui.section("系统音色"))
        val all = a.allVoices()
        if (all.isEmpty()) {
            val c = ui.card(18f)
            c.addView(ui.tv("这台机器没报出可选音色，可能是引擎只给了一种。", 12.5f, pal.dim))
            c.addView(ui.space(8f))
            c.addView(ui.ghost("再找一次") { a.open(4) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
            col.addView(c)
        } else {
            col.addView(ui.tv("点了就试听，听着像女生再留着。列表来自系统引擎，换引擎（比如装 Google 文字转语音）会变。",
                11.5f, pal.dim))
            col.addView(ui.space(8f))
            for (v in all) {
                val rowv = ui.card(15f)
                val head = LinearLayout(a)
                head.orientation = LinearLayout.HORIZONTAL
                head.gravity = Gravity.CENTER_VERTICAL
                val name = v.name
                val short = if (name.length > 34) name.take(34) + "…" else name
                head.addView(ui.tv(short, 12.5f, pal.text, bold = true, mono = true),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                head.addView(ui.pill(
                    if (a.guessFemale(v)) "像女声" else "像男声",
                    if (a.guessFemale(v)) pal.accent else pal.dim))
                rowv.addView(head)
                rowv.addView(ui.space(5f))
                val tags = buildString {
                    append(v.locale.toLanguageTag())
                    when (v.quality) {
                        android.speech.tts.Voice.QUALITY_VERY_HIGH -> append(" · 高音质")
                        android.speech.tts.Voice.QUALITY_HIGH -> append(" · 较好")
                        else -> append(" · 普通")
                    }
                    if (v.isNetworkConnectionRequired) append(" · 需联网")
                    if (Pref.voiceName == v.name) append(" · 当前")
                }
                rowv.addView(ui.tv(tags, 10.5f, if (Pref.voiceName == v.name) pal.accent2 else pal.dim))
                rowv.isClickable = true
                ui.pressable(rowv)
                rowv.setOnClickListener {
                    Pref.voiceName = v.name
                    Pref.voiceSrc = 2
                    Pref.save(a)
                    a.speakLocal(sampleLine(a))
                    a.toast("换成这个音色了")
                    a.open(4)
                }
                col.addView(rowv)
                col.addView(ui.space(7f))
            }
        }

        /* 兜底 */
        col.addView(ui.section("都像男声？"))
        val tip = ui.card(18f)
        tip.addView(ui.tv("系统 TTS 的音色是手机厂商塞的，有些机器确实一个女声都没有，改音高也只是变尖。", 12.5f, pal.dim))
        tip.addView(ui.space(8f))
        tip.addView(ui.tv("最省事的办法是直接用上面的「内置引擎」或「在线女声」，都不用折腾系统音色。",
            12.5f, pal.dim))
        tip.addView(ui.space(10f))
        tip.addView(ui.ghost("打开系统的语音设置") {
            try {
                a.startActivity(android.content.Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Throwable) {
                a.toast("这台机器没有这个设置页")
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(40f)))
        col.addView(tip)

        return sv
    }

    /** 按指定来源试听，不改当前设置 */
    private fun listen(a: MainActivity, src: Int) {
        val text = sampleLine(a)
        when (src) {
            0 -> if (OfflineTts.available(a)) OfflineTts.speak(a, text) else a.speakLocal(text)
            1 -> if (!Speech.play(a, text) { a.speakLocal(text) }) a.speakLocal(text)
            else -> a.speakLocal(text)
        }
    }

    private fun sampleLine(a: MainActivity): String = when (Repo.langId) {
        "ja" -> "ご主人様、おかえりなさいませ。"
        "zh" -> "今天也辛苦了，慢慢来。"
        else -> "Take your time, you are doing fine."
    }
}