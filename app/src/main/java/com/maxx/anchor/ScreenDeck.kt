package com.maxx.anchor

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout

/** 词库：阶段筛选 + 搜索 + 逐条展开。列表分批渲染，15k 词也不卡。 */
object ScreenDeck {
    private const val PAGE = 60

    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(a.header("词库", "${Repo.n} 词 · ${Repo.mode().nativeName}"))
        col.addView(ui.space(12f))
        col.addView(a.stageStrip { a.open(3) })
        col.addView(ui.space(12f))

        val search = EditText(a)
        search.hint = "搜词、搜释义，中日文都能搜"
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        search.setTextColor(pal.text)
        search.setHintTextColor(pal.alpha(pal.dim, 0.8f))
        search.setSingleLine(true)
        search.setPadding(ui.dp(14f), ui.dp(12f), ui.dp(14f), ui.dp(12f))
        search.background = ui.round(14f, pal.surf, pal.line)
        search.inputType = InputType.TYPE_CLASS_TEXT
        col.addView(search, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(ui.space(12f))

        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        col.addView(list)

        var shown = 0
        var filtered = IntArray(0)

        fun append() {
            val end = minOf(shown + PAGE, filtered.size)
            for (k in shown until end) {
                val i = filtered[k]
                list.addView(row(a, i))
                list.addView(ui.space(7f))
            }
            shown = end
            if (shown < filtered.size) {
                val more = ui.ghost("再看 ${minOf(PAGE, filtered.size - shown)} 个") {
                    list.removeViewAt(list.childCount - 1)
                    append()
                }
                list.addView(more, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(40f)))
            }
        }

        fun rebuild(q: String) {
            list.removeAllViews()
            shown = 0
            val key = q.trim()
            val base = Repo.stageFilter()
            val out = ArrayList<Int>()
            for (i in base) {
                if (key.isEmpty() ||
                    Repo.word[i].contains(key, true) ||
                    Repo.glossOf(i).contains(key, true) ||
                    Repo.phonOf(i).contains(key, true)
                ) out.add(i)
            }
            filtered = out.toIntArray()
            if (filtered.isEmpty()) {
                val t = ui.tv(if (key.isEmpty()) Kao.pick(Kao.empty) else "没搜到「$key」 (´･_･`)", 13f, pal.dim)
                t.gravity = Gravity.CENTER
                list.addView(t)
                return
            }
            val info = ui.tv("${filtered.size} 个结果", 11.5f, pal.dim)
            list.addView(info)
            list.addView(ui.space(6f))
            append()
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { rebuild(s?.toString() ?: "") }
        })

        rebuild("")
        return sv
    }

    private fun row(a: MainActivity, i: Int): View {
        val ui = a.ui
        val pal = a.pal
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.background = ui.round(16f, pal.surf, pal.line)
        box.setPadding(ui.dp(14f), ui.dp(12f), ui.dp(14f), ui.dp(12f))

        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ui.tv(Repo.word[i], 16f, pal.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val m = NativeCore.mastery(i)
        top.addView(ui.pill("${(m * 100).toInt()}%", when {
            m >= 0.8f -> pal.accent
            m >= 0.4f -> pal.accent2
            else -> pal.dim
        }))
        box.addView(top)

        val sub = buildString {
            if (Repo.phonOf(i).isNotEmpty()) append(Repo.phonOf(i))
            if (Repo.posOf(i).isNotEmpty()) { if (isNotEmpty()) append("  "); append(Repo.posOf(i)) }
        }
        if (sub.isNotEmpty()) {
            val s = ui.tv(sub, 11.5f, pal.dim, mono = Repo.langId == "en")
            s.setPadding(0, ui.dp(3f), 0, 0)
            box.addView(s)
        }
        val mean = ui.tv(Repo.glossOf(i), 13f, pal.text)
        mean.setPadding(0, ui.dp(6f), 0, 0)
        box.addView(mean)

        val detail = LinearLayout(a)
        detail.orientation = LinearLayout.VERTICAL
        detail.visibility = View.GONE
        if (Repo.exOf(i).isNotEmpty()) {
            val e = ui.tv(Repo.exOf(i), 12.5f, pal.dim)
            e.setPadding(0, ui.dp(8f), 0, 0)
            detail.addView(e)
            if (Repo.exCnOf(i).isNotEmpty()) detail.addView(ui.tv(Repo.exCnOf(i), 12f, pal.alpha(pal.dim, 0.85f)))
        }
        if (Repo.phrOf(i).isNotEmpty()) {
            detail.addView(ui.space(8f))
            detail.addView(ui.pill(Repo.phrOf(i), pal.accent2))
        }
        val actions = LinearLayout(a)
        actions.orientation = LinearLayout.HORIZONTAL
        val spk = ui.ghost("朗读") { a.speak(Repo.word[i]) }
        actions.addView(spk, LinearLayout.LayoutParams(0, ui.dp(34f), 1f))
        val gap = View(a)
        actions.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
        val solo = ui.ghost("只练这个词") {
            Study.reset()
            Study.queue = intArrayOf(i)
            Study.pos = 0
            a.open(2)
        }
        actions.addView(solo, LinearLayout.LayoutParams(0, ui.dp(34f), 1.6f))
        detail.addView(ui.space(10f))
        detail.addView(actions)
        box.addView(detail)

        box.isClickable = true
        box.setOnClickListener {
            detail.visibility = if (detail.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        return box
    }
}