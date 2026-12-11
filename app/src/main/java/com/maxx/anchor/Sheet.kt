package com.maxx.anchor

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * 从底上来的那张卡。所有弹窗都走这一个，省得每处各写一套。
 * 不用 Material 的 BottomSheet，因为工程里没有 androidx。
 */
class Sheet(private val a: MainActivity) {
    private val ui = a.ui
    private val pal = a.pal
    private val dialog = Dialog(a)
    private val root = FrameLayout(a)
    private val card = LinearLayout(a)
    private val bodyCol = LinearLayout(a)
    private var built = false

    init {
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

        root.setBackgroundColor(Color.TRANSPARENT)
        root.setOnClickListener { dismiss() }

        card.orientation = LinearLayout.VERTICAL
        card.background = ui.round(26f, pal.surf, pal.line)
        card.setPadding(ui.dp(18f), ui.dp(8f), ui.dp(18f), ui.dp(18f))
        card.isClickable = true
        card.elevation = ui.dp(18f).toFloat()

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.BOTTOM
        lp.leftMargin = ui.dp(9f)
        lp.rightMargin = ui.dp(9f)
        lp.bottomMargin = ui.dp(9f)
        root.addView(card, lp)

        // 顶部那道渐变小条，比一条纯色线显得活一点
        val strip = View(a)
        strip.background = ui.gradient(pal.accent, pal.accent2, 2f)
        val slp = LinearLayout.LayoutParams(ui.dp(52f), ui.dp(3f))
        slp.gravity = Gravity.CENTER_HORIZONTAL
        slp.topMargin = ui.dp(2f)
        card.addView(strip, slp)

        // 抓手
        val grab = View(a)
        grab.background = ui.round(2f, pal.alpha(pal.dim, 0.32f))
        val glp = LinearLayout.LayoutParams(ui.dp(34f), ui.dp(4f))
        glp.gravity = Gravity.CENTER_HORIZONTAL
        glp.topMargin = ui.dp(10f)
        card.addView(grab, glp)

        bodyCol.orientation = LinearLayout.VERTICAL
    }

    /** 头：上面一行小字 + 大字标题 + 一行说明 */
    fun head(kicker: String, title: String, sub: String? = null): Sheet {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(0, ui.dp(14f), 0, ui.dp(4f))
        box.addView(ui.label(kicker, pal.accent2))
        box.addView(ui.space(7f))
        box.addView(ui.tv(title, 21f, pal.text, bold = true))
        if (!sub.isNullOrEmpty()) {
            box.addView(ui.space(5f))
            box.addView(ui.tv(sub, 12f, pal.dim))
        }
        card.addView(box)
        return this
    }

    /** 正文；带高度就套一层滚动，不然长内容会把整张卡顶出屏幕 */
    fun body(v: View, heightDp: Float = 0f): Sheet {
        if (heightDp <= 0f) {
            bodyCol.addView(v, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return this
        }
        val sv = ScrollView(a)
        sv.isVerticalScrollBarEnabled = false
        sv.addView(v, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val max = (a.resources.displayMetrics.heightPixels * 0.56f).toInt()
        val h = minOf(ui.dp(heightDp), max)
        bodyCol.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        return this
    }

    fun gap(dp: Float = 12f): Sheet {
        bodyCol.addView(ui.space(dp))
        return this
    }

    fun view(v: View, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT): Sheet {
        bodyCol.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
        return this
    }

    /** 危险按钮：暖橙，别跟主色抢 */
    private fun dangerBtn(text: String, onClick: () -> Unit): View {
        val t = ui.tv(text, 15.5f, Color.WHITE, bold = true)
        t.gravity = Gravity.CENTER
        val d = ui.round(16f, pal.warn)
        t.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(pal.alpha(Color.WHITE, 0.2f)), d, null)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        ui.pressable(t)
        return t
    }

    /** 底部按钮行：左 ghost 右 primary，比例 1:1.4 */
    fun actions(
        ghost: String?, primary: String, danger: Boolean = false, onPrimary: () -> Unit
    ): Sheet {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, ui.dp(14f), 0, 0)
        val main: View = if (danger) dangerBtn(primary) { dismiss(); onPrimary() }
        else ui.primary(primary) { dismiss(); onPrimary() }
        if (!ghost.isNullOrEmpty()) {
            row.addView(ui.ghost(ghost) { dismiss() },
                LinearLayout.LayoutParams(0, ui.dp(46f), 1f))
            val gap = View(a)
            row.addView(gap, LinearLayout.LayoutParams(ui.dp(9f), 1))
            row.addView(main, LinearLayout.LayoutParams(0, ui.dp(46f), 1.5f))
        } else {
            row.addView(main, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(46f)))
        }
        bodyCol.addView(row)
        return this
    }

    fun build() {
        if (built) return
        built = true
        card.addView(bodyCol, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog.setContentView(root)
        // 先摆到屏幕外，等 show 的时候再推上来，避免先闪一下再动
        card.translationY = a.resources.displayMetrics.heightPixels.toFloat()
        card.alpha = 0.4f
        dialog.setOnKeyListener { _, keyCode, _ ->
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK) { dismiss(); true } else false
        }
        dialog.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            w.setDimAmount(0.62f)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    fun show(): Sheet {
        build()
        dialog.setOnShowListener {
            card.animate().translationY(0f).alpha(1f).setDuration(300)
                .setInterpolator(DecelerateInterpolator(1.8f)).start()
        }
        dialog.show()
        return this
    }

    fun isAlive(): Boolean = dialog.isShowing

    fun dismiss() {
        if (!dialog.isShowing) return
        val h = a.resources.displayMetrics.heightPixels.toFloat()
        card.animate().translationY(h).alpha(0.6f).setDuration(190)
            .withEndAction { try { dialog.dismiss() } catch (_: Throwable) {} }.start()
    }

    companion object {
        /** 一句确认，危险操作用 red = true */
        fun confirm(
            a: MainActivity, title: String, msg: String,
            okText: String = "确定", danger: Boolean = false, onOk: () -> Unit
        ) {
            Sheet(a)
                .head(if (danger) "CAREFUL" else "SURE", title, msg)
                .gap(16f)
                .actions("算了", okText, danger, onOk)
                .show()
        }
    }
}