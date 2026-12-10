package com.maxx.anchor

import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/** 学习入口：选层级 + 看今日待办。 */
fun MainActivity.screenStudyEntry(): View {
    val (sv, col) = page()
    col.addView(header("开始学习", "四通道轮考：认、忆、拼、用"))

    val due = Repo.dueCount()
    val info = ui.card(18f, 22f)
    info.addView(ui.tv("今天到期 $due 个", 18f, pal.text, bold = true))
    info.addView(ui.spacer(6f))
    info.addView(
        ui.tv(
            "到期优先，再按 3:1 掺入新词。学过的词会按它自己的稳定度回来找你。",
            13f, pal.dim
        )
    )
    col.addView(info)
    col.addView(ui.spacer(18f))

    col.addView(ui.tv("练哪几层", 15f, pal.text, bold = true))
    col.addView(ui.spacer(10f))
    val chips = ui.row()
    chips.gravity = Gravity.CENTER_VERTICAL
    for (l in 0..4) {
        val st = NativeCore.stats(l, System.currentTimeMillis())
        val c = ui.chip("${Repo.levelNames[l]} ${st[1]}/${st[0]}", Study.scope[l]) {
            Study.scope[l] = !Study.scope[l]
            if (Study.scope.none { it }) Study.scope[l] = true
            open(2)
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.rightMargin = ui.dp(6f)
        chips.addView(c, lp)
    }
    col.addView(chips)
    col.addView(ui.spacer(20f))

    val go = ui.primary("开始这一组") { startSession() }
    col.addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    col.addView(ui.spacer(14f))

    val tips = ui.card(16f, 20f, fill = pal.surf2, stroke = false)
    tips.addView(ui.tv("怎么算分", 13f, pal.text, bold = true))
    tips.addView(ui.spacer(6f))
    tips.addView(ui.tv("全对 1 分；拼错一个字母给 0.6；长词错两个给 0.5；用提示答对最高 0.6。", 12f, pal.dim))
    col.addView(tips)
    return sv
}

/** 一组学习的全部临时状态。 */
object Study {
    val scope = booleanArrayOf(true, true, true, true, true)
    var queue = IntArray(0)
    var pos = 0
    var right = 0
    var wrong = 0
    var hintUsed = false
    var startedAt = 0L
    var answered = false
    var channel = 0
    var current = -1
}

fun MainActivity.startSession() {
    val now = System.currentTimeMillis()
    val filtered = ArrayList<Int>()
    for (i in 0 until Repo.n) if (Study.scope[Repo.lv[i]]) filtered.add(i)
    if (filtered.isEmpty()) { toast("至少选一层"); return }

    // 用 C 组队，再按层过滤（保证队列仍是全局最优顺序）
    val arr = NativeCore.buildQueue(Pref.newLimit, Pref.reviewLimit, 3, now)
    if (arr.size < 2) { toast("队列为空"); return }
    val n = arr[arr.size - 2]
    val picked = ArrayList<Int>()
    for (k in 0 until n) {
        val idx = arr[k]
        if (Study.scope[Repo.lv[idx]]) picked.add(idx)
    }
    if (picked.isEmpty()) {
        for (i in 0 until min(20, filtered.size)) picked.add(filtered[Random.nextInt(filtered.size)])
    }
    Study.queue = picked.toIntArray()
    Study.pos = 0
    Study.right = 0
    Study.wrong = 0
    showStudy()
}

fun MainActivity.showStudy() {
    if (!Repo.ready) return
    if (Study.queue.isEmpty() || Study.pos >= Study.queue.size) {
        swap(summaryView())
        onBack = { open(0); true }
        return
    }
    val idx = Study.queue[Study.pos]
    Study.current = idx
    Study.answered = false
    Study.hintUsed = false
    Study.startedAt = System.currentTimeMillis()
    Study.channel = NativeCore.pickChannel(idx, Random.nextInt(1000))

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bg)
        setPadding(ui.dp(20f), ui.dp(14f), ui.dp(20f), ui.dp(18f))
    }
    onBack = { open(0); true }

    /* 顶部进度 */
    val top = ui.row()
    val close = ui.tv("×", 26f, pal.dim, bold = true)
    close.setPadding(ui.dp(6f), ui.dp(2f), ui.dp(12f), ui.dp(2f))
    close.setOnClickListener { open(0) }
    top.addView(close)
    val bar = ui.progressBar((Study.pos).toFloat() / Study.queue.size, 6f)
    top.addView(bar, LinearLayout.LayoutParams(0, ui.dp(6f), 1f).also { it.topMargin = ui.dp(10f) })
    val cnt = ui.tv(" ${Study.pos + 1}/${Study.queue.size}", 12f, pal.dim)
    top.addView(cnt)
    root.addView(top)
    root.addView(ui.spacer(18f))

    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    renderPrompt(body, idx)
    swap(root)
}

private fun MainActivity.renderPrompt(body: LinearLayout, idx: Int) {
    body.removeAllViews()
    val w = Repo.word[idx]
    val m = Repo.mean[idx]
    val p = Repo.phon[idx]

    val tag = when (Study.channel) {
        0 -> "认 · 这个词什么意思"
        1 -> "忆 · 看意思回忆拼写"
        2 -> "拼 · 默写整个单词"
        else -> "用 · 例句填空"
    }
    body.addView(ui.tv(tag, 12f, pal.accent, bold = true))
    body.addView(ui.spacer(10f))

    val card = ui.card(20f, 24f)
    when (Study.channel) {
        0 -> {
            val r = ui.row()
            val wordTv = ui.tv(w, 34f, pal.text, bold = true)
            r.addView(wordTv)
            val spk = ui.tv(" 🔊", 20f, pal.dim)
            spk.setPadding(ui.dp(8f), 0, 0, 0)
            spk.setOnClickListener { speak(w) }
            r.addView(spk)
            card.addView(r)
            if (p.isNotEmpty()) {
                card.addView(ui.spacer(6f))
                card.addView(ui.tv(p, 14f, pal.dim, mono = true))
            }
        }
        1, 2 -> {
            card.addView(ui.tv(m, 24f, pal.text, bold = true))
            card.addView(ui.spacer(8f))
            val hintTxt = if (Study.hintUsed || Study.channel == 1) {
                val shown = min(2, w.length)
                w.substring(0, shown) + "_".repeat(max(0, w.length - shown))
            } else {
                "_ ".repeat(w.length).trim()
            }
            card.addView(ui.tv(hintTxt, 20f, pal.accent, mono = true))
        }
        else -> {
            val blanked = blankOut(Repo.ex[idx], w)
            card.addView(ui.tv(blanked.ifEmpty { "（这个词没有例句，按意思默写）$m" }, 17f, pal.text))
            card.addView(ui.spacer(8f))
            card.addView(ui.tv(m, 13f, pal.dim))
        }
    }
    body.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    body.addView(ui.spacer(16f))

    if (Study.channel == 0) {
        renderChoice(body, idx)
    } else {
        renderTyping(body, idx)
    }
}

fun blankOut(sentence: String, w: String): String {
    if (sentence.isEmpty()) return ""
    val re = Regex(Regex.escape(w), RegexOption.IGNORE_CASE)
    if (!re.containsMatchIn(sentence)) return sentence
    return re.replaceFirst(sentence, "______")
}

private fun MainActivity.renderChoice(body: LinearLayout, idx: Int) {
    val correct = Repo.mean[idx]
    val opts = ArrayList<String>()
    opts.add(correct)
    val pool = Repo.byLevel[Repo.lv[idx]]
    var guard = 0
    while (opts.size < 4 && guard++ < 400) {
        val cand = Repo.mean[pool[Random.nextInt(pool.size)]]
        if (cand.isNotEmpty() && cand != correct && !opts.contains(cand)) opts.add(cand)
    }
    opts.shuffle()
    val buttons = ArrayList<TextView>()

    fun pick(i: Int) {
        if (Study.answered) return
        Study.answered = true
        val ok = opts[i] == correct
        val elapsed = (System.currentTimeMillis() - Study.startedAt).toInt()
        finishCard(ok, 1f, elapsed)
        buttons.forEachIndexed { k, b ->
            when {
                opts[k] == correct -> b.background = ui.round(16f, pal.alpha(pal.accent, 0.22f), pal.accent)
                k == i -> b.background = ui.round(16f, pal.alpha(pal.warn, 0.20f), pal.warn)
            }
        }
    }

    for (i in opts.indices) {
        val b = ui.tv(opts[i], 15f, pal.text)
        b.setPadding(ui.dp(16f), ui.dp(14f), ui.dp(16f), ui.dp(14f))
        b.background = ui.round(16f, pal.surf, pal.line)
        b.isClickable = true
        b.setOnClickListener { pick(i) }
        buttons.add(b)
        body.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(ui.spacer(10f))
    }
    body.addView(footerButtons(idx))
}

private fun MainActivity.renderTyping(body: LinearLayout, idx: Int) {
    val input = EditText(this)
    input.hint = "在这里拼写"
    input.setTextColor(pal.text)
    input.setHintTextColor(pal.dim)
    input.setTextSize(18f)
    input.typeface = android.graphics.Typeface.MONOSPACE
    input.background = ui.round(16f, pal.surf, pal.line)
    input.setPadding(ui.dp(16f), ui.dp(14f), ui.dp(16f), ui.dp(14f))
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    body.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    body.addView(ui.spacer(12f))
    input.setOnEditorActionListener { _, _, _ -> submitTyped(input.text.toString()); true }

    val submit = ui.primary("提交") { submitTyped(input.text.toString()) }
    body.addView(submit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    body.addView(ui.spacer(12f))
    body.addView(footerButtons(idx))
}

private fun MainActivity.submitTyped(raw: String) {
    if (Study.answered) return
    val target = Repo.word[Study.current]
    val ans = raw.trim()
    if (ans.isEmpty()) { toast("写点什么再交"); return }
    val d = levenshtein(ans.lowercase(), target.lowercase())
    var score = 0f
    if (d == 0) score = 1f
    else if (d == 1 && target.length >= 5) score = 0.6f
    else if (d == 2 && target.length >= 9) score = 0.5f
    if (Study.hintUsed && score > 0.6f) score = 0.6f
    Study.answered = true
    val ok = score >= 0.85f
    finishCard(ok, score, (System.currentTimeMillis() - Study.startedAt).toInt())
}

private fun MainActivity.finishCard(ok: Boolean, score: Float, elapsed: Int) {
    val idx = Study.current
    val load = NativeCore.load(System.currentTimeMillis())
    NativeCore.settle(idx, Study.channel, score, elapsed, if (Study.hintUsed) 1 else 0, load, System.currentTimeMillis())
    val st = NativeCore.seen(idx) - 1
    if (st <= 0) Repo.dayNew++ else Repo.dayReview++
    if (ok) { Repo.dayRight++; Study.right++ } else { Repo.dayWrong++; Study.wrong++ }
    Repo.bumpStreak()
    Repo.saveDay()
    val root = content.getChildAt(0) as? LinearLayout ?: return
    root.post { showFeedback(ok, score) }
}

private fun MainActivity.showFeedback(ok: Boolean, score: Float) {
    val idx = Study.current
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bg)
        setPadding(ui.dp(20f), ui.dp(14f), ui.dp(20f), ui.dp(18f))
    }
    val tag = ui.tv(if (ok) "记住了" else "再看一眼", 13f, if (ok) pal.accent else pal.warn, bold = true)
    root.addView(tag)
    root.addView(ui.spacer(12f))

    val card = ui.card(20f, 24f)
    val r = ui.row()
    card.addView(ui.tv(Repo.word[idx], 32f, pal.text, bold = true))
    val spk = ui.tv(" 🔊", 18f, pal.dim)
    spk.setPadding(ui.dp(8f), 0, 0, 0)
    spk.setOnClickListener { speak(Repo.word[idx]) }
    r.addView(spk)
    card.addView(r)
    if (Repo.phon[idx].isNotEmpty()) {
        card.addView(ui.tv(Repo.phon[idx], 14f, pal.dim, mono = true))
    }
    card.addView(ui.spacer(8f))
    card.addView(ui.tv(Repo.mean[idx], 16f, pal.text))
    if (Repo.ex[idx].isNotEmpty()) {
        card.addView(ui.spacer(10f))
        card.addView(ui.tv(Repo.ex[idx], 13.5f, pal.dim))
        if (Repo.exCn[idx].isNotEmpty()) card.addView(ui.tv(Repo.exCn[idx], 13f, pal.alpha(pal.dim, 0.8f)))
    }
    card.addView(ui.spacer(10f))
    card.addView(ui.tv(if (ok) "计分 ${(score * 100).toInt()}" else "计分 0", 12f, pal.dim))
    root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    root.addView(ui.spacer(16f))
    root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

    val next = ui.primary(if (Study.pos + 1 >= Study.queue.size) "看这一组的结果" else "继续") {
        Study.pos++
        showStudy()
    }
    root.addView(next, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    swap(root)
}

private fun MainActivity.footerButtons(idx: Int): LinearLayout {
    val r = ui.row()
    val hint = ui.ghost("提示") {
        if (Study.answered) return@ghost
        Study.hintUsed = true
        toast("已用提示，本次最高 0.6 分")
        swap(studyRebuild())
    }
    r.addView(hint, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    r.addView(ui.spacer(0f).also { it.layoutParams = LinearLayout.LayoutParams(ui.dp(10f), 1) })
    val skip = ui.ghost("不会") {
        if (Study.answered) return@ghost
        Study.answered = true
        finishCard(false, 0f, (System.currentTimeMillis() - Study.startedAt).toInt())
    }
    r.addView(skip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return r
}

private fun MainActivity.studyRebuild(): View {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(pal.bg)
        setPadding(ui.dp(20f), ui.dp(14f), ui.dp(20f), ui.dp(18f))
    }
    val top = ui.row()
    val close = ui.tv("×", 26f, pal.dim, bold = true)
    close.setPadding(ui.dp(6f), ui.dp(2f), ui.dp(12f), ui.dp(2f))
    close.setOnClickListener { open(0) }
    top.addView(close)
    val bar = ui.progressBar(Study.pos.toFloat() / Study.queue.size, 6f)
    top.addView(bar, LinearLayout.LayoutParams(0, ui.dp(6f), 1f).also { it.topMargin = ui.dp(10f) })
    root.addView(top)
    root.addView(ui.spacer(18f))
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    renderPrompt(body, Study.current)
    return root
}

/* ---------- 结算页 ---------- */
private fun MainActivity.summaryView(): View {
    val (sv, col) = page()
    col.addView(header("这一组结束", "答对 ${Study.right} · 答错 ${Study.wrong}"))
    val card = ui.card(20f, 24f)
    card.addView(ui.tv("${Study.queue.size} 张卡", 30f, pal.text, bold = true))
    card.addView(ui.tv("正确率 ${if (Study.queue.isEmpty()) 0 else Study.right * 100 / Study.queue.size}%", 15f, pal.accent))
    card.addView(ui.spacer(10f))
    card.addView(ui.tv("答错的词明天会优先回到队列，答得稳的词间隔会拉长。", 13f, pal.dim))
    col.addView(card)
    col.addView(ui.spacer(18f))
    col.addView(ui.primary("再来一组") { open(2) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    col.addView(ui.spacer(10f))
    col.addView(ui.ghost("回到今日") { open(0) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return sv
}

fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    val n = a.length
    val m = b.length
    if (n == 0) return m
    if (m == 0) return n
    var prev = IntArray(m + 1) { it }
    var cur = IntArray(m + 1)
    for (i in 1..n) {
        cur[0] = i
        for (j in 1..m) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
        }
        val t = prev; prev = cur; cur = t
    }
    return prev[m]
}