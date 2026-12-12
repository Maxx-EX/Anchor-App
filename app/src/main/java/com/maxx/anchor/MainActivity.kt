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

        setupTts()
    }

    private var voiceLang = ""

    /**
     * 朗读：尽量挑“好听的”。优先 Google 引擎（神经音色），
     * 再按音质、地区、female 标记打分，挑不到就用音高兜底。
     */
    private fun setupTts() {
        val listener = TextToSpeech.OnInitListener { st ->
            if (st != TextToSpeech.SUCCESS) return@OnInitListener
            val t = tts ?: return@OnInitListener
            try {
                t.setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                applyVoice(t)
            } catch (_: Throwable) {
            }
        }
        tts = try {
            packageManager.getPackageInfo("com.google.android.tts", 0)
            TextToSpeech(this, listener, "com.google.android.tts")
        } catch (t: Throwable) {
            TextToSpeech(this, listener)
        }
    }

    fun allVoices(): List<android.speech.tts.Voice> = try {
        val want = when (Repo.langId) {
            "ja" -> Locale.JAPANESE
            "zh" -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.US
        }
        (tts?.voices ?: emptySet()).filter { it.locale.language == want.language }
            .sortedBy { it.name }
    } catch (_: Throwable) {
        emptyList()
    }

    /** 名字里带 female 之类就算女声，只用来显示，最终由人自己听 */
    fun guessFemale(v: android.speech.tts.Voice): Boolean {
        val tag = (v.name + " " + ((v.features ?: emptySet<String>()).joinToString(" "))).lowercase()
        return !tag.contains("male") || tag.contains("female") ||
            tag.contains("sfg") || tag.contains("fis") || tag.contains("htm") ||
            tag.contains("kyuri") || tag.contains("nanami") || tag.contains("ccc")
    }

    fun applyVoice(t: TextToSpeech) {
        // 手动选过的优先，选不到再回到自动打分
        if (Pref.voiceName.isNotEmpty()) {
            try {
                val hit = t.voices?.firstOrNull { it.name == Pref.voiceName }
                if (hit != null) {
                    t.voice = hit
                    t.setPitch(pitchOf())
                    t.setSpeechRate(rateOf())
                    voiceLang = Repo.langId
                    return
                }
            } catch (_: Throwable) {
            }
        }
        val want = when (Repo.langId) {
            "ja" -> Locale.JAPANESE
            "zh" -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.US
        }
        var picked: android.speech.tts.Voice? = null
        var best = Int.MIN_VALUE
        try {
            val vs = t.voices
            if (vs != null) for (v in vs) {
                if (v.locale.language != want.language) continue
                val tag = (v.name + " " + ((v.features ?: emptySet<String>()).joinToString(" "))).lowercase()
                var sc = when (v.quality) {
                    android.speech.tts.Voice.QUALITY_VERY_HIGH -> 300
                    android.speech.tts.Voice.QUALITY_HIGH -> 200
                    android.speech.tts.Voice.QUALITY_NORMAL -> 100
                    else -> 0
                }
                if (v.locale.country.equals(want.country, true)) sc += 40
                // 女声优先：Google 那套名字里带 sfg / fis / htm 的基本都是女声
                val female = tag.contains("female") || tag.contains("woman") ||
                    tag.contains("girl") || tag.contains("sfg") || tag.contains("fis") ||
                    tag.contains("kyuri") || tag.contains("nanami") ||
                    tag.contains("htm") || tag.contains("ccc")
                if (female) sc += 160
                if (tag.contains("male") && !tag.contains("female")) sc -= 200
                // 本地音色先说得出话，在线的音质好但没网就哑了，稍微让本地占点便宜
                if (!v.isNetworkConnectionRequired) sc += 24
                if (!v.features.isNullOrEmpty()) {
                    if (v.features.contains("notInstalled")) sc -= 60
                }
                if (sc > best) { best = sc; picked = v }
            }
        } catch (_: Throwable) {
        }
        try {
            if (picked != null) t.voice = picked else t.language = want
            t.setPitch(pitchOf())
            t.setSpeechRate(rateOf())
            voiceLang = Repo.langId
        } catch (_: Throwable) {
        }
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
                    // 内置语音：后台先把数据解开、引擎点着，第一次点朗读不用等
                    try { OfflineTts.warm(applicationContext) } catch (_: Throwable) {}
                    try { VoicePack.warm(applicationContext) } catch (_: Throwable) {}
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
                if (Updater.state == Updater.AVAILABLE &&
                    Updater.latestName != Pref.skipUpdate) UpdateUI.open(this)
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

    /** 三档女声，靠音高和语速拉开差别，都在女声区间里 */
    fun pitchOf(): Float = when (Pref.voiceStyle) {
        1 -> 1.14f
        2 -> 0.98f
        else -> 1.04f
    }

    fun rateOf(): Float {
        val base = when (Pref.voiceStyle) {
            1 -> 1.04f
            2 -> 0.88f
            else -> 0.94f
        }
        return (base * Pref.speechRate / 100f).coerceIn(0.55f, 1.4f)
    }

    /** 长按朗读：慢速再来一遍，听不懂的时候用 */
    fun speakSlow(text: String) {
        try { Speech.stop() } catch (_: Throwable) {}
        val ok = try { Speech.slow(this, text) } catch (_: Throwable) { false }
        if (!ok) speak(text)
    }

    fun speak(text: String) {
        if (!Pref.voice) return
        // 任何一次新的朗读，先把上一条掐掉
        try { Speech.stop() } catch (_: Throwable) {}
        when (Pref.voiceSrc) {
            0 -> {
                // 有现成的真人录音就先放它；没有就本地合成，同时偷偷存一份，下次更自然
                val hit = try { Speech.cached(this, text) } catch (_: Throwable) { null }
                if (hit != null) {
                    try { OfflineTts.stop() } catch (_: Throwable) {}
                    Speech.playCached(this, hit)
                    return
                }
                // 随包的真人录音：常用词直接就是人声，不用听合成的
                val human = try { VoicePack.file(this, Repo.langId, text) } catch (_: Throwable) { null }
                if (human != null) {
                    try { OfflineTts.stop() } catch (_: Throwable) {}
                    Speech.playCached(this, human)
                    return
                }
                // 没有随包真人：先给网络 900ms，抢到就放真人；抢不到才用合成的
                if (OfflineTts.available(this)) {
                    val waiting = try {
                        Speech.playWait(this, text, 900) {
                            OfflineTts.speak(this, text)
                            try { Speech.prefetch(this, text) } catch (_: Throwable) {}
                        }
                    } catch (_: Throwable) { false }
                    if (waiting) return
                    OfflineTts.speak(this, text)
                    return
                }
                val taken = try { Speech.play(this, text) { speakLocal(text) } } catch (_: Throwable) { false }
                if (taken) return
                speakLocal(text)
            }
            1 -> {
                val human = try { VoicePack.file(this, Repo.langId, text) } catch (_: Throwable) { null }
                if (human != null && Speech.cached(this, text) == null) {
                    Speech.playCached(this, human)
                    try { Speech.prefetch(this, text) } catch (_: Throwable) {}
                    return
                }
                val taken = try { Speech.play(this, text) { speakLocal(text) } } catch (_: Throwable) { false }
                if (taken) return
                speakLocal(text)
            }
            else -> speakLocal(text)
        }
    }

    /** 系统 TTS：在线那条路不通时用它，保证按下去总有声 */
    fun speakLocal(text: String) {
        try {
            val t = tts ?: return
            if (voiceLang != Repo.langId) applyVoice(t)
            // 短句稍微慢一点更像人说话；成句按正常速度
            val long = text.length > 18 || text.any { it == '。' || it == '.' || it == '，' }
            t.setSpeechRate((rateOf() * if (long) 1.02f else 0.95f).coerceIn(0.55f, 1.4f))
            t.setPitch(pitchOf())
            val args = android.os.Bundle()
            args.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f)
            t.speak(text, TextToSpeech.QUEUE_FLUSH, args, "anchor-" + System.nanoTime())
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
        try { Speech.stop() } catch (_: Throwable) {}
        try { OfflineTts.stop() } catch (_: Throwable) {}
        if (Repo.ready) {
            try { Repo.flushLog() } catch (_: Throwable) {}
            Repo.saveState()
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        if (Repo.ready) {
            try { Repo.flushLog() } catch (_: Throwable) {}
            Repo.saveState()
        }
        super.onDestroy()
    }
}