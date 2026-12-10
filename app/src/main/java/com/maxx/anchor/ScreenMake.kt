package com.maxx.anchor

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 手机上的词包打包器：界面 Kotlin，加密 C。
 *
 * 流程：抄词 → 拼成 anchor/pack 的 JSON → NativeCore.sealPack() 出 ANPK v2
 * → Repo.installPack() 直接装成新阶段，或写到外部目录当一个 .anp 文件发出去。
 * 和 tools/build.py 打出来的包是同一种东西，电脑上能解，别人的 App 也能装。
 */
object ScreenMake {
    private val langCode = mapOf("en" to 1, "ja" to 2, "zh" to 3)

    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        col.addView(ui.ghost("← 返回") { a.open(4) }, LinearLayout.LayoutParams(ui.dp(92f), ui.dp(36f)))
        col.addView(ui.space(12f))
        col.addView(ui.tv("做一个词包", 22f, pal.text, bold = true))
        col.addView(ui.space(4f))
        col.addView(ui.label("PACK MAKER · KOTLIN + C", pal.accent))
        col.addView(ui.space(8f))
        col.addView(ui.tv(
            "写多少装多少，直接进「阶段」。生成的是 ANPK v2 容器，里面是 JSON，和远程包同一个格式。",
            12f, pal.dim
        ))
        col.addView(ui.space(14f))

        val meta = ui.card(18f)
        val title = field(a, meta, "名字", "我的短语", null)
        val id = field(a, meta, "阶段 id", "mine", "小写字母+数字，装好后就是阶段名")
        val ver = field(a, meta, "版本", "1", "远程更新靠它比较，改了内容就把数字加一")
        col.addView(meta)
        col.addView(ui.space(12f))

        val body = ui.card(18f)
        body.addView(ui.label("WORDS · 每行一条", pal.accent2))
        body.addView(ui.space(8f))
        body.addView(ui.tv("词 | 释义 | 例句 | 例句中文 | 搭配　（后三列能省，竖线或 Tab 都认）", 11f, pal.dim))
        body.addView(ui.space(8f))
        val words = EditText(a)
        words.hint = "pull off | 办成 | They pulled it off. | 他们真办成了。\n雑魚 | 杂鱼；小喽啰"
        words.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        words.setTextColor(pal.text)
        words.setHintTextColor(pal.alpha(pal.dim, 0.75f))
        words.gravity = Gravity.TOP or Gravity.START
        words.minLines = 6
        words.setPadding(ui.dp(12f), ui.dp(12f), ui.dp(12f), ui.dp(12f))
        words.background = ui.round(12f, pal.surf2, pal.line)
        words.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        body.addView(words, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(190f)))
        body.addView(ui.space(8f))
        val count = ui.tv("0 条", 11.5f, pal.dim, mono = true)
        body.addView(count)
        col.addView(body)

        val status = ui.tv("", 11.5f, pal.dim)
        col.addView(ui.space(12f))
        col.addView(ui.primary("生成并装到本机") {
            val parsed = parse(words.text.toString())
            if (parsed.isEmpty()) {
                status.text = "先抄两条词进来吧 (・_・;)"
                return@primary
            }
            val pid = safeId(id.text.toString(), parsed.size)
            val payload = payload(title.text.toString(), pid, ver.text.toString(), parsed)
            val blob = seal(payload)
            if (blob == null) {
                status.text = "加密没成功，词条是不是太长了"
                return@primary
            }
            val ok = Repo.installPack(pid, title.text.toString().ifBlank { pid }, blob)
            status.text = if (ok) "装好了，已切到「${title.text.ifBlank { pid }}」 ${Kao.pick(Kao.right)}" else "装不上，检查一下 id"
            if (ok) {
                Repo.onlyIds = null
                Repo.setStage(pid)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(46f)))
        col.addView(ui.space(8f))

        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(ui.ghost("导出 .anp") {
            val parsed = parse(words.text.toString())
            if (parsed.isEmpty()) {
                status.text = "空包不导"
                return@ghost
            }
            val pid = safeId(id.text.toString(), parsed.size)
            val blob = seal(payload(title.text.toString(), pid, ver.text.toString(), parsed)) ?: return@ghost
            try {
                val dir = File(a.getExternalFilesDir(null), "packs")
                if (!dir.isDirectory) dir.mkdirs()
                File(dir, "$pid.anp").writeBytes(blob)
                File(dir, "$pid.json").writeText(
                    payload(title.text.toString(), pid, ver.text.toString(), parsed), Charsets.UTF_8)
                status.text = "导出到 ${dir.absolutePath}/$pid.anp（${blob.size / 1024} KB）"
            } catch (t: Throwable) {
                status.text = "写文件失败：" + t.javaClass.simpleName
            }
        }, LinearLayout.LayoutParams(0, ui.dp(42f), 1f))
        val gap = View(a)
        row.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
        row.addView(ui.ghost("复制 JSON") {
            val parsed = parse(words.text.toString())
            if (parsed.isEmpty()) return@ghost
            val pid = safeId(id.text.toString(), parsed.size)
            val txt = payload(title.text.toString(), pid, ver.text.toString(), parsed)
            val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                    as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("anchor pack", txt))
            status.text = "JSON 复制好了，可以直接贴到仓库 packs/json/ 下"
        }, LinearLayout.LayoutParams(0, ui.dp(42f), 1f))
        col.addView(row)
        col.addView(ui.space(8f))
        col.addView(status)

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a1: Int, a2: Int, a3: Int) {}
            override fun onTextChanged(s: CharSequence?, a1: Int, a2: Int, a3: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val n = parse(s?.toString() ?: "").size
                count.text = "$n 条 · ${if (n == 0) "空" else "可以打"}   ${Repo.mode().nativeName}"
            }
        }
        words.addTextChangedListener(watcher)

        col.addView(ui.space(14f))
        val note = ui.card(16f)
        note.addView(ui.label("说明", pal.warn))
        note.addView(ui.space(6f))
        note.addView(ui.tv(
            "打包的语言跟随当前模式（${Repo.mode().nativeName}）。导出的 .anp 丢到任意 https 直链，" +
                    "别人在「自定义地址」里填上就能装；放仓库 packs/ 并登记 manifest 也能远程更新。",
            12f, pal.dim
        ))
        col.addView(note)
        return sv
    }

    private fun field(a: MainActivity, box: LinearLayout, label: String, hint: String, tip: String?): EditText {
        val ui = a.ui
        val pal = a.pal
        box.addView(ui.label(label, pal.dim))
        box.addView(ui.space(5f))
        val e = EditText(a)
        e.hint = hint
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        e.setTextColor(pal.text)
        e.setHintTextColor(pal.alpha(pal.dim, 0.7f))
        e.setSingleLine(true)
        e.setPadding(ui.dp(12f), ui.dp(10f), ui.dp(12f), ui.dp(10f))
        e.background = ui.round(12f, pal.surf2, pal.line)
        box.addView(e, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (tip != null) {
            box.addView(ui.space(4f))
            box.addView(ui.tv(tip, 10.5f, pal.dim))
        }
        box.addView(ui.space(10f))
        return e
    }

    /** 一行一条：词 | 释义 | 例句 | 例句中文 | 搭配；Tab 也认 */
    private fun parse(text: String): List<Array<String>> {
        val out = ArrayList<Array<String>>()
        for (raw in text.split("\n")) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val f = if (line.contains("\t")) line.split("\t") else line.split("|")
            val w = f.getOrNull(0)?.trim() ?: ""
            if (w.isEmpty()) continue
            out.add(arrayOf(
                w,
                f.getOrNull(1)?.trim() ?: "",
                f.getOrNull(2)?.trim() ?: "",
                f.getOrNull(3)?.trim() ?: "",
                f.getOrNull(4)?.trim() ?: ""
            ))
        }
        return out
    }

    private fun payload(title: String, idRaw: String, verRaw: String, rows: List<Array<String>>): String {
        val pid = safeId(idRaw, rows.size)
        val root = JSONObject()
        root.put("format", "anchor/pack")
        root.put("schema", 1)
        root.put("id", pid)
        root.put("lang", Repo.langId)
        root.put("title", title.ifBlank { pid })
        root.put("note", "本机打包 · ${rows.size} 条")
        root.put("version", verRaw.toIntOrNull() ?: 1)
        root.put("updated", Repo.todayKey())
        root.put("count", rows.size)
        val arr = JSONArray()
        for (r in rows) {
            val o = JSONObject()
            o.put("w", r[0])
            if (r[1].isNotEmpty()) o.put("m", r[1])
            if (r[2].isNotEmpty()) o.put("e", r[2])
            if (r[3].isNotEmpty()) o.put("ec", r[3])
            if (r[4].isNotEmpty()) o.put("p", r[4])
            arr.put(o)
        }
        root.put("words", arr)
        return root.toString(2)
    }

    private fun seal(json: String): ByteArray? {
        val lang = langCode[Repo.langId] ?: 1
        val ver = try {
            org.json.JSONObject(json).optInt("version", 1)
        } catch (t: Throwable) {
            1
        }
        return try {
            NativeCore.sealPack(json.toByteArray(Charsets.UTF_8), lang, 1, ver)
        } catch (t: Throwable) {
            null
        }
    }

    /** 阶段 id 只能是 [a-z0-9_]，短一点，别和内置的 p/j/h/u/i/g/x/c 撞 */
    fun safeId(raw: String, n: Int): String {
        val s = raw.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }
        val base = s.ifEmpty { "u" + Math.abs((System.currentTimeMillis() % 100000)).toString() }
        return base.take(10)
    }
}