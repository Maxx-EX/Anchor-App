package com.maxx.anchor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * 今日：环形进度 + 阶段条 + 三格数字 + 一句顔文字。
 * 环上的 30 段小刻度会跟着进度亮，算是这一版最显眼的装饰。
 */
class RingView(ctx: Context, val pal: Pal, val ui: Ui) : View(ctx) {
    var progress = 0f
    var caption = ""
    var big = "0"
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG)

    private var anim: android.animation.ValueAnimator? = null

    /** 进页面时从 0 涨到目标值，比直接画一根完成的环有生气 */
    fun animateTo(target: Float, ms: Long = 850) {
        anim?.cancel()
        val from = progress
        anim = android.animation.ValueAnimator.ofFloat(from, target.coerceIn(0f, 1f)).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val cx = w / 2
        val cy = h / 2
        val d = resources.displayMetrics.density
        val r = Math.min(w, h) / 2 - d * 16f

        track.color = pal.alpha(pal.dim, 0.16f)
        track.strokeWidth = d * 9f
        canvas.drawCircle(cx, cy, r, track)

        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        arc.shader = SweepGradient(cx, cy,
            intArrayOf(pal.accent, pal.accent2, pal.pink, pal.accent),
            floatArrayOf(0f, 0.45f, 0.75f, 1f))
        arc.strokeWidth = d * 9f
        val sweep = 360f * progress.coerceIn(0f, 1f)
        if (sweep > 0.5f) canvas.drawArc(box, -90f, sweep, false, arc)

        val n = 30
        for (i in 0 until n) {
            val ang = Math.toRadians(-90.0 + 360.0 * i / n)
            val on = i.toFloat() / n <= progress
            tick.color = if (on) pal.alpha(pal.accent, 0.85f) else pal.alpha(pal.dim, 0.25f)
            tick.strokeWidth = d * (if (on) 1.8f else 1.1f)
            val r1 = r + d * 7f
            val r2 = r + d * (if (on) 12f else 9f)
            canvas.drawLine(
                cx + (Math.cos(ang) * r1).toFloat(), cy + (Math.sin(ang) * r1).toFloat(),
                cx + (Math.cos(ang) * r2).toFloat(), cy + (Math.sin(ang) * r2).toFloat(), tick
            )
        }

        txt.color = pal.text
        txt.textSize = d * 40f
        txt.textAlign = Paint.Align.CENTER
        canvas.drawText(big, cx, cy + d * 6f, txt)

        sub.color = pal.dim
        sub.textSize = d * 9.5f
        sub.textAlign = Paint.Align.CENTER
        canvas.drawText(caption, cx, cy + d * 27f, sub)
    }
}

object ScreenHome {
    fun view(a: MainActivity): View {
        val (sv, col) = a.page()
        val ui = a.ui
        val pal = a.pal

        val stage = Repo.stage()
        col.addView(a.header("今天", "连续 ${Repo.streak} 天 · ${Repo.mode().nativeName} · ${stage.name}"))
        col.addView(ui.space(12f))
        col.addView(a.stageStrip { a.open(0) })
        col.addView(ui.space(12f))
        UpdateUI.bar(a)?.let {
            col.addView(it)
            col.addView(ui.space(12f))
        }
        val recall = ui.card(18f)
        val rTop = LinearLayout(a)
        rTop.orientation = LinearLayout.HORIZONTAL
        rTop.gravity = Gravity.CENTER_VERTICAL
        rTop.addView(ui.label("今日回忆", pal.accent2),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rTop.addView(ui.tv("${Repo.todayLog.size} 条记录 ›", 11.5f, pal.dim, mono = true))
        recall.addView(rTop)
        recall.addView(ui.space(6f))
        recall.addView(ui.tv("把今天错的词捞出来，只练那一批。", 12f, pal.dim))
        recall.setOnClickListener { a.showSub(ScreenRecall.view(a)) { a.open(0) } }
        col.addView(recall)
        col.addView(ui.space(14f))

        val done = Repo.dayNew + Repo.dayReview
        val goal = Pref.dayGoal.coerceAtLeast(1)
        val ringCard = ui.panel(24f)
        val ring = RingView(a, pal, ui)
        ring.progress = 0f
        ring.animateTo(done.toFloat() / goal)
        ring.big = "$done"
        ring.caption = "/ $goal TODAY"
        ringCard.addView(ring, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(188f)))
        val hello = ui.tv(Kao.pick(Kao.hello), 12f, pal.dim)
        hello.gravity = Gravity.CENTER
        ringCard.addView(hello)
        col.addView(ringCard)

        col.addView(ui.space(10f))

        val tiles = LinearLayout(a)
        tiles.orientation = LinearLayout.HORIZONTAL
        tiles.addView(tile(a, "${Repo.dayNew}", "今日新词", pal.accent, 8))
        tiles.addView(tile(a, "${Repo.dayReview}", "今日复习", pal.accent2, 8))
        tiles.addView(tile(a, "${Repo.streak}", "连续天数", pal.pink, 0))
        col.addView(tiles)

        col.addView(ui.space(14f))

        val due = Repo.dueCount()
        val cta = ui.panel(20f)
        cta.addView(ui.label("STAGE · ${stage.name} / ${Repo.stageCount(stage.id)} 词", pal.accent))
        cta.addView(ui.space(8f))
        cta.addView(ui.tv(queueLine(due), 13f, pal.text))
        cta.addView(ui.space(12f))
        cta.addView(ui.primary("开始这一轮  →") { a.open(2) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(48f)))
        col.addView(cta)

        col.addView(ui.section("进度"))
        val prog = ui.card(18f)
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(cell(a, "${Repo.learnedCount()}", "已学"))
        row.addView(cell(a, "${Repo.masteredCount()}", "掌握"))
        row.addView(cell(a, "${Repo.n}", "词库总量"))
        prog.addView(row)
        prog.addView(ui.space(12f))
        prog.addView(ui.bar(Repo.learnedCount().toFloat() / Repo.n.coerceAtLeast(1)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(6f)))
        prog.addView(ui.space(9f))
        val pct = "%.1f".format(Repo.learnedCount() * 100f / Repo.n.coerceAtLeast(1))
        prog.addView(ui.tv("已学占词库 $pct%。总量不用追，先把这一层走完。", 11.5f, pal.dim))
        col.addView(prog)

        return sv
    }

    private fun queueLine(due: Int): String = when (Repo.langId) {
        "ja" -> "有 $due 个词到复习点了。现在开一轮？"
        "zh" -> "有 $due 个该复习。练一轮，三四分钟。"
        else -> "有 $due 个词排着队，一轮大约 ${maxOf(3, Repo.queue.size * 8 / 60)} 分钟。"
    }

    private fun tile(a: MainActivity, v: String, cap: String, color: Int, rightMargin: Int): LinearLayout {
        val ui = a.ui
        val c = ui.card(16f)
        c.setPadding(ui.dp(12f), ui.dp(12f), ui.dp(12f), ui.dp(11f))
        c.addView(ui.tv(v, 22f, color, bold = true, mono = true))
        c.addView(ui.tv(cap, 11f, a.pal.dim))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.rightMargin = ui.dp(rightMargin.toFloat())
        c.layoutParams = lp
        return c
    }

    private fun cell(a: MainActivity, v: String, k: String): LinearLayout {
        val c = LinearLayout(a)
        c.orientation = LinearLayout.VERTICAL
        c.addView(a.ui.tv(v, 18f, a.pal.text, bold = true, mono = true))
        c.addView(a.ui.tv(k, 11f, a.pal.dim))
        c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return c
    }
}