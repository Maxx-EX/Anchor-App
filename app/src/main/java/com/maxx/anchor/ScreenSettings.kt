package com.maxx.anchor

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.io.File

fun MainActivity.screenSettings(): View {
    val (sv, col) = page()
    col.addView(header("我的", "设置、数据与关于"))

    /* 学习数据 */
    val now = System.currentTimeMillis()
    val all = NativeCore.stats(-1, now)
    val data = ui.card(18f, 22f)
    data.addView(ui.tv("学习数据", 13f, pal.dim))
    data.addView(ui.spacer(10f))
    val r1 = ui.row()
    r1.addView(bigNum("${all[1]}", "已学"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    r1.addView(bigNum("${all[2]}", "掌握"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    r1.addView(bigNum("${all[3]}", "待复习"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    r1.addView(bigNum("${Repo.n}", "词库"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    data.addView(r1)
    col.addView(data)
    col.addView(ui.spacer(16f))

    /* 主题 */
    col.addView(sectionTitle("外观"))
    val themeCard = ui.card(16f, 20f)
    themeCard.addView(ui.tv("配色", 13f, pal.dim))
    themeCard.addView(ui.spacer(10f))
    val tr = ui.row()
    val names = arrayOf("跟随系统", "浅色", "深色")
    for (i in 0..2) {
        val c = ui.chip(names[i], Pref.themeMode == i) {
            Pref.themeMode = i
            reloadTheme()
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.rightMargin = ui.dp(6f)
        tr.addView(c, lp)
    }
    themeCard.addView(tr)
    col.addView(themeCard)
    col.addView(ui.spacer(16f))

    /* 学习节奏 */
    col.addView(sectionTitle("学习节奏"))
    val pace = ui.card(16f, 20f)
    pace.addView(stepper("每天新词", Pref.newLimit, listOf(5, 10, 15, 20, 30, 50)) {
        Pref.newLimit = it; Pref.save(this)
    })
    pace.addView(ui.spacer(14f))
    pace.addView(stepper("每天复习上限", Pref.reviewLimit, listOf(60, 120, 200, 300)) {
        Pref.reviewLimit = it; Pref.save(this)
    })
    pace.addView(ui.spacer(14f))
    pace.addView(stepper("每日目标卡数", Pref.dayGoal, listOf(20, 30, 50, 80, 120)) {
        Pref.dayGoal = it; Pref.save(this)
    })
    col.addView(pace)
    col.addView(ui.spacer(16f))

    /* 朗读 */
    col.addView(sectionTitle("朗读"))
    val voiceCard = ui.card(16f, 20f)
    val vr = ui.row()
    val vt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    vt.addView(ui.tv("答对后自动朗读单词", 14.5f, pal.text))
    vt.addView(ui.tv("用系统语音，不联网", 12f, pal.dim))
    vr.addView(vt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val toggle = ui.tv(if (Pref.voice) "开" else "关", 13f, if (Pref.voice) pal.onAccent else pal.dim, bold = true)
    toggle.gravity = Gravity.CENTER
    toggle.setPadding(ui.dp(16f), ui.dp(7f), ui.dp(16f), ui.dp(7f))
    toggle.background = ui.round(14f, if (Pref.voice) pal.accent else pal.surf2, pal.line)
    toggle.setOnClickListener {
        Pref.voice = !Pref.voice
        Pref.save(this)
        open(4)
    }
    vr.addView(toggle)
    voiceCard.addView(vr)
    col.addView(voiceCard)
    col.addView(ui.spacer(16f))

    /* 数据管理 */
    col.addView(sectionTitle("数据"))
    val manage = ui.card(16f, 20f)
    val backup = File(filesDir, "anchor-backup.anc2")
    manage.addView(ui.tv("进度保存在本机，换设备可手动备份", 12.5f, pal.dim))
    manage.addView(ui.spacer(12f))
    val br = ui.row()
    br.addView(ui.ghost("备份") {
        try {
            backup.writeBytes(NativeCore.exportState())
            toast("已备份到 ${backup.absolutePath}")
        } catch (e: Throwable) {
            toast("备份失败")
        }
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    br.addView(ui.spacer(0f).also { it.layoutParams = LinearLayout.LayoutParams(ui.dp(10f), 1) })
    br.addView(ui.ghost("恢复") {
        if (!backup.exists()) { toast("还没有备份"); return@ghost }
        val r = try { NativeCore.importState(backup.readBytes()) } catch (e: Throwable) { -9 }
        if (r == 0) { Repo.saveState(); toast("已恢复") ; open(4) } else toast("恢复失败($r)")
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    manage.addView(br)
    manage.addView(ui.spacer(10f))
    manage.addView(ui.ghost("清空全部学习记录") {
        Repo.resetAll()
        toast("已清空")
        open(4)
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    col.addView(manage)
    col.addView(ui.spacer(16f))

    /* 关于 */
    col.addView(sectionTitle("关于"))
    val about = ui.card(16f, 20f)
    about.addView(ui.tv("锚点单词 1.0.0", 15f, pal.text, bold = true))
    about.addView(ui.spacer(8f))
    about.addView(
        ui.tv(
            "记忆内核是原创的 ANCHOR v2（四通道锚定模型），用 C 写、跑在本机，不联网、不上传任何数据。\n\n" +
                    "词库 ${Repo.n} 词：小学 811（人教版 PEP）、初中 1767（人教 + 通用）、高中 3403、大学 CET 3161、程序员 228（技术义专用）。\n\n" +
                    "界面只有 Kotlin 和 C 两种语言，没有网页、没有第三方框架。",
            12.5f, pal.dim
        )
    )
    col.addView(about)
    return sv
}

private fun MainActivity.sectionTitle(t: String): View {
    val v = ui.tv(t, 13f, pal.dim, bold = true)
    v.setPadding(ui.dp(4f), 0, 0, ui.dp(8f))
    return v
}

private fun MainActivity.bigNum(v: String, label: String): LinearLayout {
    val b = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    b.addView(ui.tv(v, 19f, pal.text, bold = true))
    b.addView(ui.tv(label, 11f, pal.dim))
    return b
}

private fun MainActivity.stepper(label: String, cur: Int, options: List<Int>, onChange: (Int) -> Unit): LinearLayout {
    val r = ui.row()
    r.addView(ui.tv(label, 14f, pal.text), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val minus = ui.tv("−", 18f, pal.dim, bold = true)
    minus.gravity = Gravity.CENTER
    minus.setPadding(ui.dp(12f), ui.dp(2f), ui.dp(12f), ui.dp(2f))
    minus.setOnClickListener {
        val i = options.indexOf(cur).let { if (it <= 0) 0 else it - 1 }
        onChange(options[i])
        open(4)
    }
    r.addView(minus)
    val valTv = ui.tv("$cur", 15f, pal.text, bold = true)
    valTv.gravity = Gravity.CENTER
    valTv.width = ui.dp(48f)
    r.addView(valTv)
    val plus = ui.tv("+", 18f, pal.dim, bold = true)
    plus.gravity = Gravity.CENTER
    plus.setPadding(ui.dp(12f), ui.dp(2f), ui.dp(12f), ui.dp(2f))
    plus.setOnClickListener {
        val i = options.indexOf(cur).let { if (it < 0 || it >= options.size - 1) options.size - 1 else it + 1 }
        onChange(options[i])
        open(4)
    }
    r.addView(plus)
    return r
}