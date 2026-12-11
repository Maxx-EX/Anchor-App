package com.maxx.anchor

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar

/**
 * 更新那张弹窗。所有状态都在 Updater 里，这里只负责画，
 * 下载时靠 300ms 轮询刷新百分比和速度，不用回调穿透。
 */
object UpdateUI {
    private val handler = Handler(Looper.getMainLooper())

    fun open(a: MainActivity) {
        val ui = a.ui
        val pal = a.pal
        val sh = Sheet(a)

        val titleTv = ui.tv("", 22f, pal.text, bold = true)
        val subTv = ui.tv("", 12f, pal.dim)
        val kick = ui.label("UPDATE", pal.accent2)

        val verTv = ui.tv("", 14f, pal.text, bold = true, mono = true)
        val notesTv = ui.tv("", 12.5f, pal.dim)
        notesTv.setLineSpacing(ui.dp(3f).toFloat(), 1f)
        val pb = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal)
        pb.max = 1000
        pb.progressTintList = android.content.res.ColorStateList.valueOf(pal.accent)
        pb.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(pal.line)
        val statusTv = ui.tv("", 11.5f, pal.dim, mono = true)

        val btn = ui.primary("立即更新") {}
        val later = ui.ghost("稍后") {
            if (Updater.state == Updater.DOWNLOADING) {
                Updater.cancel()
                a.toast("不下了")
            } else {
                Pref.skipUpdate = Updater.latestName
                Pref.save(a)
            }
            sh.dismiss()
        }

        val head = LinearLayout(a)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(0, ui.dp(14f), 0, 0)
        head.addView(kick)
        head.addView(ui.space(7f))
        head.addView(titleTv)
        head.addView(ui.space(5f))
        head.addView(subTv)

        val info = LinearLayout(a)
        info.orientation = LinearLayout.VERTICAL
        info.background = ui.round(14f, pal.surf2, pal.line)
        info.setPadding(ui.dp(13f), ui.dp(12f), ui.dp(13f), ui.dp(12f))
        info.addView(verTv)
        info.addView(ui.space(7f))
        info.addView(notesTv)

        val buttons = LinearLayout(a)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.addView(later, LinearLayout.LayoutParams(0, ui.dp(46f), 1f))
        val gap = View(a)
        buttons.addView(gap, LinearLayout.LayoutParams(ui.dp(9f), 1))
        buttons.addView(btn, LinearLayout.LayoutParams(0, ui.dp(46f), 1.5f))

        sh.gap(0f)
        sh.view(head)
        sh.gap(14f)
        sh.view(info)
        sh.gap(12f)
        sh.view(pb, ui.dp(4f))
        sh.gap(6f)
        sh.view(statusTv)
        sh.gap(14f)
        sh.view(buttons)

        pb.visibility = View.GONE
        statusTv.visibility = View.GONE

        fun paint() {
            val local = Updater.localName(a)
            when (Updater.state) {
                Updater.CHECKING -> {
                    titleTv.text = "正在看有没有新版"
                    subTv.text = "服务器上那份清单说了算"
                    verTv.text = "本机 $local"
                    notesTv.text = "稍等一下，一般两秒内。"
                    btn.text = "检查中…"
                    btn.alpha = 0.5f
                    pb.visibility = View.GONE
                    statusTv.visibility = View.GONE
                }
                Updater.AVAILABLE -> {
                    titleTv.text = "有新版 ${Updater.latestName}"
                    subTv.text = "装的时候进度和词库都在，不用重来"
                    verTv.text = "$local  →  ${Updater.latestName}"
                    notesTv.text = Updater.notes.ifEmpty { "这次更新了什么，release 页里写着。" }
                    btn.text = "立即更新"
                    btn.alpha = 1f
                    later.text = "稍后"
                    pb.visibility = View.GONE
                    statusTv.visibility = View.GONE
                }
                Updater.DOWNLOADING -> {
                    val pct = (Updater.progress * 100).toInt()
                    titleTv.text = "下载中 $pct%"
                    subTv.text = "多镜像轮着试，哪个快走哪个"
                    verTv.text = "$local  →  ${Updater.latestName}"
                    notesTv.text = Updater.notes
                    pb.visibility = View.VISIBLE
                    pb.progress = (Updater.progress * 1000).toInt()
                    statusTv.visibility = View.VISIBLE
                    val sp = Updater.speedKbps
                    val left = if (Updater.totalBytes > 0)
                        Updater.totalBytes - Updater.gotBytes else 0L
                    val eta = if (sp > 8 && left > 0) (left / 1024 / sp).toInt() else -1
                    statusTv.text = buildString {
                        append(if (sp > 0) "$sp KB/s" else "连上了，等速度")
                        if (eta >= 0) append("  ·  还剩 ${if (eta < 60) "${eta} 秒" else "${eta / 60} 分钟"}")
                        if (Updater.totalBytes > 0)
                            append("  ·  ${Updater.totalBytes / 1048576} MB")
                    }
                    btn.text = "下载中…"
                    btn.alpha = 0.5f
                    later.text = "取消下载"
                }
                Updater.READY -> {
                    titleTv.text = "包下好了"
                    subTv.text = "点下面装，系统会问一次要不要覆盖"
                    pb.visibility = View.VISIBLE
                    pb.progress = 1000
                    statusTv.visibility = View.VISIBLE
                    statusTv.text = "已存到缓存，装完自动清"
                    btn.text = "安装 ${Updater.latestName}"
                    btn.alpha = 1f
                }
                Updater.LATEST -> {
                    titleTv.text = "已经是最新"
                    subTv.text = "有新版会自己冒出来"
                    verTv.text = "本机 $local"
                    notesTv.text = "当前 ${Updater.latestName.ifEmpty { local }}，没有可装的更新。"
                    pb.visibility = View.GONE
                    statusTv.visibility = View.GONE
                    btn.text = "知道了"
                    btn.alpha = 1f
                }
                Updater.FAILED -> {
                    titleTv.text = "没查成"
                    subTv.text = "网络或者镜像的问题，点一下再试"
                    verTv.text = "本机 $local"
                    notesTv.text = Updater.err.ifEmpty { "连不上服务器" }
                    pb.visibility = View.GONE
                    statusTv.visibility = View.GONE
                    btn.text = "重试"
                    btn.alpha = 1f
                }
                else -> {
                    titleTv.text = "版本"
                    subTv.text = "对外只有一个来源，省得装到一半对不上"
                    verTv.text = "本机 $local"
                    notesTv.text = "点下面问一下服务器。"
                    btn.text = "检查更新"
                    btn.alpha = 1f
                    later.text = "稍后"
                }
            }
        }

        fun startDownload() {
            paint()
            Updater.download(a, { p ->
                a.runOnUiThread {
                    if (Updater.state == Updater.DOWNLOADING) {
                        pb.visibility = View.VISIBLE
                        pb.progress = (p * 1000).toInt()
                        titleTv.text = "下载中 ${(p * 100).toInt()}%"
                    }
                }
            }) { f, _ ->
                a.runOnUiThread {
                    paint()
                    if (f != null) Updater.install(a, f) else a.toast("没下成，点重试换个镜像")
                }
            }
        }

        btn.setOnClickListener {
            when (Updater.state) {
                Updater.AVAILABLE -> startDownload()
                Updater.READY -> Updater.file?.let { Updater.install(a, it) }
                Updater.DOWNLOADING, Updater.CHECKING -> {}
                Updater.LATEST -> sh.dismiss()
                else -> {
                    Updater.check(a) { a.runOnUiThread { paint() } }
                    paint()
                }
            }
        }

        // 轮询：只在下载时跑，关掉就停
        val tick = object : Runnable {
            override fun run() {
                if (Updater.state == Updater.DOWNLOADING) {
                    paint()
                    handler.postDelayed(this, 300)
                }
            }
        }

        paint()
        sh.show()
        if (Updater.state == Updater.IDLE) {
            Updater.check(a) { a.runOnUiThread { paint() } }
            paint()
        }
        if (Updater.state == Updater.DOWNLOADING) handler.postDelayed(tick, 300)
    }

    /** 今日页顶上的小条：有新版就挂着，点开同一张卡 */
    fun bar(a: MainActivity): View? {
        if (!Updater.hasUpdate()) return null
        val ui = a.ui
        val pal = a.pal
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = ui.gradient(
            pal.alpha(pal.accent, 0.16f), pal.alpha(pal.accent2, 0.12f), 14f)
        row.setPadding(ui.dp(14f), ui.dp(11f), ui.dp(14f), ui.dp(11f))
        val star = ui.tv("✦", 13f, pal.accent)
        star.setPadding(0, 0, ui.dp(9f), 0)
        row.addView(star)
        val txt = ui.tv(
            if (Updater.state == Updater.READY) "${Updater.latestName} 已下好，点这里装"
            else "新版 ${Updater.latestName} 可以更新了",
            12.5f, pal.text, bold = true)
        row.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ui.tv("→", 14f, pal.accent))
        row.isClickable = true
        ui.pressable(row)
        row.setOnClickListener { open(a) }
        return row
    }
}
