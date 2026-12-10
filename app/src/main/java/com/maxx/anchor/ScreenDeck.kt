package com.maxx.anchor

import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

private var deckLevel = 0
private var deckQuery = ""
private var deckShowAll = false

fun MainActivity.screenDeck(): View {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bg)
        setPadding(ui.dp(20f), ui.dp(18f), ui.dp(20f), 0)
    }
    root.addView(header("词库", "共 ${Repo.n} 词 · 点开看例句"))

    val search = EditText(this)
    search.hint = "搜单词或中文意思"
    search.setText(deckQuery)
    search.setTextColor(pal.text)
    search.setHintTextColor(pal.dim)
    search.setTextSize(15f)
    search.background = ui.round(14f, pal.surf, pal.line)
    search.setPadding(ui.dp(14f), ui.dp(10f), ui.dp(14f), ui.dp(10f))
    search.inputType = InputType.TYPE_CLASS_TEXT
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            deckQuery = s?.toString()?.trim() ?: ""
            deckShowAll = false
            rebuildDeckList()
        }
    })
    root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = ui.dp(14f) })

    val chips = ui.row()
    for (l in 0..4) {
        val c = ui.chip(Repo.levelNames[l], deckLevel == l && deckQuery.isEmpty()) {
            deckLevel = l
            deckQuery = ""
            deckShowAll = false
            open(3)
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.rightMargin = ui.dp(6f)
        chips.addView(c, lp)
    }
    root.addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.topMargin = ui.dp(12f) })

    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val sv = ScrollView(this)
    sv.isVerticalScrollBarEnabled = false
    sv.addView(list)
    root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).also { it.topMargin = ui.dp(10f) })
    deckContainer = list
    rebuildDeckList()
    return root
}

private var deckContainer: LinearLayout? = null

private fun MainActivity.rebuildDeckList() {
    val box = deckContainer ?: return
    box.removeAllViews()
    val now = System.currentTimeMillis()
    val hits = ArrayList<Int>()
    if (deckQuery.isNotEmpty()) {
        val q = deckQuery.lowercase()
        for (i in 0 until Repo.n) {
            if (Repo.word[i].lowercase().contains(q) || Repo.mean[i].contains(deckQuery)) hits.add(i)
            if (hits.size >= 300) break
        }
    } else {
        val arr = Repo.byLevel[deckLevel]
        val limit = if (deckShowAll) arr.size else 150
        for (k in 0 until minOf(limit, arr.size)) hits.add(arr[k])
    }

    box.addView(ui.tv(if (deckQuery.isEmpty()) "${Repo.levelNames[deckLevel]} · ${hits.size} 条" else "搜到 ${hits.size} 条", 12f, pal.dim))
    box.addView(ui.spacer(8f))

    for (idx in hits) {
        val row = ui.card(14f, 16f)
        val top = ui.row()
        val w = ui.tv(Repo.word[idx], 17f, pal.text, bold = true)
        top.addView(w)
        if (Repo.phon[idx].isNotEmpty()) {
            val ph = ui.tv("  ${Repo.phon[idx]}", 12f, pal.dim, mono = true)
            top.addView(ph)
        }
        top.addView(ui.weightSpace())
        val seen = NativeCore.seen(idx)
        val mast = NativeCore.mastery(idx)
        val badge = ui.tv(
            if (seen == 0) "未学" else "${(mast * 100).toInt()}%",
            11f,
            if (seen == 0) pal.dim else if (mast >= 0.7f) pal.accent else pal.accent2
        )
        top.addView(badge)
        row.addView(top)
        row.addView(ui.spacer(6f))
        val m = ui.tv(Repo.mean[idx], 13f, pal.dim)
        m.maxLines = 2
        row.addView(m)
        row.setOnClickListener { showWordDetail(idx) }
        box.addView(row)
        box.addView(ui.spacer(8f))
    }

    if (deckQuery.isEmpty() && !deckShowAll && Repo.byLevel[deckLevel].size > 150) {
        val more = ui.ghost("展开全部 ${Repo.byLevel[deckLevel].size} 条") {
            deckShowAll = true
            rebuildDeckList()
        }
        box.addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    box.addView(ui.spacer(20f))
    val now2 = now
    if (now2 == 0L) return
}

/** 单词详情 */
fun MainActivity.showWordDetail(idx: Int) {
    val (sv, col) = page()
    onBack = { open(3); true }
    val back = ui.tv("‹ 返回", 14f, pal.dim)
    back.setPadding(0, 0, 0, ui.dp(10f))
    back.setOnClickListener { open(3) }
    col.addView(back)

    col.addView(ui.tv(Repo.word[idx], 34f, pal.text, bold = true))
    if (Repo.phon[idx].isNotEmpty()) {
        col.addView(ui.spacer(4f))
        col.addView(ui.tv(Repo.phon[idx], 15f, pal.dim, mono = true))
    }
    col.addView(ui.spacer(12f))

    val sayRow = ui.row()
    val say = ui.ghost("朗读") { speak(Repo.word[idx]) }
    sayRow.addView(say, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    sayRow.addView(ui.spacer(0f).also { it.layoutParams = LinearLayout.LayoutParams(ui.dp(10f), 1) })
    val practice = ui.ghost("单独练这个词") {
        Study.queue = intArrayOf(idx)
        Study.pos = 0
        Study.right = 0
        Study.wrong = 0
        showStudy()
    }
    sayRow.addView(practice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    col.addView(sayRow)
    col.addView(ui.spacer(16f))

    val meanCard = ui.card(16f, 18f)
    meanCard.addView(ui.tv("释义", 12f, pal.dim))
    meanCard.addView(ui.spacer(6f))
    meanCard.addView(ui.tv(Repo.mean[idx], 17f, pal.text))
    col.addView(meanCard)
    col.addView(ui.spacer(12f))

    if (Repo.ex[idx].isNotEmpty()) {
        val exCard = ui.card(16f, 18f)
        exCard.addView(ui.tv("例句", 12f, pal.dim))
        exCard.addView(ui.spacer(6f))
        exCard.addView(ui.tv(Repo.ex[idx], 15f, pal.text))
        if (Repo.exCn[idx].isNotEmpty()) {
            exCard.addView(ui.spacer(6f))
            exCard.addView(ui.tv(Repo.exCn[idx], 13f, pal.dim))
        }
        col.addView(exCard)
        col.addView(ui.spacer(12f))
    }

    val seen = NativeCore.seen(idx)
    val mast = NativeCore.mastery(idx)
    val stat = ui.card(16f, 18f)
    stat.addView(ui.tv("记忆状态", 12f, pal.dim))
    stat.addView(ui.spacer(8f))
    val r = ui.row()
    r.addView(ui.tv("掌握度 ${(mast * 100).toInt()}%", 14f, pal.text, bold = true))
    r.addView(ui.weightSpace())
    r.addView(ui.tv("练过 $seen 次 · 保持 ${(NativeCore.retention(idx, System.currentTimeMillis()) * 100).toInt()}%", 12f, pal.dim))
    stat.addView(r)
    stat.addView(ui.spacer(8f))
    stat.addView(ui.progressBar(mast, 8f))
    col.addView(stat)

    swap(sv)
    content.removeAllViews()
    content.addView(sv, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
}