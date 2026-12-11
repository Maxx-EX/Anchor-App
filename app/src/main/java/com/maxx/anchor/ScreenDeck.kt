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
        search.hint = "搜词、搜释义，中日文都行"
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        search.setTextColor(pal.text)
        search.setHintTextColor(pal.alpha(pal.dim, 0.8f))
        search.setSingleLine(true)
        search.setPadding(0, ui.dp(12f), ui.dp(6f), ui.dp(12f))
        search.background = null
        search.inputType = InputType.TYPE_CLASS_TEXT

        val clear = ui.tv("✕", 14f, pal.alpha(pal.dim, 0.9f))
        clear.gravity = Gravity.CENTER
        clear.setPadding(ui.dp(10f), ui.dp(8f), ui.dp(10f), ui.dp(8f))
        clear.visibility = View.GONE
        clear.setOnClickListener { search.setText("") }

        val searchRow = LinearLayout(a)
        searchRow.orientation = LinearLayout.HORIZONTAL
        searchRow.gravity = Gravity.CENTER_VERTICAL
        searchRow.setPadding(ui.dp(14f), 0, ui.dp(4f), 0)
        searchRow.background = ui.round(14f, pal.surf, pal.line)
        searchRow.addView(search, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        searchRow.addView(clear, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(searchRow, LinearLayout.LayoutParams(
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

        // 一次进页面只取一次阶段索引，换阶段才重算
        val baseArr = Repo.stageFilter()
        var token = 0
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var pending: Runnable? = null

        fun paint(arr: IntArray, key: String) {
            list.removeAllViews()
            shown = 0
            filtered = arr
            if (arr.isEmpty()) {
                val t = ui.tv(if (key.isEmpty()) Kao.pick(Kao.empty) else "没搜到「$key」 (´･_･`)", 13f, pal.dim)
                t.gravity = Gravity.CENTER
                list.addView(t)
                return
            }
            val info = ui.tv(
                when {
                    key.isEmpty() -> "${arr.size} 个词 · 往下翻"
                    arr.size >= 300 -> "前 300 个，再写几个字缩小范围"
                    else -> "${arr.size} 个结果"
                },
                11.5f, pal.dim)
            list.addView(info)
            list.addView(ui.space(6f))
            append()
        }

        /** 五万词在 UI 线程上扫一遍要卡顿，扔后台去，带 token 丢弃过期结果 */
        fun rebuild(q: String) {
            val key = q.trim()
            val tk = ++token
            if (key.isEmpty()) { paint(baseArr, ""); return }
            val waiting = ui.tv("在 ${baseArr.size} 个词里搜「$key」…", 12f, pal.dim)
            waiting.gravity = Gravity.CENTER
            list.removeAllViews()
            list.addView(waiting)
            Thread {
                val out = ArrayList<Int>(64)
                var guard = 0
                // 先捞「以它开头」的，再捞「包含它」的：搜 a 时 apple 该排在 chart 前面
                for (i in baseArr) {
                    if (Repo.word[i].startsWith(key, true)) out.add(i)
                    if (out.size >= 120) break
                    guard++
                    if (guard == 4096) {
                        if (tk != token) return@Thread
                        guard = 0
                    }
                }
                guard = 0
                for (i in baseArr) {
                    if (out.size >= 300) break
                    if (Repo.word[i].startsWith(key, true)) continue
                    if (Repo.word[i].contains(key, true) ||
                        Repo.glossFast(i).contains(key, true)) out.add(i)
                    guard++
                    if (guard == 4096) {
                        if (tk != token) return@Thread
                        guard = 0
                    }
                }
                val arr = out.toIntArray()
                a.runOnUiThread { if (tk == token) paint(arr, key) }
            }.start()
        }

        fun schedule(q: String) {
            pending?.let { main.removeCallbacks(it) }
            val r = Runnable { rebuild(q) }
            pending = r
            main.postDelayed(r, 180L)
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val txt = s?.toString() ?: ""
                clear.visibility = if (txt.isEmpty()) View.GONE else View.VISIBLE
                schedule(txt)
            }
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
            val pl = Repo.posLabel(i)
            if (pl.isNotEmpty()) { if (isNotEmpty()) append("  "); append(pl) }
        }
        if (sub.isNotEmpty()) {
            val s = ui.tv(sub, 11.5f, pal.dim, mono = Repo.langId == "en")
            s.setPadding(0, ui.dp(3f), 0, 0)
            box.addView(s)
        }
        val mean = ui.tv(Repo.glossOf(i), 13f, pal.text)
        mean.setPadding(0, ui.dp(6f), 0, 0)
        box.addView(mean)

        val hint = ui.tv("点开 ›", 11f, pal.alpha(pal.dim, 0.75f))
        hint.gravity = Gravity.END
        hint.setPadding(0, ui.dp(7f), 0, 0)
        box.addView(hint)

        box.isClickable = true
        ui.pressable(box)
        box.setOnClickListener { wordSheet(a, i) }
        return box
    }

    /** 单词那张卡：词、音标、释义、例句、搭配，外加两个能直接动手的按钮 */
    private fun wordSheet(a: MainActivity, i: Int) {
        val ui = a.ui
        val pal = a.pal
        val m = NativeCore.mastery(i)
        val tone = when {
            m >= 0.8f -> pal.accent
            m >= 0.4f -> pal.accent2
            else -> pal.dim
        }
        val sub = buildString {
            if (Repo.phonOf(i).isNotEmpty()) append(Repo.phonOf(i))
            val pl2 = Repo.posLabel(i)
            if (pl2.isNotEmpty()) { if (isNotEmpty()) append("  ·  "); append(pl2) }
        }
        val sh = Sheet(a)
            .head("WORD · ${Repo.lv[i].uppercase()}", Repo.word[i], sub.ifEmpty { null })

        val stat = LinearLayout(a)
        stat.orientation = LinearLayout.HORIZONTAL
        stat.gravity = Gravity.CENTER_VERTICAL
        stat.addView(ui.tv("掌握 ${(m * 100).toInt()}%", 11.5f, tone, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stat.addView(ui.pill(Repo.lv[i], tone))
        sh.gap(12f).view(stat)
        sh.gap(7f).view(ui.bar(m, tone, 4f), ui.dp(4f))
        sh.gap(16f)

        val mean = ui.tv(Repo.glossOf(i), 17f, pal.text, bold = true)
        sh.view(mean)

        if (Repo.exOf(i).isNotEmpty()) {
            sh.gap(14f)
            val exBox = LinearLayout(a)
            exBox.orientation = LinearLayout.VERTICAL
            exBox.background = ui.round(13f, pal.surf2, pal.line)
            exBox.setPadding(ui.dp(12f), ui.dp(10f), ui.dp(12f), ui.dp(10f))
            exBox.addView(ui.label("例句", pal.dim))
            exBox.addView(ui.space(6f))
            exBox.addView(ui.tv(Repo.exOf(i), 13.5f, pal.text))
            if (Repo.exCnOf(i).isNotEmpty()) {
                exBox.addView(ui.space(4f))
                exBox.addView(ui.tv(Repo.exCnOf(i), 12f, pal.alpha(pal.dim, 0.9f)))
            }
            sh.view(exBox)
        }

        if (Repo.phrOf(i).isNotEmpty()) {
            sh.gap(12f)
            sh.view(ui.pill("搭配 · ${Repo.phrOf(i)}", pal.accent2))
        }

        sh.gap(6f).actions("朗读", "只练这个词") {
            Study.reset()
            Study.queue = intArrayOf(i)
            Study.pos = 0
            a.open(2)
        }
        sh.show()
        a.speak(Repo.word[i])
    }
}