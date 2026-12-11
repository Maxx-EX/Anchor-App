package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * 声音这一页。系统 TTS 的音色是引擎给的，各家手机差别很大，
 * 与其猜哪个是女声，不如把列表摊开让人自己听一遍。
 */
object ScreenVoice {

    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(a.header("声音", "先听，再选"))

        /* 在线女声 */
        col.addView(ui.section("在线女声"))
        val online = ui.card(18f)
        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val left = LinearLayout(a)
        left.orientation = LinearLayout.VERTICAL
        left.addView(ui.tv("用网络上的女声", 14.5f, pal.text, bold = true))
        left.addView(ui.tv("词典音色，明显比系统那套自然；第一次要联网，之后走缓存。", 11.5f, pal.dim))
        top.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(ui.pill(if (Pref.onlineTts) "已开" else "关",
            if (Pref.onlineTts) pal.accent else pal.dim))
        online.addView(top)
        online.addView(ui.space(10f))
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(ui.ghost(if (Pref.onlineTts) "关掉" else "打开") {
            Pref.onlineTts = !Pref.onlineTts
            Pref.save(a)
            a.toast(if (Pref.onlineTts) "用在线女声" else "回到系统音色")
            a.open(4)
        }, LinearLayout.LayoutParams(0, ui.dp(40f), 1f))
        val gap = View(a)
        row.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
        row.addView(ui.primary("听一句") { a.speak(sampleLine(a)) },
            LinearLayout.LayoutParams(0, ui.dp(40f), 1.4f))
        online.addView(row)
        col.addView(online)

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
        tip.addView(ui.tv("两个办法：把上面的「在线女声」打开；或者去应用商店装「Google 文字转语音」，再回这一页选带 female 的音色。",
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

    private fun sampleLine(a: MainActivity): String = when (Repo.langId) {
        "ja" -> "ご主人様、おかえりなさいませ。"
        "zh" -> "今天也辛苦了，慢慢来。"
        else -> "Take your time, you are doing fine."
    }
}