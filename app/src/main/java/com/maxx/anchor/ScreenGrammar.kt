package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

data class GramItem(
    val lang: String,
    val level: Int,
    val title: String,
    val formula: String,
    val detail: String,
    val examples: List<String>
)

object Grammar {
    val items = ArrayList<GramItem>()
    private var loaded = false

    fun load(a: MainActivity) {
        if (loaded) return
        try {
            val blob = a.assets.open("grammar.anp").readBytes()
            val text = String(Repo.plainOf(blob), Charsets.UTF_8)
            for (line in text.split('\n')) {
                if (line.isBlank()) continue
                val p = line.split('\t')
                if (p.size < 6) continue
                val lang = p[0].trim()
                val lv = p[1].trim().toIntOrNull() ?: 0
                val ex = p[5].split("||").map { it.trim() }.filter { it.isNotEmpty() }
                items.add(GramItem(lang, lv, p[2].trim(), p[3].trim(), p[4].trim(), ex))
            }
            loaded = true
        } catch (_: Throwable) {
        }
    }

    fun forLang(lang: String): List<GramItem> = items.filter { it.lang == lang }

    fun levelName(lang: String, lv: Int): String = when (lang) {
        "ja" -> when (lv) { 0 -> "起步"; 1 -> "常用"; else -> "进阶" }
        "zh" -> when (lv) { 0 -> "基本句型"; else -> "补语与连接" }
        else -> when (lv) { 0 -> "小学"; 1 -> "初中"; 2 -> "高中"; else -> "大学 / 写作" }
    }
}

object ScreenGrammar {
    fun view(a: MainActivity): View {
        Grammar.load(a)
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()
        val lang = Repo.langId
        val list = Grammar.forLang(lang)

        col.addView(a.header("语法", "${list.size} 条 · ${Repo.mode().nativeName}"))
        col.addView(ui.space(12f))

        if (list.isEmpty()) {
            col.addView(ui.tv(Kao.pick(Kao.empty), 13f, pal.dim))
            return sv
        }

        for (lv in 0..3) {
            val group = list.filter { it.level == lv }
            if (group.isEmpty()) continue
            col.addView(ui.section(Grammar.levelName(lang, lv), ui.pill("${group.size}", pal.accent2)))
            for (g in group) col.addView(card(a, g))
            col.addView(ui.space(6f))
        }
        return sv
    }

    private fun card(a: MainActivity, g: GramItem): View {
        val ui = a.ui
        val pal = a.pal
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.background = ui.round(16f, pal.surf, pal.line)
        box.setPadding(ui.dp(14f), ui.dp(13f), ui.dp(14f), ui.dp(13f))

        val title = ui.tv(g.title, 15f, pal.text, bold = true)
        box.addView(title)

        val formula = ui.tv(g.formula, 12.5f, pal.accent, mono = true)
        formula.setPadding(0, ui.dp(6f), 0, 0)
        box.addView(formula)

        val detail = LinearLayout(a)
        detail.orientation = LinearLayout.VERTICAL
        detail.visibility = View.GONE
        val d = ui.tv(g.detail, 12.5f, pal.text)
        d.setPadding(0, ui.dp(9f), 0, 0)
        detail.addView(d)
        for (e in g.examples) {
            val ex = ui.tv("· $e", 12.5f, pal.dim)
            ex.setPadding(0, ui.dp(7f), 0, 0)
            detail.addView(ex)
        }
        detail.addView(ui.space(8f))
        detail.addView(ui.ghost("朗读例句") {
            if (g.examples.isNotEmpty()) a.speak(g.examples[0])
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(34f)))
        box.addView(detail)

        val hint = ui.label("展开", pal.dim)
        hint.gravity = Gravity.END
        hint.setPadding(0, ui.dp(6f), 0, 0)
        box.addView(hint)

        box.isClickable = true
        box.setOnClickListener {
            val open = detail.visibility == View.VISIBLE
            detail.visibility = if (open) View.GONE else View.VISIBLE
            hint.text = if (open) "展开" else "收起"
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = a.ui.dp(8f)
        box.layoutParams = lp
        return box
    }
}