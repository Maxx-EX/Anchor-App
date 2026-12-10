package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * 今日回忆：把今天答过的题摊开看一遍。
 *
 * 数据来自 Repo.todayLog（每次 settle 记一条：词、通道、对错、时间），
 * 按天清零；错词按最后一次错的时间倒序，可以一键只练这些。
 */
object ScreenRecall {
    private val chName = arrayOf("认", "忆", "拼", "用")

    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(ui.ghost("← 返回") { a.open(0) }, LinearLayout.LayoutParams(ui.dp(92f), ui.dp(36f)))
        col.addView(ui.space(12f))
        col.addView(ui.tv("今日回忆", 22f, pal.text, bold = true))
        col.addView(ui.space(4f))
        col.addView(ui.label("RECALL · ${Repo.todayKey()} · ${Repo.mode().nativeName}", pal.accent))
        col.addView(ui.space(14f))

        val log = Repo.todayLog
        val words = log.map { it.idx }.toSet().size
        val right = log.count { it.ok }
        val rate = if (log.isEmpty()) 0 else (right * 100 / log.size)
        val missed = Repo.missedToday()

        val panel = ui.panel(20f)
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(ui.stat("$words", "", "今天碰过"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.stat("$rate", "%", "一次答对"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.stat("${missed.size}", "", "还没拿下"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(row)
        panel.addView(ui.space(10f))
        panel.addView(ui.tv(
            when {
                log.isEmpty() -> Kao.pick(Kao.empty)
                rate >= 85 -> "今天手感很稳，${Kao.pick(Kao.right)}"
                rate >= 60 -> "还行，错的那几个再看一眼就够了"
                else -> "错得有点多，先把它们捞出来练一轮"
            }, 12f, pal.dim
        ))
        col.addView(panel)
        col.addView(ui.space(16f))

        if (missed.isNotEmpty()) {
            col.addView(ui.primary("只练这 ${missed.size} 个") {
                Repo.onlyIds = missed.toIntArray()
                a.open(2)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(44f)))
            col.addView(ui.space(16f))
        }

        col.addView(ui.section("今天错的词"))
        if (missed.isEmpty()) {
            col.addView(ui.tv("一个都没错，或者还没开始。${Kao.pick(Kao.done)}", 12.5f, pal.dim))
        } else {
            for (idx in missed.take(40)) {
                col.addView(missRow(a, idx))
                col.addView(ui.space(8f))
            }
        }

        col.addView(ui.space(14f))
        col.addView(ui.section("时间线"))
        if (log.isEmpty()) {
            col.addView(ui.tv("还没有记录。去学两分钟，这里就活了。", 12f, pal.dim))
        } else {
            val tail = log.takeLast(12).reversed()
            for (e in tail) {
                col.addView(timelineRow(a, e))
                col.addView(ui.space(6f))
            }
        }
        return sv
    }

    private fun missRow(a: MainActivity, idx: Int): View {
        val ui = a.ui
        val pal = a.pal
        val c = ui.card(16f)
        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ui.tv(Repo.word[idx], 16f, pal.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(ui.pill(Repo.lv[idx], pal.warn))
        c.addView(top)
        c.addView(ui.space(4f))
        c.addView(ui.tv(Repo.glossOf(idx), 12f, pal.dim, mono = Repo.langId == "en"))
        c.setOnClickListener {
            Repo.onlyIds = intArrayOf(idx)
            a.open(2)
        }
        return c
    }

    private fun timelineRow(a: MainActivity, e: Repo.Answer): View {
        val ui = a.ui
        val pal = a.pal
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = e.ts }
        val hh = String.format("%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        val t = ui.tv(hh, 11f, pal.dim, mono = true)
        t.setPadding(0, 0, ui.dp(10f), 0)
        row.addView(t)
        row.addView(ui.tv(Repo.word[e.idx], 13f, pal.text),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.tv(chName.getOrElse(e.ch) { "?" }, 11f, pal.accent2, mono = true))
        row.addView(ui.space(6f))
        row.addView(ui.tv(if (e.ok) "○" else "×", 13f, if (e.ok) pal.accent else pal.warn, bold = true))
        return row
    }
}