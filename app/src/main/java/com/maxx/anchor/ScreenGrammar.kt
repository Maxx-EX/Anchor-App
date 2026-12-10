package com.maxx.anchor

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

data class GrammarItem(val level: Int, val title: String, val formula: String, val detail: String, val examples: List<String>)

object Grammar {
    val items = ArrayList<GrammarItem>()
    private var loaded = false

    fun load(ctx: android.content.Context) {
        if (loaded) return
        val txt = ctx.assets.open("grammar.tsv").bufferedReader().readText()
        for (line in txt.split("\n")) {
            if (line.isBlank()) continue
            val f = line.split("\t")
            if (f.size < 5) continue
            items.add(
                GrammarItem(
                    f[0].trim().toIntOrNull() ?: 0,
                    f[1].trim(),
                    f[2].trim(),
                    f[3].trim(),
                    f[4].split("||").map { it.trim() }.filter { it.isNotEmpty() }
                )
            )
        }
        loaded = true
    }
}

private var gramLevel = 1

fun MainActivity.screenGrammar(): View {
    Grammar.load(this)
    val (sv, col) = page()
    col.addView(header("语法", "${Grammar.items.size} 个高频语法点，按学段排"))

    val chips = ui.row()
    for (l in 0..3) {
        val c = ui.chip(arrayOf("小学", "初中", "高中", "大学")[l], gramLevel == l) {
            gramLevel = l
            open(1)
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.rightMargin = ui.dp(6f)
        chips.addView(c, lp)
    }
    col.addView(chips)
    col.addView(ui.spacer(14f))

    val list = Grammar.items.filter { it.level == gramLevel }
    col.addView(ui.tv("${list.size} 条", 12f, pal.dim))
    col.addView(ui.spacer(8f))

    for (g in list) {
        val card = ui.card(15f, 18f)
        card.addView(ui.tv(g.title, 16f, pal.text, bold = true))
        card.addView(ui.spacer(5f))
        card.addView(ui.tv(g.formula, 12.5f, pal.accent, mono = false))
        card.setOnClickListener { showGrammar(g) }
        col.addView(card)
        col.addView(ui.spacer(9f))
    }
    return sv
}

fun MainActivity.showGrammar(g: GrammarItem) {
    val (sv, col) = page()
    onBack = { open(1); true }
    val back = ui.tv("‹ 返回", 14f, pal.dim)
    back.setPadding(0, 0, 0, ui.dp(10f))
    back.setOnClickListener { open(1) }
    col.addView(back)

    col.addView(ui.tv(g.title, 24f, pal.text, bold = true))
    col.addView(ui.spacer(10f))

    val f = ui.card(16f, 18f, fill = pal.mix(pal.surf, pal.accent, 0.10f), stroke = false)
    f.addView(ui.tv("结构", 11f, pal.dim))
    f.addView(ui.spacer(5f))
    f.addView(ui.tv(g.formula, 14f, pal.text, bold = true))
    col.addView(f)
    col.addView(ui.spacer(12f))

    val d = ui.card(16f, 18f)
    d.addView(ui.tv("怎么用", 11f, pal.dim))
    d.addView(ui.spacer(6f))
    d.addView(ui.tv(g.detail, 14.5f, pal.text))
    col.addView(d)
    col.addView(ui.spacer(12f))

    if (g.examples.isNotEmpty()) {
        val e = ui.card(16f, 18f)
        e.addView(ui.tv("例句", 11f, pal.dim))
        for (s in g.examples) {
            e.addView(ui.spacer(8f))
            e.addView(ui.tv(s, 14.5f, pal.text))
        }
        col.addView(e)
    }
    swap(sv)
    content.removeAllViews()
    content.addView(sv, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}