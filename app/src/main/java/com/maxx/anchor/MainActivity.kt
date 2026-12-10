package com.maxx.anchor

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    lateinit var pal: Pal
    lateinit var ui: Ui
    lateinit var content: FrameLayout
    lateinit var navBar: LinearLayout
    var tab = 0
    var onBack: (() -> Boolean)? = null
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pref.load(this)
        pal = Pal.resolve(this, Pref.themeMode)
        ui = Ui(this, pal)
        applyChrome()

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        navBar = buildNav()
        root.addView(navBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(62f)))
        setContentView(root)

        Thread {
            Repo.init(applicationContext)
            runOnUiThread {
                if (Repo.ready) open(0) else swap(errorView(RuntimeException("词库解包失败，词条数 0")))
            }
        }.start()

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            try {
                java.io.File(filesDir, "crash.log").appendText(android.util.Log.getStackTraceString(e) + "\n")
            } catch (_: Throwable) {
            }
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }

        tts = TextToSpeech(this) { }
    }

    fun applyChrome() {
        window.statusBarColor = pal.bg
        window.navigationBarColor = pal.bg
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(pal.bg))
        val v = window.decorView
        if (pal.dark) {
            v.systemUiVisibility = 0
        } else {
            v.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        }
    }

    fun reloadTheme() {
        Pref.save(this)
        pal = Pal.resolve(this, Pref.themeMode)
        ui = Ui(this, pal)
        applyChrome()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        navBar = buildNav()
        root.addView(navBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(62f)))
        setContentView(root)
        open(tab)
    }

    /* ---------- 底部导航 ---------- */
    private fun buildNav(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setBackgroundColor(pal.surf)
        bar.gravity = Gravity.CENTER_VERTICAL
        val names = arrayOf("今日", "语法", "学习", "词库", "我的")
        for (i in 0 until 5) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val active = i == tab
            val icon = NavIcon(this, i, if (active) pal.accent else pal.dim)
            item.addView(icon, LinearLayout.LayoutParams(ui.dp(22f), ui.dp(22f)))
            val label = ui.tv(names[i], 10f, if (active) pal.accent else pal.dim, bold = active)
            label.gravity = Gravity.CENTER
            item.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            item.setOnClickListener { open(i) }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        return bar
    }

    /* ---------- 路由 ---------- */
    fun open(index: Int) {
        tab = index
        onBack = null
        try {
            val v: View = when (index) {
                0 -> screenHome()
                1 -> screenGrammar()
                2 -> screenStudyEntry()
                3 -> screenDeck()
                else -> screenSettings()
            }
            swap(v)
        } catch (t: Throwable) {
            crashLog("open($index)", t)
            swap(errorView(t))
        }
        refreshNav()
    }

    /** 任何一屏炸了都不让用户看到白屏 */
    private fun errorView(t: Throwable): View {
        val (sv, col) = page()
        col.addView(header("这一屏没画出来", "其他功能仍然可用"))
        val c = ui.card(18f, 20f)
        c.addView(ui.tv(t.javaClass.simpleName + ": " + (t.message ?: ""), 13f, pal.warn))
        c.addView(ui.spacer(10f))
        c.addView(ui.tv("回到今日试试；如果反复出现，把这条信息发给我。", 12.5f, pal.dim))
        col.addView(c)
        col.addView(ui.spacer(14f))
        col.addView(ui.primary("回到今日") { open(0) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return sv
    }

    fun crashLog(tag: String, t: Throwable) {
        try {
            val f = java.io.File(filesDir, "crash.log")
            f.appendText("[$tag] " + android.util.Log.getStackTraceString(t) + "\n")
        } catch (_: Throwable) {
        }
    }

    fun swap(v: View) {
        content.removeAllViews()
        v.alpha = 0f
        v.translationY = ui.dp(10f).toFloat()
        content.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.animate().alpha(1f).translationY(0f).setDuration(180).start()
    }

    private fun refreshNav() {
        val parent = navBar
        for (i in 0 until parent.childCount) {
            val item = parent.getChildAt(i) as LinearLayout
            val active = i == tab
            (item.getChildAt(0) as NavIcon).setColor(if (active) pal.accent else pal.dim)
            (item.getChildAt(1) as TextView).apply {
                setTextColor(if (active) pal.accent else pal.dim)
                typeface = android.graphics.Typeface.create(
                    android.graphics.Typeface.SANS_SERIF,
                    if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                )
            }
        }
    }

    /* ---------- 常用壳 ---------- */
    fun page(): Pair<ScrollView, LinearLayout> {
        val sv = ScrollView(this)
        sv.setBackgroundColor(pal.bg)
        sv.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(ui.dp(20f), ui.dp(18f), ui.dp(20f), ui.dp(28f))
        sv.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return sv to col
    }

    fun header(title: String, sub: String? = null): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(ui.tv(title, 26f, pal.text, bold = true))
        if (sub != null) {
            box.addView(ui.tv(sub, 13f, pal.dim))
            (box.getChildAt(1) as TextView).setPadding(0, ui.dp(6f), 0, 0)
        }
        return box
    }

    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    fun speak(text: String) {
        if (!Pref.voice) return
        try {
            tts?.language = Locale.US
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "w")
        } catch (_: Throwable) {
        }
    }

    override fun onBackPressed() {
        val handled = onBack?.invoke() ?: false
        if (handled) return
        if (tab != 0) { open(0); return }
        super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        if (Repo.ready) Repo.saveState()
    }

    override fun onDestroy() {
        tts?.shutdown()
        if (Repo.ready) Repo.saveState()
        super.onDestroy()
    }
}

/** 手画的五个导航图标，不用图片资源。 */
class NavIcon(ctx: Context, private val kind: Int, color: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.7f
        strokeCap = Paint.Cap.ROUND
        this.color = color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    fun setColor(c: Int) {
        paint.color = c
        fill.color = c
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        val r = minOf(w, h) * 0.34f
        when (kind) {
            0 -> {
                val p = Path()
                p.moveTo(cx - r * 1.15f, cy)
                p.lineTo(cx, cy - r)
                p.lineTo(cx + r * 1.15f, cy)
                canvas.drawPath(p, paint)
                canvas.drawRoundRect(RectF(cx - r * 0.8f, cy + r * 0.05f, cx + r * 0.8f, cy + r * 1.0f), r * 0.2f, r * 0.2f, paint)
            }
            1 -> {
                for (i in 0..2) {
                    val y = cy - r * 0.7f + i * r * 0.7f
                    canvas.drawLine(cx - r, y, cx + r * (if (i == 2) 0.2f else 1f), y, paint)
                }
                canvas.drawCircle(cx + r * 0.55f, cy + r * 0.7f, r * 0.18f, fill)
            }
            2 -> {
                val p = Path()
                p.moveTo(cx - r * 0.6f, cy - r * 0.85f)
                p.lineTo(cx + r * 0.95f, cy)
                p.lineTo(cx - r * 0.6f, cy + r * 0.85f)
                p.close()
                canvas.drawPath(p, fill)
            }
            3 -> {
                for (i in 0..2) {
                    val top = cy - r * 0.85f + i * r * 0.62f
                    canvas.drawRoundRect(RectF(cx - r, top, cx + r, top + r * 0.46f), r * 0.16f, r * 0.16f, paint)
                }
            }
            else -> {
                canvas.drawCircle(cx, cy - r * 0.45f, r * 0.42f, paint)
                val arc = RectF(cx - r * 0.85f, cy, cx + r * 0.85f, cy + r * 1.6f)
                canvas.drawArc(arc, 180f, 180f, false, paint)
            }
        }
    }
}