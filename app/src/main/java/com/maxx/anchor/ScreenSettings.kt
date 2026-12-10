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
        upCard.addView(ui.label("UPDATE", pal.accent2))
        upCard.addView(ui.space(8f))
        val verTv = ui.tv("本机 ${Updater.localName(a)}", 17f, pal.text, bold = true, mono = true)
        upCard.addView(verTv)
        upCard.addView(ui.space(4f))
        val noteTv = ui.tv("", 12f, pal.dim)
        upCard.addView(noteTv)

        val pb = android.widget.ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
        pb.max = 1000
        pb.progressTintList = android.content.res.ColorStateList.valueOf(pal.accent)
        pb.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(pal.line)
        val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(4f))
        plp.topMargin = ui.dp(12f)
        upCard.addView(pb, plp)
        pb.visibility = View.GONE

        upCard.addView(ui.space(12f))
        val upBtn = ui.primary("检查更新") {}
        upCard.addView(upBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(46f)))
        upCard.addView(ui.space(8f))
        val subTv = ui.tv("更新走 GitHub，装完词库和进度都不动。", 11f, pal.dim)
        upCard.addView(subTv)

        fun paint() {
            val local = Updater.localName(a)
            verTv.text = "本机 $local"
            when (Updater.state) {
                Updater.CHECKING -> {
                    noteTv.text = "正在问服务器…"
                    noteTv.setTextColor(pal.dim)
                    upBtn.text = "检查中…"
                    upBtn.alpha = 0.5f
                    pb.visibility = View.GONE
                }
                Updater.AVAILABLE -> {
                    noteTv.text = "远端 ${Updater.latestName}" +
                        (if (Updater.notes.isNotEmpty()) " · ${Updater.notes}" else "")
                    noteTv.setTextColor(pal.accent)
                    upBtn.text = "更新到 ${Updater.latestName}"
                    upBtn.alpha = 1f
                    pb.visibility = View.GONE
                }
                Updater.DOWNLOADING -> {
                    noteTv.text = "下载中 ${(Updater.progress * 100).toInt()}%"
                    noteTv.setTextColor(pal.accent2)
                    upBtn.text = "下载中…"
                    upBtn.alpha = 0.5f
                    pb.visibility = View.VISIBLE
                    pb.progress = (Updater.progress * 1000).toInt()
                }
                Updater.READY -> {
                    noteTv.text = "包已下好，点一下装"
                    noteTv.setTextColor(pal.accent)
                    upBtn.text = "安装 ${Updater.latestName}"
                    upBtn.alpha = 1f
                    pb.visibility = View.VISIBLE
                    pb.progress = 1000
                }
                Updater.LATEST -> {
                    noteTv.text = "已是最新" + Kao.pick(Kao.done)
                    noteTv.setTextColor(pal.dim)
                    upBtn.text = "再查一次"
                    upBtn.alpha = 1f
                    pb.visibility = View.GONE
                }
                Updater.FAILED -> {
                    noteTv.text = "没查成：${Updater.err}"
                    noteTv.setTextColor(pal.warn)
                    upBtn.text = "重试"
                    upBtn.alpha = 1f
                    pb.visibility = View.GONE
                }
                else -> {
                    noteTv.text = "点一下看有没有新版"
                    noteTv.setTextColor(pal.dim)
                    upBtn.text = "检查更新"
                    upBtn.alpha = 1f
                    pb.visibility = View.GONE
                }
            }
        }

        fun startDownload() {
            pb.visibility = View.VISIBLE
            paint()
            Updater.download(a, { p ->
                a.runOnUiThread {
                    pb.progress = (p * 1000).toInt()
                    noteTv.text = "下载中 ${(p * 100).toInt()}%"
                }
            }) { f, _ ->
                a.runOnUiThread {
                    paint()
                    if (f != null) {
                        val ok = Updater.install(a, f)
                        if (ok) a.toast("交给系统安装了")
                    } else {
                        a.toast("下载没成，稍后再试")
                    }
                }
            }
        }

        upBtn.setOnClickListener {
            when (Updater.state) {
                Updater.AVAILABLE -> startDownload()
                Updater.READY -> Updater.file?.let { Updater.install(a, it) }
                Updater.CHECKING, Updater.DOWNLOADING -> {}
                else -> {
                    paint()
                    Updater.check(a) { a.runOnUiThread { paint() } }
                }
            }
        }
        paint()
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
        col.addView(paceCard)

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