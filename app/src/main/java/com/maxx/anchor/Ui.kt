package com.maxx.anchor

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 手写 UI 层。没有 androidx，没有 constraintlayout，卡片/按钮/进度条全是
 * GradientDrawable 画出来的。科技感来自三样东西：hairline 描边、等宽小字、渐变色。
 */
class Ui(val ctx: Context, val pal: Pal) {

    fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics
    ).toInt()

    fun round(radius: Float, fill: Int, stroke: Int? = null, strokeW: Float = 1f): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radius).toFloat()
        d.setColor(fill)
        if (stroke != null) d.setStroke(dp(strokeW), stroke)
        return d
    }

    fun gradient(c1: Int, c2: Int, radius: Float): GradientDrawable {
        val d = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2))
        d.cornerRadius = dp(radius).toFloat()
        return d
    }

    fun tv(
        text: String, size: Float, color: Int = pal.text,
        bold: Boolean = false, mono: Boolean = false
    ): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        if (mono) t.typeface = Typeface.MONOSPACE
        t.includeFontPadding = false
        return t
    }

    /** 等宽大写小字，界面里那些“STAGE / 06”就用它 */
    fun label(text: String, color: Int = pal.dim): TextView {
        val t = tv(text, 10.5f, color, bold = true, mono = true)
        t.letterSpacing = 0.14f
        return t
    }

    fun section(title: String, right: View? = null): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(label(title), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (right != null) row.addView(right)
        val wrap = LinearLayout(ctx)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(0, dp(18f), 0, dp(8f))
        wrap.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return wrap
    }

    fun card(radius: Float = 21f, fill: Int = pal.surf, stroke: Int? = pal.line): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        l.background = round(radius, fill, stroke, 1f)
        l.setPadding(dp(16f), dp(16f), dp(16f), dp(16f))
        // 一点点投影，卡片才不像一块贴纸；深色下几乎看不见，浅色下刚好
        l.elevation = dp(if (pal.dark) 0f else 3f).toFloat()
        return l
    }

    /** 带一点强调色描边的卡，用来放“主信息” */
    fun panel(radius: Float = 22f): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        val d = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(pal.alpha(pal.accent, 0.10f), pal.alpha(pal.accent2, 0.08f)))
        d.cornerRadius = dp(radius).toFloat()
        d.setStroke(dp(1f), pal.alpha(pal.accent, 0.28f))
        l.background = d
        l.setPadding(dp(18f), dp(18f), dp(18f), dp(18f))
        return l
    }

    /** 按下缩一点、松开弹回来，点哪儿都有回应 */
    fun pressable(t: View) {
        t.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    v.animate().scaleX(0.975f).scaleY(0.975f).setDuration(70).start()
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(130)
                        .setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
            }
            false
        }
    }

    fun primary(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 15.5f, pal.onAccent, bold = true)
        t.gravity = Gravity.CENTER
        val d = gradient(pal.accent, pal.accent2, 16f)
        t.background = RippleDrawable(ColorStateList.valueOf(pal.alpha(pal.onAccent, 0.18f)), d, null)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        pressable(t)
        return t
    }

    fun ghost(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 14f, pal.text, bold = true)
        t.gravity = Gravity.CENTER
        val d = round(14f, pal.surf2, pal.line)
        t.background = RippleDrawable(ColorStateList.valueOf(pal.alpha(pal.accent, 0.16f)), d, null)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        pressable(t)
        return t
    }

    fun chip(text: String, active: Boolean, onClick: () -> Unit): TextView {
        val t = tv(text, 12.5f, if (active) pal.onAccent else pal.dim, bold = active)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(13f), dp(7f), dp(13f), dp(7f))
        val d = if (active) gradient(pal.accent, pal.accent2, 12f)
        else round(12f, pal.alpha(pal.surf2, 0.9f), pal.line)
        t.background = RippleDrawable(ColorStateList.valueOf(pal.alpha(pal.accent, 0.2f)), d, null)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        pressable(t)
        return t
    }

    fun pill(text: String, color: Int): TextView {
        val t = tv(text, 11f, color, bold = true, mono = true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(9f), dp(3f), dp(9f), dp(3f))
        t.background = round(9f, pal.alpha(color, 0.13f), pal.alpha(color, 0.4f))
        return t
    }

    /** 细进度条 */
    fun bar(ratio: Float, color: Int = pal.accent, h: Float = 6f): LinearLayout {
        val outer = LinearLayout(ctx)
        outer.orientation = LinearLayout.HORIZONTAL
        outer.background = round(h / 2, pal.alpha(pal.dim, 0.16f))
        val r = ratio.coerceIn(0.001f, 1f)
        val left = View(ctx)
        left.background = gradient(pal.alpha(color, 0.9f), pal.alpha(pal.accent2, 0.9f), h / 2)
        val right = View(ctx)
        outer.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, r))
        outer.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.001f - r))
        return outer
    }

    fun divider(): View {
        val v = View(ctx)
        v.setBackgroundColor(pal.alpha(pal.line, 0.9f))
        return v
    }

    fun space(h: Float): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(1, dp(h))
        return v
    }

    fun row(): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.HORIZONTAL
        l.gravity = Gravity.CENTER_VERTICAL
        return l
    }

    fun col(): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        return l
    }

    /** 数字大屏用的等宽数字块 */
    fun stat(value: String, unit: String, caption: String, color: Int = pal.text): LinearLayout {
        val l = col()
        val numRow = row()
        numRow.addView(tv(value, 24f, color, bold = true, mono = true))
        if (unit.isNotEmpty()) {
            val u = tv(unit, 11f, pal.dim, mono = true)
            u.setPadding(dp(4f), dp(9f), 0, 0)
            numRow.addView(u)
        }
        l.addView(numRow)
        l.addView(tv(caption, 11f, pal.dim))
        return l
    }
}

/** 背景：深色下是星图网格，浅色下是雾面。用 Canvas 直接画，省掉图片资源。 */
class TechBg(ctx: Context, val pal: Pal) : View(ctx) {
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = pal.alpha(pal.accent, if (pal.dark) 0.055f else 0.05f)
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        canvas.drawColor(pal.bg)
        val step = resources.displayMetrics.density * 34f
        var x = 0f
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, grid)
            x += step
        }
        var y = 0f
        while (y < h) {
            canvas.drawLine(0f, y, w, y, grid)
            y += step
        }
        glow.shader = RadialGradient(
            w * 0.86f, -h * 0.05f, w * 0.85f,
            intArrayOf(pal.alpha(pal.accent2, if (pal.dark) 0.18f else 0.10f), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.86f, -h * 0.05f, w * 0.85f, glow)
        glow.shader = RadialGradient(
            w * 0.05f, h * 0.9f, w * 0.7f,
            intArrayOf(pal.alpha(pal.pink, if (pal.dark) 0.10f else 0.07f), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.05f, h * 0.9f, w * 0.7f, glow)
    }
}

/** 底部导航图标，Path 手绘，不用图片。 */
class NavIcon(ctx: Context, val kind: Int, color: Int) : View(ctx) {
    fun setColor(c: Int) {
        p.color = c
        invalidate()
    }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ctx.resources.displayMetrics.density * 1.6f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val c = FloatArray(2).also { it[0] = w / 2; it[1] = h / 2 }
        val r = Math.min(w, h) / 2f * 0.78f
        path.reset()
        when (kind) {
            0 -> { // 今日：圆环 + 指针
                canvas.drawCircle(c[0], c[1], r, p)
                canvas.drawLine(c[0], c[1] - r * 0.55f, c[0], c[1], p)
                canvas.drawLine(c[0], c[1], c[0] + r * 0.45f, c[1] + r * 0.35f, p)
            }
            1 -> { // 语法：折页
                path.moveTo(c[0] - r * 0.8f, c[1] - r)
                path.lineTo(c[0] + r * 0.8f, c[1] - r)
                path.lineTo(c[0] + r * 0.8f, c[1] + r)
                path.lineTo(c[0] - r * 0.8f, c[1] + r)
                path.close()
                canvas.drawPath(path, p)
                canvas.drawLine(c[0] - r * 0.4f, c[1] - r * 0.3f, c[0] + r * 0.4f, c[1] - r * 0.3f, p)
                canvas.drawLine(c[0] - r * 0.4f, c[1] + r * 0.2f, c[0] + r * 0.2f, c[1] + r * 0.2f, p)
            }
            2 -> { // 学习：闪电
                path.moveTo(c[0] + r * 0.25f, c[1] - r)
                path.lineTo(c[0] - r * 0.55f, c[1] + r * 0.1f)
                path.lineTo(c[0] + r * 0.05f, c[1] + r * 0.1f)
                path.lineTo(c[0] - r * 0.2f, c[1] + r)
                path.lineTo(c[0] + r * 0.6f, c[1] - r * 0.15f)
                path.lineTo(c[0] - r * 0.02f, c[1] - r * 0.15f)
                path.close()
                canvas.drawPath(path, p)
            }
            3 -> { // 词库：三格
                canvas.drawRect(c[0] - r, c[1] - r, c[0] + r, c[1] - r * 0.1f, p)
                canvas.drawRect(c[0] - r, c[1] + r * 0.12f, c[0] - r * 0.1f, c[1] + r, p)
                canvas.drawRect(c[0] + r * 0.08f, c[1] + r * 0.12f, c[0] + r, c[1] + r, p)
            }
            else -> { // 我的：人形
                canvas.drawCircle(c[0], c[1] - r * 0.42f, r * 0.42f, p)
                path.moveTo(c[0] - r * 0.75f, c[1] + r * 0.85f)
                path.quadTo(c[0], c[1] + r * 0.1f, c[0] + r * 0.75f, c[1] + r * 0.85f)
                canvas.drawPath(path, p)
            }
        }
    }
}