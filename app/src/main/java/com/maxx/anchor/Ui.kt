package com.maxx.anchor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/** 纯手写的轻量 UI 工具：不引任何第三方库，卡片/按钮/文字全靠 GradientDrawable。 */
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

    fun tv(text: String, size: Float, color: Int = pal.text, bold: Boolean = false, mono: Boolean = false): TextView {
        val t = TextView(ctx)
        t.text = text
        t.setTextColor(color)
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        t.typeface = when {
            mono -> Typeface.MONOSPACE
            bold -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            else -> Typeface.SANS_SERIF
        }
        t.includeFontPadding = false
        return t
    }

    fun card(pad: Float = 16f, radius: Float = 20f, fill: Int? = null, stroke: Boolean = true): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        c.background = round(radius, fill ?: pal.surf, if (stroke) pal.line else null)
        return c
    }

    fun row(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout {
        val r = LinearLayout(ctx)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = gravity
        return r
    }

    fun spacer(h: Float): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(1, dp(h))
        return v
    }

    fun weightSpace(): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        return v
    }

    fun lp(w: Int, h: Int, weight: Float = 0f): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.weight = weight
        return p
    }

    /** 主按钮：实心渐变 + 水波纹 */
    fun primary(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 16f, pal.onAccent, bold = true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(20f), dp(15f), dp(20f), dp(15f))
        val bg = gradient(pal.accent, pal.mix(pal.accent, pal.accent2, 0.55f), 18f)
        t.background = RippleDrawable(
            ColorStateList.valueOf(pal.alpha(Color.WHITE, if (pal.dark) 0.10f else 0.22f)), bg, null
        )
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    /** 次按钮：描边 */
    fun ghost(text: String, onClick: () -> Unit): TextView {
        val t = tv(text, 15f, pal.text, bold = true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(18f), dp(13f), dp(18f), dp(13f))
        val bg = round(18f, Color.TRANSPARENT, pal.line)
        t.background = RippleDrawable(ColorStateList.valueOf(pal.alpha(pal.text, 0.08f)), bg, null)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    /** 小胶囊标签 */
    fun chip(text: String, selected: Boolean, onClick: () -> Unit): TextView {
        val t = tv(text, 13f, if (selected) pal.onAccent else pal.dim, bold = selected)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
        t.background = round(14f, if (selected) pal.accent else pal.surf2, if (selected) null else pal.line)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    fun hline(): View {
        val v = View(ctx)
        v.setBackgroundColor(pal.line)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f))
        return v
    }

    fun progressBar(ratio: Float, h: Float = 8f, color: Int = pal.accent): View {
        val wrap = LinearLayout(ctx)
        wrap.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h))
        wrap.background = round(h / 2, pal.surf2)
        val fill = View(ctx)
        val r = ratio.coerceIn(0f, 1f)
        fill.background = round(h / 2, color)
        wrap.addView(fill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, r.coerceAtLeast(0.001f)))
        val rest = View(ctx)
        wrap.addView(rest, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (1f - r).coerceAtLeast(0.001f)))
        return wrap
    }
}