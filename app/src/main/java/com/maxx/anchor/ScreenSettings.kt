package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.io.File

object ScreenSettings {
    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(a.header("我的", "语言、主题、版本"))

        /* 版本 / 更新 */
        col.addView(ui.section("版本"))
        val upCard = ui.card(18f)
        val upTop = LinearLayout(a)
        upTop.orientation = LinearLayout.HORIZONTAL
        upTop.gravity = Gravity.CENTER_VERTICAL
        val upLeft = LinearLayout(a)
        upLeft.orientation = LinearLayout.VERTICAL
        upLeft.addView(ui.tv("Anchor ${Updater.localName(a)}", 15f, pal.text, bold = true, mono = true))
        val stateText = when (Updater.state) {
            Updater.AVAILABLE -> "有新版 ${Updater.latestName}"
            Updater.DOWNLOADING -> "正在下载 ${(Updater.progress * 100).toInt()}%"
            Updater.READY -> "包已下好，等着装"
            Updater.LATEST -> "已是最新 " + Kao.pick(Kao.done)
            Updater.FAILED -> "上次没查成：${Updater.err}"
            else -> "检查更新、下新版本都在这"
        }
        upLeft.addView(ui.tv(stateText, 11.5f,
            if (Updater.state == Updater.FAILED) pal.warn else pal.dim))
        upTop.addView(upLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        upTop.addView(ui.pill(
            if (Updater.state == Updater.AVAILABLE) "NEW" else "OTA",
            if (Updater.state == Updater.AVAILABLE) pal.accent else pal.dim))
        upCard.addView(upTop)
        upCard.addView(ui.space(12f))
        upCard.addView(ui.primary(
            if (Updater.state == Updater.AVAILABLE) "看看这版改了什么" else "版本与更新"
        ) { UpdateUI.open(a) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(44f)))
        upCard.addView(ui.space(8f))
        upCard.addView(ui.tv("装的时候进度、词包、阶段都不动；网慢会自己换镜像。", 11f, pal.dim))
        col.addView(upCard)

        /* 语言 */
        col.addView(ui.section("学什么"))
        val langCard = ui.card(18f)
        langCard.addView(ui.tv(if (Repo.langId == "zh") "给外国人的中文版：注释是英文，练的是汉字和拼音。" else
            "换一门语言，进度各存各的，互不影响。", 12f, pal.dim))
        langCard.addView(ui.space(12f))
        for (m in Repo.modes) {
            val active = m.id == Repo.langId
            val row = LinearLayout(a)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(ui.dp(12f), ui.dp(11f), ui.dp(12f), ui.dp(11f))
            row.background = if (active) ui.gradient(pal.alpha(pal.accent, 0.14f), pal.alpha(pal.accent2, 0.10f), 13f)
            else ui.round(13f, pal.surf2)
            val left = LinearLayout(a)
            left.orientation = LinearLayout.VERTICAL
            left.addView(ui.tv(m.name, 14.5f, pal.text, bold = true))
            left.addView(ui.tv(m.nativeName, 11f, pal.dim, mono = m.id != "zh"))
            row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(ui.pill(if (active) "使用中" else "切换", if (active) pal.accent else pal.dim))
            row.isClickable = true
            row.setOnClickListener {
                if (m.id == Repo.langId) return@setOnClickListener
                val wait = ui.tv("正在切到${m.name}…", 12f, pal.dim)
                a.toast("切到${m.name}")
                Thread {
                    Repo.switchLang(m.id)
                    a.runOnUiThread { a.open(4) }
                }.start()
            }
            langCard.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            langCard.addView(ui.space(8f))
        }
        col.addView(langCard)

        /* 释义语言：只对英语模式有意义 */
        if (Repo.langId == "en") {
            col.addView(ui.section("释义"))
            val glossCard = ui.card(18f)
            glossCard.addView(ui.tv("中文释义看得快，英文释义更接近原生阅读。换过去之后，四选一和默写都给英文。", 12f, pal.dim))
            glossCard.addView(ui.space(10f))
            val grow = LinearLayout(a)
            grow.orientation = LinearLayout.HORIZONTAL
            val c1 = ui.chip("中文", !Repo.glossEn) {
                Repo.glossEn = false
                Pref.glossEn = false
                Pref.save(a)
                a.open(4)
            }
            val c2 = ui.chip("English", Repo.glossEn) {
                Repo.glossEn = true
                Pref.glossEn = true
                Pref.save(a)
                a.open(4)
            }
            val lp1 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp1.rightMargin = ui.dp(8f)
            grow.addView(c1, lp1)
            grow.addView(c2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            glossCard.addView(grow)
            col.addView(glossCard)
        }

        /* 主题 */
        col.addView(ui.section("外观"))
        val themeCard = ui.card(18f)
        val modes = arrayOf("跟随系统", "浅色", "深色")
        val themeRow = LinearLayout(a)
        themeRow.orientation = LinearLayout.HORIZONTAL
        for (i in 0..2) {
            val chip = ui.chip(modes[i], Pref.themeMode == i) {
                Pref.themeMode = i
                Pref.save(a)
                a.reloadTheme()
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.rightMargin = if (i < 2) ui.dp(8f) else 0
            themeRow.addView(chip, lp)
        }
        themeCard.addView(themeRow)
        themeCard.addView(ui.space(10f))
        themeCard.addView(ui.tv("深色是夜航舱：深靛底、薄荷环、紫罗兰进度。浅色偏雾白，白天不刺眼。", 11.5f, pal.dim))
        col.addView(themeCard)

        /* 节奏 */
        col.addView(ui.section("节奏"))
        val paceCard = ui.card(18f)
        paceCard.addView(stepper(a, "每轮新词", "${Pref.newLimit} 个") {
            Pref.newLimit = (Pref.newLimit + 5).coerceAtMost(60)
            Pref.save(a)
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "每次复习上限", "${Pref.reviewLimit} 个") {
            Pref.reviewLimit = (Pref.reviewLimit + 30).coerceAtMost(400)
            Pref.save(a)
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "每日目标", "${Pref.dayGoal} 题") {
            Pref.dayGoal = (Pref.dayGoal + 10).coerceAtMost(200)
            Pref.save(a)
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "朗读", if (Pref.voice) "开" else "关") {
            Pref.voice = !Pref.voice
            Pref.save(a)
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "女声风格", when (Pref.voiceStyle) {
            1 -> "元气"
            2 -> "沉稳"
            else -> "温柔"
        }) {
            Pref.voiceStyle = (Pref.voiceStyle + 1) % 3
            Pref.save(a)
            a.speak(sampleLine())
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "自动读新词", if (Pref.autoSpeak) "开" else "关") {
            Pref.autoSpeak = !Pref.autoSpeak
            Pref.save(a)
            a.open(4)
        })
        paceCard.addView(ui.divider())
        paceCard.addView(stepper(a, "语速", when {
            Pref.speechRate < 90 -> "慢 ${Pref.speechRate}%"
            Pref.speechRate > 105 -> "快 ${Pref.speechRate}%"
            else -> "正常 ${Pref.speechRate}%"
        }) {
            Pref.speechRate = when {
                Pref.speechRate < 90 -> 100
                Pref.speechRate < 105 -> 115
                else -> 80
            }
            Pref.save(a)
            a.speak(sampleLine())
            a.open(4)
        })
        paceCard.addView(ui.space(6f))
        paceCard.addView(ui.ghost("听一句") { a.speak(sampleLine()) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        col.addView(paceCard)

        /* 声音 */
        col.addView(ui.section("声音"))
        val voiceCard = ui.card(18f)
        val vr = LinearLayout(a)
        vr.orientation = LinearLayout.HORIZONTAL
        vr.gravity = Gravity.CENTER_VERTICAL
        val vl = LinearLayout(a)
        vl.orientation = LinearLayout.VERTICAL
        vl.addView(ui.tv("朗读音色", 14.5f, pal.text, bold = true))
        vl.addView(ui.tv(
            when (Pref.voiceSrc) {
                1 -> "在线女声 · 最自然，需联网"
                2 -> "系统音色" + (if (Pref.voiceName.isNotEmpty()) "：" + Pref.voiceName.take(18) else "")
                else -> "内置引擎 · 真人优先，断网也能读"
            }, 11.5f, pal.dim))
        vr.addView(vl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        vr.addView(ui.tv("›", 18f, pal.dim))
        vr.isClickable = true
        ui.pressable(vr)
        vr.setOnClickListener { a.showSub(ScreenVoice.view(a)) { a.open(4) } }
        voiceCard.addView(vr)
        col.addView(voiceCard)

        /* 预热 */
        col.addView(ui.section("预热"))
        val warmCard = ui.card(18f)
        val warmTitle = ui.tv("一键预热", 14.5f, pal.text, bold = true)
        val packed = try { VoicePack.count(a, Repo.langId) } catch (_: Throwable) { 0 }
        val warmSub = ui.tv("随包真人：${packed} 条。点一下把当前阶段的词也备到本地（最多 1500 词），之后朗读不会再冒合成音，也不等网络。",
            11.5f, pal.dim)
        warmCard.addView(warmTitle)
        warmCard.addView(ui.space(6f))
        warmCard.addView(warmSub)
        warmCard.addView(ui.space(4f))
        val warmTrack = LinearLayout(a)
        warmTrack.background = ui.round(2f, pal.alpha(pal.dim, 0.16f))
        val warmFill = View(a)
        warmFill.background = ui.round(2f, pal.accent2)
        warmTrack.addView(warmFill, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.001f))
        warmCard.addView(warmTrack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(4f)))
        warmCard.addView(ui.space(10f))
        val warmBtn = ui.primary("开始预热") {
            if (Warm.running) {
                a.toast("正在预热…")
                return@primary
            }
            Warm.start(a, {
                warmSub.text = Warm.label
                warmFill.layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT,
                    (Warm.pct / 100f).coerceIn(0.001f, 1f))
            }, { msg ->
                warmSub.text = msg
                warmFill.layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                a.toast(msg)
            })
            a.toast("开始预热，别退出应用")
        }
        warmCard.addView(warmBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(42f)))
        col.addView(warmCard)

        /* 词包 */
        col.addView(ui.section("词库"))
        val packCard = ui.card(18f)
        val packRow = LinearLayout(a)
        packRow.orientation = LinearLayout.HORIZONTAL
        packRow.gravity = Gravity.CENTER_VERTICAL
        val packLeft = LinearLayout(a)
        packLeft.orientation = LinearLayout.VERTICAL
        packLeft.addView(ui.tv("拓展词包", 14.5f, pal.text, bold = true))
        packLeft.addView(ui.tv("从网上拉别的词表，装完多一个阶段", 11.5f, pal.dim))
        packRow.addView(packLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        packRow.addView(ui.pill("${Repo.packs.size} 已装", pal.accent2))
        packRow.isClickable = true
        packRow.setOnClickListener { a.showSub(ScreenPacks.view(a)) { a.open(4) } }
        packCard.addView(packRow)
        col.addView(packCard)

        /* 数据 */
        col.addView(ui.section("数据"))
        val dataCard = ui.card(18f)
        dataCard.addView(ui.tv("进度存成二进制（ANC2），一个词 48 字节。${Repo.n} 个词大约 ${Repo.n * 48 / 1024} KB。",
            12f, pal.dim))
        dataCard.addView(ui.space(12f))
        val row1 = LinearLayout(a)
        row1.orientation = LinearLayout.HORIZONTAL
        row1.addView(ui.ghost("备份") {
            try {
                val f = File(a.getExternalFilesDir(null) ?: a.filesDir, "anchor_${Repo.langId}.bin")
                f.writeBytes(Repo.export())
                a.toast("存到 ${f.absolutePath}")
            } catch (t: Throwable) {
                a.toast("备份没成功")
            }
        }, LinearLayout.LayoutParams(0, ui.dp(40f), 1f))
        val g1 = View(a)
        row1.addView(g1, LinearLayout.LayoutParams(ui.dp(8f), 1))
        row1.addView(ui.ghost("恢复") {
            try {
                val f = File(a.getExternalFilesDir(null) ?: a.filesDir, "anchor_${Repo.langId}.bin")
                if (!f.exists()) {
                    a.toast("还没备份过")
                } else if (Repo.importBytes(f.readBytes())) {
                    Repo.saveState()
                    a.toast("恢复了 (・∀・)")
                    a.open(4)
                } else {
                    a.toast("这个文件对不上当前词库")
                }
            } catch (t: Throwable) {
                a.toast("恢复失败")
            }
        }, LinearLayout.LayoutParams(0, ui.dp(40f), 1f))
        dataCard.addView(row1)
        dataCard.addView(ui.space(10f))
        dataCard.addView(ui.ghost("清空这门语言的进度") {
            Sheet.confirm(
                a, "把${Repo.mode().name}的进度清空？",
                "所有词的掌握度、到期时间和今日记录都会归零。这个动作收不回来，建议先备份。",
                "清空", danger = true
            ) {
                Repo.resetAll()
                a.toast("清完了")
                a.open(4)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(40f)))
        col.addView(dataCard)

        /* 关于 */
        col.addView(ui.section("关于"))
        val about = ui.panel(18f)
        about.addView(ui.tv("ANCHOR", 18f, pal.text, bold = true, mono = true))
        about.addView(ui.tv("${Updater.localName(a)} · Kotlin 画界面，C 算记忆、解密与拆包", 11.5f, pal.dim))
        about.addView(ui.space(10f))
        about.addView(ui.tv("当前语言 ${Repo.mode().nativeName} · ${Repo.n} 词 · 语法 ${Grammar.forLang(Repo.langId).size} 条",
            12f, pal.dim))
        about.addView(ui.space(6f))
        about.addView(ui.tv("算法：稳定度 × 难度 × 负荷，四条通道各自记账，到期按超期比例排队。",
            12f, pal.dim))
        about.addView(ui.space(6f))
        about.addView(ui.tv("词库以 ANPK v2 存放：ChaCha20 逐段解密，头里带版本号，换版本、装词包都不动进度。",
            12f, pal.dim))
        about.addView(ui.space(8f))
        about.addView(ui.tv(Kao.pick(Kao.done), 12f, pal.accent))
        col.addView(about)

        return sv
    }

    /** 试听用的短句，跟着当前语言走 */
    private fun sampleLine(): String = when (Repo.langId) {
        "ja" -> "ご主人様、おかえりなさいませ。"
        "zh" -> "你好，今天也要加油。"
        else -> "Take it slow, one word at a time."
    }

    private fun stepper(a: MainActivity, title: String, value: String, onPlus: () -> Unit): View {
        val ui = a.ui
        val pal = a.pal
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, ui.dp(12f), 0, ui.dp(12f))
        row.addView(ui.tv(title, 13.5f, pal.text),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val v = ui.tv(value, 13f, pal.accent, bold = true, mono = true)
        v.setPadding(0, 0, ui.dp(10f), 0)
        row.addView(v)
        val plus = ui.ghost("+") { onPlus() }
        row.addView(plus, LinearLayout.LayoutParams(ui.dp(40f), ui.dp(32f)))
        return row
    }
}