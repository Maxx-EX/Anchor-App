package com.maxx.anchor

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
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

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val frame = FrameLayout(this)
        frame.addView(TechBg(this, pal), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content = FrameLayout(this)
        frame.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        navBar = buildNav()
        root.addView(navBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(64f)))
        setContentView(root)

        boot()

        tts = TextToSpeech(this) { }
    }

    private fun boot() {
        Thread {
            try {
                Repo.init(applicationContext)
            } catch (t: Throwable) {
                crashLog("Repo.init", t)
            }
            runOnUiThread {
                if (Repo.ready) {
                    open(0)
                    autoCheck()
                } else {
                    swap(errorView(RuntimeException("词库没装进来，词条数 0")))
                }
            }
        }.start()
    }

    private var autoChecked = false

    /** 开机静默查一次；有新版只在下面提示一句，不打断 */
    fun autoCheck() {
        if (autoChecked) return
        autoChecked = true
        if (Updater.state != Updater.IDLE) return
        Updater.check(this) {
            runOnUiThread {
                if (Updater.state == Updater.AVAILABLE)
                    toast("有新版 ${Updater.latestName}，去「我的」里更新")
            }
        }
    }

    fun applyChrome() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = pal.bg
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(pal.bg))
        val v = window.decorView
        v.systemUiVisibility = if (pal.dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
    }

    fun reloadTheme() {
        Pref.save(this)
        pal = Pal.resolve(this, Pref.themeMode)
        ui = Ui(this, pal)
        applyChrome()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(pal.bg)

        val frame = FrameLayout(this)
        frame.addView(TechBg(this, pal), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content = FrameLayout(this)
        frame.addView(content, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        navBar = buildNav()
        root.addView(navBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(64f)))
        setContentView(root)
        open(tab)
    }

    /* ---------- 底部导航 ---------- */
    private fun buildNav(): LinearLayout {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(pal.alpha(pal.surf, 0.96f))
        bar.setPadding(0, ui.dp(1f), 0, 0)
        val names = arrayOf("今日", "语法", "学习", "词库", "我的")
        for (i in 0 until 5) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val active = i == tab
            val icon = NavIcon(this, i, if (active) pal.accent else pal.dim)
            item.addView(icon, LinearLayout.LayoutParams(ui.dp(21f), ui.dp(21f)))
            val label = ui.tv(names[i], 9.5f, if (active) pal.accent else pal.dim, bold = active)
            label.gravity = Gravity.CENTER
            label.setPadding(0, ui.dp(3f), 0, 0)
            item.addView(label)
            // 底下那道短横：切页时点亮当前项
            val mark = View(this)
            mark.setBackgroundColor(if (active) pal.accent else Color.TRANSPARENT)
            val mlp = LinearLayout.LayoutParams(ui.dp(16f), ui.dp(2f))
            mlp.topMargin = ui.dp(4f)
            item.addView(mark, mlp)
            item.setOnClickListener {
                it.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70)
                    .withEndAction {
                        it.animate().scaleX(1f).scaleY(1f).setDuration(160)
                            .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
                    }.start()
                open(i)
            }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        return bar
    }

    fun open(index: Int) {
        tab = index
        onBack = null
        try {
            val v: View = when (index) {
                0 -> ScreenHome.view(this)
                1 -> ScreenGrammar.view(this)
                2 -> ScreenStudy.entry(this)
                3 -> ScreenDeck.view(this)
                else -> ScreenSettings.view(this)
            }
            swap(v)
        } catch (t: Throwable) {
            crashLog("open($index)", t)
            swap(errorView(t))
        }
        refreshNav()
    }

    fun errorView(t: Throwable): View {
        val (sv, col) = page()
        col.addView(header("这一屏没出来", "其他页还能用"))
        val c = ui.card(18f)
        c.addView(ui.tv(t.javaClass.simpleName + " · " + (t.message ?: ""), 13f, pal.warn))
        c.addView(ui.space(10f))
        c.addView(ui.tv("点下面回今日。要是老这样，把这段字发我。", 12.5f, pal.dim))
        col.addView(c)
        col.addView(ui.space(14f))
        col.addView(ui.primary("回今日") { open(0) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(50f)))
        return sv
    }

    fun crashLog(tag: String, t: Throwable) {
        try {
            java.io.File(filesDir, "crash.log").appendText("[$tag] " + android.util.Log.getStackTraceString(t) + "\n")
        } catch (_: Throwable) {
        }
    }

    fun swap(v: View) {
        val old = if (content.childCount > 0) content.getChildAt(0) else null
        content.removeAllViews()
        v.alpha = 0f
        v.translationY = ui.dp(14f).toFloat()
        v.scaleX = 0.992f
        v.scaleY = 0.992f
        content.addView(v, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.animate()
            .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(210)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
        old?.animate()?.alpha(0f)?.setDuration(90)?.start()
    }

    private fun refreshNav() {
        for (i in 0 until navBar.childCount) {
            val item = navBar.getChildAt(i) as LinearLayout
            val active = i == tab
            (item.getChildAt(0) as NavIcon).setColor(if (active) pal.accent else pal.dim)
            (item.getChildAt(1) as TextView).apply {
                setTextColor(if (active) pal.accent else pal.dim)
                typeface = Typeface.create(Typeface.SANS_SERIF,
                    if (active) Typeface.BOLD else Typeface.NORMAL)
            }
            (item.getChildAt(2) as View).setBackgroundColor(if (active) pal.accent else Color.TRANSPARENT)
            if (active) {
                item.getChildAt(2).scaleX = 0.4f
                item.getChildAt(2).animate().scaleX(1f).setDuration(220)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
    }

    /* ---------- 壳 ---------- */
    fun page(): Pair<ScrollView, LinearLayout> {
        val sv = ScrollView(this)
        sv.isVerticalScrollBarEnabled = false
        sv.clipToPadding = false
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(ui.dp(18f), ui.dp(18f), ui.dp(18f), ui.dp(26f))
        sv.addView(col, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return sv to col
    }

    fun header(title: String, sub: String? = null): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ui.tv(title, 24f, pal.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val lang = ui.tv("◍ " + Repo.mode().nativeName, 11f, pal.accent, bold = true, mono = true)
        lang.gravity = Gravity.CENTER
        lang.setPadding(ui.dp(9f), ui.dp(5f), ui.dp(9f), ui.dp(5f))
        lang.background = ui.round(9f, pal.alpha(pal.accent, 0.1f), pal.alpha(pal.accent, 0.35f))
        lang.setOnClickListener { open(4) }
        top.addView(lang)
        box.addView(top)
        if (sub != null) {
            val s = ui.tv(sub, 12f, pal.dim)
            s.setPadding(0, ui.dp(5f), 0, 0)
            box.addView(s)
        }
        return box
    }

    /** 阶段切换条：横向滚动的胶囊，切完立刻重建队列 */
    fun stageStrip(onChange: () -> Unit): HorizontalScrollView {
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.clipToPadding = false
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, ui.dp(2f), ui.dp(18f), ui.dp(2f))
        var activeAt = 0
        var k = 0
        for (st in Repo.stages()) {
            val active = st.id == Repo.stageId
            val n = Repo.stageCount(st.id)
            val chip = ui.chip(if (n > 0) "${st.name} ${n}" else st.name, active) {
                Repo.setStage(st.id)
                onChange()
            }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = ui.dp(8f)
            row.addView(chip, lp)
            if (active) activeAt = k
            k++
        }
        hs.addView(row)
        // 当前阶段可能在屏幕外，进来先滚到它，省得以为没有这个词表
        hs.post {
            val c = row.getChildAt(activeAt) ?: return@post
            hs.smoothScrollTo((c.left - ui.dp(10f)).coerceAtLeast(0), 0)
        }
        return hs
    }

    /** 二级页面：盖在当前页上，返回键回上一级 */
    fun showSub(v: View, back: () -> Unit) {
        swap(v)
        onBack = { back(); true }
    }

    fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    fun speak(text: String) {
        if (!Pref.voice) return
        try {
            tts?.language = when (Repo.langId) {
                "ja" -> Locale.JAPANESE
                "zh" -> Locale.SIMPLIFIED_CHINESE
                else -> Locale.US
            }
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