package com.maxx.anchor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.util.Calendar

/** 今日页：环形进度 + 三个数字 + 五层进度 + 开始按钮。 */
fun MainActivity.screenHome(): View {
    val (sv, col) = page()
    col.setBackgroundColor(pal.bg)

    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val hello = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        in 18..22 -> "晚上好"
        else -> "夜深了"
    }
    col.addView(header(hello, "今天也把该记的词记牢一点"))

    val due = Repo.dueCount()
    val goal = Pref.dayGoal.coerceAtLeast(1)
    val done = Repo.dayNew + Repo.dayReview
    val ratio = (done.toFloat() / goal).coerceIn(0f, 1f)

    /* 主卡片 */
    val main = ui.card(20f, 26f, fill = pal.surf)
    main.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    val ring = RingView(this, pal)
    ring.progress = ratio
    ring.centerTop = "$done"
    ring.centerBottom = "/ $goal 张"
    main.addView(ring, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(190f)))

    val line = ui.row(Gravity.CENTER)
    line.addView(miniStat("新学", "${Repo.dayNew}"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    line.addView(miniStat("复习", "${Repo.dayReview}"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    line.addView(miniStat("待复习", "$due"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    main.addView(line)
    main.addView(ui.spacer(16f))

    val start = ui.primary(if (due > 0) "开始 · 先清 $due 个到期" else "开始今天的学习") {
        startSession()
    }
    main.addView(start, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    col.addView(main)
    col.addView(ui.spacer(14f))

    /* 连续天数 + 总词量 */
    val row2 = ui.row()
    val streakCard = ui.card(16f, 20f)
    streakCard.addView(ui.tv("连续", 12f, pal.dim))
    streakCard.addView(ui.tv("${Repo.streak} 天", 22f, pal.accent, bold = true))
    row2.addView(streakCard, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row2.addView(ui.spacer(0f).also { it.layoutParams = LinearLayout.LayoutParams(ui.dp(12f), 1) })
    val total = ui.card(16f, 20f)
    total.addView(ui.tv("词库", 12f, pal.dim))
    total.addView(ui.tv("${Repo.n} 词", 22f, pal.accent2, bold = true))
    row2.addView(total, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    col.addView(row2)
    col.addView(ui.spacer(20f))

    /* 五层进度 */
    col.addView(ui.tv("五个层级", 16f, pal.text, bold = true))
    col.addView(ui.spacer(10f))
    val box = ui.card(16f, 22f)
    for (l in 0..4) {
        val st = NativeCore.stats(l, System.currentTimeMillis())
        val lvTotal = st[0].coerceAtLeast(1)
        val lvLearned = st[1]
        val r = ui.row()
        val name = ui.tv(Repo.levelNames[l], 14f, pal.text, bold = true)
        r.addView(name, LinearLayout.LayoutParams(ui.dp(58f), ViewGroup.LayoutParams.WRAP_CONTENT))
        val bar = ui.progressBar(lvLearned.toFloat() / lvTotal, 7f, if (l == 4) pal.accent2 else pal.accent)
        val barLp = LinearLayout.LayoutParams(0, ui.dp(7f), 1f)
        barLp.topMargin = ui.dp(4f)
        r.addView(bar, barLp)
        val num = ui.tv("$lvLearned/${st[0]}", 12f, pal.dim)
        num.gravity = Gravity.END
        r.addView(num, LinearLayout.LayoutParams(ui.dp(92f), ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(r)
        if (l < 4) {
            box.addView(ui.spacer(12f))
        }
    }
    col.addView(box)
    col.addView(ui.spacer(20f))

    /* 算法提示 */
    val tip = ui.card(18f, 22f, fill = pal.mix(pal.surf, pal.accent, 0.08f), stroke = false)
    tip.addView(ui.tv("ANCHOR 今天在做什么", 14f, pal.accent, bold = true))
    tip.addView(ui.spacer(8f))
    tip.addView(
        ui.tv(
            "答对但想得久，加固最多；靠提示答对只算六成。形近音近的词不会排在同一天，避免越背越混。",
            13f, pal.dim
        )
    )
    col.addView(tip)

    return sv
}

private fun MainActivity.miniStat(label: String, value: String): LinearLayout {
    val b = LinearLayout(this)
    b.orientation = LinearLayout.VERTICAL
    b.gravity = Gravity.CENTER
    b.addView(ui.tv(value, 20f, pal.text, bold = true))
    b.addView(ui.tv(label, 11f, pal.dim))
    return b
}

/** 环形进度：渐变弧 + 中心两行字。 */
class RingView(ctx: Context, private val pal: Pal) : View(ctx) {
    var progress = 0f
    var centerTop = ""
    var centerBottom = ""
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 12f
        strokeCap = Paint.Cap.ROUND
        color = pal.surf2
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 12f
        strokeCap = Paint.Cap.ROUND
        shader = SweepGradient(0f, 0f, intArrayOf(pal.accent, pal.accent2, pal.accent), floatArrayOf(0f, 0.5f, 1f))
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.text
        textSize = resources.displayMetrics.scaledDensity * 34f
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.dim
        textSize = resources.displayMetrics.scaledDensity * 13f
        textAlign = Paint.Align.CENTER
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = minOf(w, h) / 2f - bgPaint.strokeWidth
        arcPaint.shader = SweepGradient(w / 2f, h / 2f, intArrayOf(pal.accent, pal.accent2, pal.accent), floatArrayOf(0f, 0.55f, 1f))
        rect.set((w - 2 * r) / 2f, (h - 2 * r) / 2f, (w + 2 * r) / 2f, (h + 2 * r) / 2f)
    }

    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        canvas.drawArc(rect, 0f, 360f, false, bgPaint)
        canvas.drawArc(rect, -90f, 360f * progress.coerceIn(0f, 1f), false, arcPaint)
        canvas.drawText(centerTop, width / 2f, height / 2f + textPaint.textSize * 0.1f, textPaint)
        canvas.drawText(centerBottom, width / 2f, height / 2f + textPaint.textSize * 0.95f, subPaint)
    }
}