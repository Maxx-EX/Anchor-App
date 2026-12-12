package com.maxx.anchor

import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max

/**
 * 学习流程。一道题 = 一个通道：
 *   0 认（四选一）  1 忆（给首字）  2 拼（默写）  3 用（例句挖空）
 * 判定不是非黑即白：差一两个字母按 0.6 分算，用了提示再打对折。
 */
object Study {
    var queue: IntArray = IntArray(0)
    var pos = 0
    var idx = -1
    var channel = 0
    var answered = false
    var hintUsed = false
    var startAt = 0L
    var right = 0
    var wrong = 0
    var building = false
    var roundStart = 0L
    var combo = 0
    var bestCombo = 0
    val wrongIds = ArrayList<Int>()

    fun reset() {
        queue = IntArray(0); pos = 0; idx = -1; answered = false
        hintUsed = false; right = 0; wrong = 0; building = false
        wrongIds.clear()
        roundStart = 0L
        combo = 0
        bestCombo = 0
    }
}

object ScreenStudy {

    fun entry(a: MainActivity): View {
        val ui = a.ui
        val container = LinearLayout(a)
        container.orientation = LinearLayout.VERTICAL
        container.setPadding(ui.dp(18f), ui.dp(18f), ui.dp(18f), ui.dp(18f))

        val head = LinearLayout(a)
        head.orientation = LinearLayout.VERTICAL
        head.addView(a.header("学习", "认 · 忆 · 拼 · 用，四条通道换着考"))
        head.addView(ui.space(12f))
        head.addView(a.stageStrip { a.open(2) })
        container.addView(head)

        // 一定要能滚：结算页一屏放不下六七个错词，之前是死板的一列，手指划不动
        val scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        val body = LinearLayout(a)
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val session = Session(a, container, body)
        if (Study.queue.isEmpty() || Study.pos >= Study.queue.size) {
            session.startCard()
        } else {
            session.render()
        }
        return container
    }

    /** 一次答题会话的界面与判定 */
    class Session(val a: MainActivity, val root: LinearLayout, val body: LinearLayout) {
        val ui = a.ui
        val pal = a.pal

        fun startCard() {
            body.removeAllViews()
            val c = ui.panel(22f)
            c.addView(ui.label("READY", pal.accent))
            c.addView(ui.space(10f))
            val st = Repo.stage()
            c.addView(ui.tv("${st.name} · ${Repo.stageCount(st.id)} 词", 20f, pal.text, bold = true))
            c.addView(ui.space(6f))
            c.addView(ui.tv("一轮 ${Pref.newLimit} 个新词，复习按到期排。", 12.5f, pal.dim))
            c.addView(ui.space(16f))
            c.addView(ui.primary("开始") { build() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(50f)))
            body.addView(c)

            if (Study.right + Study.wrong > 0) {
                body.addView(ui.space(10f))
                body.addView(ui.tv("上一轮：答对 ${Study.right}，答错 ${Study.wrong} ${Kao.pick(Kao.done)}", 12f, pal.dim))
            }
        }

        fun build() {
            if (Study.building) return
            Study.building = true
            body.removeAllViews()
            val wait = ui.tv(Kao.pick(Kao.empty), 13f, pal.dim)
            wait.gravity = Gravity.CENTER
            body.addView(wait)
            Thread {
                try {
                    Repo.buildQueue(Pref.newLimit, Pref.reviewLimit, 3)
                } catch (t: Throwable) {
                    a.crashLog("buildQueue", t)
                }
                a.runOnUiThread {
                    Study.building = false
                    Study.queue = Repo.queue
                    Study.pos = 0
                    Study.right = 0
                    Study.wrong = 0
                    Study.wrongIds.clear()
                    Study.combo = 0
                    Study.bestCombo = 0
                    Study.roundStart = System.currentTimeMillis()
                    if (Study.queue.isEmpty()) summary() else render()
                }
            }.start()
        }

        fun render() {
            body.removeAllViews()
            if (Study.pos >= Study.queue.size) { summary(); return }
            val i = Study.queue[Study.pos]
            Study.idx = i
            Study.answered = false
            Study.hintUsed = false
            val now = System.currentTimeMillis()
            Study.channel = NativeCore.pickChannel(i, (now / 60000L).toInt())
            // 小学、初中这两层先别上「拼」和「用」：基础和兴趣比默写重要
            if ((Repo.stageId == "p" || Repo.stageId == "j") && Study.channel >= 2) {
                Study.channel = if (Study.channel == 2) 1 else 0
            }
            // 这条词没有例句，就出不了「用」题，退回最容易的「认」
            if (Study.channel == 3 && Repo.exOf(i).isEmpty()) Study.channel = 0
            // 太长的词默写太虐，改成看义选词（日语/中文尤其）
            if (Study.channel == 2 && wordOf(i).length > 14) Study.channel = 0
            Study.startAt = now

            val top = LinearLayout(a)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            top.addView(ui.label("${Study.pos + 1} / ${Study.queue.size}", pal.dim),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (Study.combo >= 2) {
                val cb = ui.pill("COMBO ×${Study.combo}", pal.pink)
                cb.scaleX = 0.6f
                cb.scaleY = 0.6f
                cb.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2.4f)).start()
                val clp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                clp.rightMargin = ui.dp(8f)
                top.addView(cb, clp)
            }
            top.addView(ui.pill(channelName(Study.channel), pal.accent))
            body.addView(top)
            body.addView(ui.space(8f))
            body.addView(ui.bar((Study.pos.toFloat() / Study.queue.size).coerceIn(0f, 1f), pal.accent2),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(4f)))
            body.addView(ui.space(14f))

            when (Study.channel) {
                0 -> choice(i)
                1 -> typeIn(i, hint = true)
                2 -> typeIn(i, hint = false)
                else -> cloze(i)
            }

            // 词一露面就把它的真人录音悄悄抓下来，等手指按下去已经在了
            try {
                if (Pref.voiceSrc != 2) {
                    Speech.prefetch(a, wordOf(i))
                    // 顺手把后面两个词的读音也备好，连着答的时候不用等
                    var n = 0
                    var k = Study.pos + 1
                    while (n < 2 && k < Study.queue.size) {
                        val w = Repo.word[Study.queue[k]]
                        if (w.isNotEmpty()) {
                            Speech.prefetch(a, w)
                            n++
                        }
                        k++
                    }
                }
            } catch (_: Throwable) {}

            // 认、用 两个通道把词先读一遍，耳朵先记住形状
            if (Pref.autoSpeak && Pref.voice && (Study.channel == 0 || Study.channel == 3)) {
                val w = wordOf(i)
                body.postDelayed({ try { a.speak(w) } catch (_: Throwable) {} }, 260)
            }

            // 换题的时候整块往上浮一点，眼睛能跟得上
            body.alpha = 0f
            body.translationY = a.ui.dp(10f).toFloat()
            body.animate().alpha(1f).translationY(0f).setDuration(190)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }

        private fun channelName(c: Int) = when (c) {
            0 -> "认"
            1 -> "忆"
            2 -> "拼"
            else -> "用"
        }

        /** 大字 + 音标 + 朗读 */
        private fun promptCard(main: String, sub: String, showWord: Boolean): LinearLayout {
            val c = ui.panel(22f)
            val t = ui.tv(main, if (main.length > 22) 20f else 26f, pal.text, bold = true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, ui.dp(10f), 0, ui.dp(6f))
            c.addView(t)
            if (sub.isNotEmpty()) {
                val s = ui.tv(sub, 12.5f, pal.dim, mono = Repo.langId == "en")
                s.gravity = Gravity.CENTER
                c.addView(s)
            }
            if (showWord) {
                c.addView(ui.space(10f))
                val row = LinearLayout(a)
                row.gravity = Gravity.CENTER
                val spk = ui.ghost("◍ 朗读") { a.speak(wordOf(Study.idx)) }
                spk.setOnLongClickListener {
                    a.speakSlow(wordOf(Study.idx))
                    a.toast("慢速再念一遍")
                    true
                }
                row.addView(spk, LinearLayout.LayoutParams(ui.dp(96f), ui.dp(34f)))
                c.addView(row)
            }
            return c
        }

        private fun choice(i: Int) {
            // 认、写两个方向轮着来：看词选义（认）／看义选词（写）。
            // 释义太长的时候不反过来出，否则题目本身读不完。
            val gloss = Repo.glossOf(i).trim()
            val reverse = gloss.isNotEmpty() && gloss.length <= 30 && Math.random() < 0.32

            val sub = buildString {
                if (!reverse && Repo.phonOf(i).isNotEmpty()) append(Repo.phonOf(i))
                val pl = Repo.posLabel(i)
                if (pl.isNotEmpty()) {
                    if (isNotEmpty()) append("   ")
                    append(pl)
                }
            }
            body.addView(promptCard(if (reverse) gloss else Repo.word[i], sub, !reverse))
            body.addView(ui.space(14f))
            body.addView(ui.tv(if (reverse) "哪个词是这个意思" else "选一个正确的意思", 12f, pal.dim))
            body.addView(ui.space(8f))

            val answer = if (reverse) Repo.word[i] else gloss
            val opts = pickOptions(i, answer) { idx -> if (reverse) Repo.word[idx] else Repo.glossFast(idx).trim() }

            opts.forEachIndexed { k, o ->
                // 释义长了就自动缩字号，别把最后半句吃掉
                val fs = when {
                    o.length <= 12 -> 15.5f
                    o.length <= 24 -> 14.5f
                    o.length <= 38 -> 13.5f
                    else -> 12.5f
                }
                val t = ui.tv(o, fs, pal.text)
                t.gravity = Gravity.CENTER_VERTICAL
                t.maxLines = 3
                t.ellipsize = TextUtils.TruncateAt.END
                t.setLineSpacing(ui.dp(2f).toFloat(), 1f)
                t.setPadding(ui.dp(15f), ui.dp(14f), ui.dp(15f), ui.dp(14f))
                t.minHeight = ui.dp(58f)
                t.background = ui.round(15f, pal.surf, pal.line)
                t.isClickable = true
                t.setOnClickListener {
                    if (Study.answered) return@setOnClickListener
                    try { t.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY) } catch (_: Throwable) {}
                    Study.answered = true
                    t.animate().scaleX(0.985f).scaleY(0.985f).setDuration(70)
                        .withEndAction { t.animate().scaleX(1f).scaleY(1f).setDuration(90).start() }
                        .start()
                    val ok = o == answer
                    finish(i, if (ok) 1f else 0f, "正确答案：$answer")
                }
                body.addView(t, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                body.addView(ui.space(9f))
                t.alpha = 0f
                t.translationX = ui.dp(-10f).toFloat()
                t.animate().alpha(1f).translationX(0f).setStartDelay(60L + k * 45L)
                    .setDuration(200).start()
            }

            // 想不起来就别硬猜，看答案，算这题没拿下
            body.addView(ui.space(4f))
            body.addView(ui.ghost("想不起来，直接看答案") {
                if (Study.answered) return@ghost
                Study.answered = true
                finish(i, 0f, "正确答案：$answer")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        }

        /** 词性归一：n./v./a. 各自一类，选干扰项时同类别优先，选项才像同一道题 */
        private fun posKey(i: Int): String {
            val p = Repo.posOf(i).lowercase()
            if (p.isEmpty()) return ""
            return when {
                p.startsWith("adj") || p.startsWith("adv") || p == "a" || p.startsWith("ad") -> "a"
                p.startsWith("n") -> "n"
                p.startsWith("v") -> "v"
                else -> p.take(2)
            }
        }

        /**
         * 干扰项：同词性 > 长度接近 > 同一层（阶段）优先。
         * 之前只看长度、全库随机抽，才会在 “face” 下面蹦出「城邦」「构象的」。
         */
        private fun pickOptions(i: Int, answer: String, text: (Int) -> String): List<String> {
            val out = ArrayList<String>(4)
            out.add(answer)
            val seen = HashSet<String>()
            seen.add(answer)
            val ansLen = answer.length
            val myPos = posKey(i)
            val myStage = Repo.stageOf.getOrElse(i) { -1 }
            val zhLike = Repo.langId == "zh" || Repo.langId == "ja"

            fun ok(idx: Int, m: String, slack: Int, cap: Int): Boolean {
                if (idx == i) return false
                if (m.isEmpty() || m.length > cap) return false
                if (Math.abs(m.length - ansLen) > slack) return false
                if (zhLike && (m.contains(answer) || answer.contains(m))) return false
                return seen.add(m)
            }

            fun take(idx: Int, slack: Int, cap: Int) {
                val m = text(idx)
                if (ok(idx, m, slack, cap)) out.add(m)
            }

            /* 一轮比一轮松：同词性同长度 → 同词性 → 同长度 → 随便 */
            val tiers = arrayOf(
                Triple(1, Math.max(3, ansLen / 4), 26),   // 同词性 + 长度接近
                Triple(2, Math.max(6, ansLen / 2), 30),   // 只要长度接近
                Triple(3, 9999, 30),                      // 同阶段随便
                Triple(0, 9999, 40)                       // 全库兜底
            )
            for ((posStrict, slack, cap) in tiers) {
                var guard = 0
                while (out.size < 4 && guard < 600) {
                    guard++
                    var idx = (Math.random() * Repo.n).toInt()
                    // 七成从当前阶段里挑，剩下的才撒到全库，避免选项跨度太大
                    if (Math.random() < 0.7 && myStage >= 0) {
                        val pool = Repo.stageFilter()
                        if (pool.isNotEmpty()) idx = pool[(Math.random() * pool.size).toInt()]
                    }
                    if (posStrict == 1 && myPos.isNotEmpty() && posKey(idx) != myPos) continue
                    // posStrict 2：不挑词性；3：只保证同阶段（下面已经按阶段抽）
                    take(idx, slack, cap)
                }
                if (out.size >= 4) break
            }
            return out.shuffled()
        }

        private fun typeIn(i: Int, hint: Boolean) {
            val mean = Repo.glossOf(i)
            val sub = Repo.phonOf(i)
            body.addView(promptCard(mean, sub, false))
            body.addView(ui.space(14f))
            body.addView(ui.tv(if (hint) "把它写出来（首字已给）" else "默写这个词", 12f, pal.dim))
            body.addView(ui.space(8f))
            val input = EditText(a)
            input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
            input.setTextColor(pal.text)
            input.setHintTextColor(pal.alpha(pal.dim, 0.7f))
            input.hint = if (hint) firstLetter(i) + "…" else ""
            input.setSingleLine(true)
            input.setPadding(ui.dp(14f), ui.dp(12f), ui.dp(14f), ui.dp(12f))
            input.background = ui.round(14f, pal.surf, pal.line)
            input.inputType = InputType.TYPE_CLASS_TEXT or
                    if (Repo.langId == "en") InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS else 0
            body.addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            body.addView(ui.space(8f))
            val hintRow = LinearLayout(a)
            hintRow.orientation = LinearLayout.HORIZONTAL
            hintRow.addView(ui.ghost("提示") {
                if (Study.answered) return@ghost
                Study.hintUsed = true
                input.setText(firstLetter(i))
                input.setSelection(input.text.length)
            }, LinearLayout.LayoutParams(0, ui.dp(40f), 1f))
            val gap = View(a)
            hintRow.addView(gap, LinearLayout.LayoutParams(ui.dp(10f), 1))
            hintRow.addView(ui.primary("提交") { submitTyped(i, input.text.toString()) },
                LinearLayout.LayoutParams(0, ui.dp(40f), 1.6f))
            body.addView(hintRow)
            body.addView(ui.space(6f))
            body.addView(ui.ghost("不会，看答案") {
                if (Study.answered) return@ghost
                Study.answered = true
                finish(i, 0f, "答案是 ${wordOf(i)}")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        }

        private fun cloze(i: Int) {
            val ex = Repo.exOf(i)
            val gap = if (ex.isEmpty()) "" else ex.replace(wordOf(i), "______", ignoreCase = true)
            body.addView(promptCard(
                if (gap.isEmpty()) "把 ${wordOf(i)} 放进句子里" else gap,
                "填出缺的词", false
            ))
            body.addView(ui.space(14f))
            val input = EditText(a)
            input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
            input.setTextColor(pal.text)
            input.hint = "空里是什么？"
            input.setSingleLine(true)
            input.setPadding(ui.dp(14f), ui.dp(12f), ui.dp(14f), ui.dp(12f))
            input.background = ui.round(14f, pal.surf, pal.line)
            body.addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            body.addView(ui.space(10f))
            body.addView(ui.primary("提交") { submitTyped(i, input.text.toString()) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(44f)))
            body.addView(ui.space(8f))
            body.addView(ui.ghost("不会，看答案") {
                if (Study.answered) return@ghost
                Study.answered = true
                finish(i, 0f, "答案是 ${wordOf(i)}")
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        }

        private fun submitTyped(i: Int, raw: String) {
            if (Study.answered) return
            val ok = match(raw, i)
            Study.answered = true
            val score = when {
                ok && !Study.hintUsed -> 1f
                ok -> 0.6f
                similarity(raw, wordOf(i)) >= 0.75 -> 0.6f
                else -> 0f
            }
            finish(i, score, "答案是 ${wordOf(i)}")
        }

        private fun firstLetter(i: Int): String {
            val w = wordOf(i)
            return if (w.isEmpty()) "" else w.substring(0, 1)
        }

        private fun finish(i: Int, score: Float, reveal: String) {
            val elapsed = (System.currentTimeMillis() - Study.startAt).toInt().coerceIn(200, 120000)
            try {
                NativeCore.settle(i, Study.channel, score, elapsed,
                    if (Study.hintUsed) 1 else 0, Repo.load, System.currentTimeMillis())
            } catch (_: Throwable) {
            }
            val ok = score >= 0.6f
            if (ok) {
                Study.combo++
                if (Study.combo > Study.bestCombo) Study.bestCombo = Study.combo
            } else {
                Study.combo = 0
            }
            if (!ok && !Study.wrongIds.contains(i)) Study.wrongIds.add(i)
            Repo.logAnswer(i, Study.channel, ok)
            if (ok) Study.right++ else Study.wrong++
            if (NativeCore.seen(i) <= 1) Repo.dayNew++ else Repo.dayReview++
            Repo.bumpStreak()
            Repo.saveDay()
            feedback(i, score, reveal)
        }

        private fun feedback(i: Int, score: Float, reveal: String) {
            body.removeAllViews()
            val ok = score >= 0.6f
            val c = if (ok) ui.panel(22f) else ui.card(22f, pal.surf, pal.alpha(pal.warn, 0.5f))
            val kao = ui.tv(Kao.pick(if (ok) Kao.right else Kao.close), 15f, if (ok) pal.accent else pal.warn)
            kao.gravity = Gravity.CENTER
            c.addView(kao)
            c.addView(ui.space(10f))
            val head = ui.tv(
                when {
                    score >= 1f -> "答对了"
                    score > 0f -> "差一点，算半个"
                    else -> "这个先记下来"
                }, 19f, pal.text, bold = true
            )
            head.gravity = Gravity.CENTER
            c.addView(head)
            c.addView(ui.space(10f))
            val w = ui.tv(wordOf(i), 24f, pal.accent, bold = true)
            w.gravity = Gravity.CENTER
            c.addView(w)
            if (Repo.phonOf(i).isNotEmpty()) {
                val p = ui.tv(Repo.phonOf(i), 12.5f, pal.dim)
                p.gravity = Gravity.CENTER
                c.addView(p)
            }
            c.addView(ui.space(8f))
            c.addView(ui.tv(Repo.glossOf(i), 14f, pal.text).also { it.gravity = Gravity.CENTER })
            if (Repo.exOf(i).isNotEmpty()) {
                c.addView(ui.space(10f))
                c.addView(ui.tv(Repo.exOf(i), 12.5f, pal.dim))
                if (Repo.exCnOf(i).isNotEmpty()) c.addView(ui.tv(Repo.exCnOf(i), 12f, pal.alpha(pal.dim, 0.85f)))
            }
            if (Repo.phrOf(i).isNotEmpty()) {
                c.addView(ui.space(8f))
                c.addView(ui.pill(Repo.phrOf(i), pal.accent2))
            }
            body.addView(c)
            body.addView(ui.space(12f))
            body.addView(ui.primary(if (Study.pos + 1 >= Study.queue.size) "看结果" else "继续  →") {
                Study.pos++
                if (Study.pos >= Study.queue.size) summary() else render()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(50f)))
            body.addView(ui.space(8f))
            body.addView(ui.ghost("再听一遍") { a.speak(wordOf(i)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        }

        private fun summary() {
            body.removeAllViews()
            val total = Study.right + Study.wrong
            val rate = if (total == 0) 0 else Study.right * 100 / total
            val mins = if (Study.roundStart == 0L) 0
            else ((System.currentTimeMillis() - Study.roundStart) / 60000L).toInt()

            val c = ui.panel(22f)
            c.addView(ui.label("ROUND DONE", pal.accent))
            c.addView(ui.space(10f))
            c.addView(ui.tv(Kao.pick(if (rate >= 80) Kao.done else Kao.hello), 14f, pal.accent))
            c.addView(ui.space(8f))
            c.addView(ui.tv("$total 题 · 对 $rate%", 26f, pal.text, bold = true))
            c.addView(ui.space(6f))
            c.addView(ui.tv(
                "对 ${Study.right} · 错 ${Study.wrong} · 用时 ${if (mins < 1) "不到 1" else "$mins"} 分钟",
                12.5f, pal.dim
            ))
            if (Study.bestCombo >= 2) {
                c.addView(ui.space(6f))
                c.addView(ui.tv("最长连对 ${Study.bestCombo} 个 ✦", 12.5f, pal.pink, bold = true))
            }
            c.addView(ui.space(12f))
            c.addView(ui.bar(rate / 100f, pal.accent), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(5f)))
            body.addView(c)
            body.addView(ui.space(12f))

            if (Study.wrongIds.isNotEmpty()) {
                body.addView(ui.section("这轮错的 ${Study.wrongIds.size} 个"))
                for (i in Study.wrongIds.take(10)) {
                    val row = ui.card(15f)
                    val top = LinearLayout(a)
                    top.orientation = LinearLayout.HORIZONTAL
                    top.gravity = Gravity.CENTER_VERTICAL
                    top.addView(ui.tv(Repo.word[i], 15.5f, pal.text, bold = true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    top.addView(ui.pill(Repo.lv[i], pal.warn))
                    row.addView(top)
                    row.addView(ui.space(3f))
                    row.addView(ui.tv(Repo.glossOf(i), 12f, pal.dim))
                    row.setOnClickListener {
                        Repo.onlyIds = intArrayOf(i)
                        a.open(2)
                    }
                    body.addView(row)
                    body.addView(ui.space(7f))
                }
                body.addView(ui.space(4f))
                body.addView(ui.primary("只练这 ${Study.wrongIds.size} 个") {
                    Repo.onlyIds = Study.wrongIds.toIntArray()
                    Study.reset()
                    build()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(46f)))
                body.addView(ui.space(8f))
            }

            body.addView(ui.ghost("再来一轮（重新排队）") {
                Repo.onlyIds = null
                Study.reset()
                build()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(42f)))
            body.addView(ui.space(8f))
            body.addView(ui.ghost("回到今日") { a.open(0) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        }

        fun wordOf(i: Int): String = if (i in 0 until Repo.n) Repo.word[i] else ""

        /** 日语允许写假名或罗马音，中文允许写字或拼音 */
        fun match(raw: String, i: Int): Boolean {
            val t = norm(raw)
            if (t.isEmpty()) return false
            if (t == norm(Repo.word[i])) return true
            val phon = Repo.phonOf(i)
            for (part in phon.split("/", " / ")) {
                val p = norm(part)
                if (p.isNotEmpty() && p == t) return true
            }
            return false
        }

        fun norm(s: String): String = s.trim().lowercase()
            .replace(" ", "").replace("　", "").replace("·", "")

        fun similarity(a: String, b: String): Float {
            val x = norm(a)
            val y = norm(b)
            if (x.isEmpty() || y.isEmpty()) return 0f
            val d = lev(x, y)
            return 1f - d.toFloat() / max(x.length, y.length)
        }

        private fun lev(a: String, b: String): Int {
            val n = a.length
            val m = b.length
            var prev = IntArray(m + 1) { it }
            var cur = IntArray(m + 1)
            for (i in 1..n) {
                cur[0] = i
                for (j in 1..m) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                }
                val t = prev; prev = cur; cur = t
            }
            return prev[m]
        }
    }
}