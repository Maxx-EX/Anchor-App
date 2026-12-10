package com.maxx.anchor

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/** 词包管理：从 GitHub 上拉扩展词表，装好就多一个阶段可选。 */
object ScreenPacks {
    fun view(a: MainActivity): View {
        val ui = a.ui
        val pal = a.pal
        val (sv, col) = a.page()

        val back = ui.ghost("← 返回") { a.open(4) }
        col.addView(back, LinearLayout.LayoutParams(ui.dp(92f), ui.dp(36f)))
        col.addView(ui.space(12f))
        col.addView(ui.tv("拓展词包", 22f, pal.text, bold = true))
        col.addView(ui.space(4f))
        col.addView(ui.label("REMOTE · ${Repo.mode().nativeName}", pal.accent))
        col.addView(ui.space(8f))
        col.addView(ui.tv("装好之后会多出一个阶段，能单独练，也能和底库混着排。", 12.5f, pal.dim))
        col.addView(ui.space(12f))

        col.addView(ui.card(18f).apply {
            addView(ui.tv("自己做一包", 15f, pal.text, bold = true))
            addView(ui.space(4f))
            addView(ui.tv("手机上直接抄词，C 里加密成 .anp，装成新阶段或导出给别人。", 12f, pal.dim))
            addView(ui.space(10f))
        }.apply {
            setOnClickListener { a.showSub(ScreenMake.view(a)) { a.open(4) } }
        })
        col.addView(ui.space(12f))

        /* 格式卡：词包里面到底长什么样，摆一份真的在这儿 */
        val fmt = ui.card(18f)
        val fmtTop = LinearLayout(a)
        fmtTop.orientation = LinearLayout.HORIZONTAL
        fmtTop.gravity = Gravity.CENTER_VERTICAL
        fmtTop.addView(ui.label("PACK FORMAT", pal.accent),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fmtTop.addView(ui.pill("ANPK v2 + JSON", pal.accent2))
        fmt.addView(fmtTop)
        fmt.addView(ui.space(8f))
        fmt.addView(ui.tv("64 字节头（版本 / CRC / salt / nonce）+ ChaCha20 密文。解开不是乱码，是一份缩进两格的 JSON：一条词一个对象，w 词、m 释义、e 例句、ec 例句中文、p 搭配。", 12f, pal.dim))
        fmt.addView(ui.space(10f))
        fmt.addView(ui.ghost("看一份解出来的包") { showJson(a) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(38f)))
        col.addView(fmt)
        col.addView(ui.space(12f))

        val syncRow = LinearLayout(a)
        syncRow.orientation = LinearLayout.HORIZONTAL
        syncRow.gravity = Gravity.CENTER_VERTICAL
        val syncState = ui.tv(
            if (PackCatalog.checkedAt > 0)
                "清单 v${PackCatalog.appVersion} · schema ${PackCatalog.schema}"
            else "清单未同步 · 显示内置列表 · schema ${PackCatalog.schema}",
            11.5f, pal.dim
        )
        syncRow.addView(syncState, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        syncRow.addView(ui.ghost("检查更新") {
            syncState.text = "正在连…"
            PackCatalog.refresh { ok ->
                a.runOnUiThread {
                    syncState.text = if (ok) "清单已同步 · 版本号取自 manifest" else "没连上，继续用内置列表"
                    if (ok) a.open(4)
                }
            }
        }, LinearLayout.LayoutParams(ui.dp(96f), ui.dp(34f)))
        col.addView(syncRow)
        col.addView(ui.space(12f))

        if (PackCatalog.checkedAt == 0L) {
            PackCatalog.refresh { }
        }

        for (p in PackCatalog.forLang(Repo.langId)) {
            col.addView(offerCard(a, p))
            col.addView(ui.space(10f))
        }

        col.addView(ui.section("自定义地址"))
        val c = ui.card(18f)
        c.addView(ui.tv("手里有别人做的词表？给个直链就能装，.anp 容器或裸 .tsv 都认。", 12f, pal.dim))
        c.addView(ui.space(10f))
        val url = EditText(a)
        url.hint = "https://…/my-words.anp"
        url.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f)
        url.setTextColor(pal.text)
        url.setSingleLine(true)
        url.inputType = InputType.TYPE_TEXT_VARIATION_URI
        url.setPadding(ui.dp(12f), ui.dp(10f), ui.dp(12f), ui.dp(10f))
        url.background = ui.round(12f, pal.surf2, pal.line)
        c.addView(url, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c.addView(ui.space(10f))
        val status = ui.tv("", 11.5f, pal.dim)
        c.addView(ui.primary("下载并安装") {
            val u = url.text.toString().trim()
            if (!u.startsWith("http")) {
                status.text = "地址得是 http(s) 开头"
                return@primary
            }
            status.text = "正在拉取…"
            Remote.fetch(u) { bytes, err ->
                a.runOnUiThread {
                    if (bytes == null) {
                        status.text = err ?: "失败了"
                        return@runOnUiThread
                    }
                    val id = "u" + Math.abs(u.hashCode()).toString().takeLast(5)
                    val ok = Repo.installPack(id, "自定义 ${id.uppercase()}", bytes)
                    status.text = if (ok) "装好了，已经切到这个阶段 (๑•̀ㅂ•́)و✧" else "写文件失败"
                    if (ok) {
                        a.toast("装好：$id")
                        a.open(4)
                    }
                }
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(44f)))
        c.addView(status)
        col.addView(c)

        col.addView(ui.space(14f))
        val note = ui.card(16f)
        note.addView(ui.label("注意", pal.warn))
        note.addView(ui.space(6f))
        note.addView(ui.tv("词包只是词，进度还是按你答过的题算。删掉词包不会清掉底库的进度。", 12f, pal.dim))
        col.addView(note)
        return sv
    }

    private fun offerCard(a: MainActivity, p: PackOffer): View {
        val ui = a.ui
        val pal = a.pal
        val installed = Repo.packs.containsKey(p.id)
        val local = Repo.packVer[p.id] ?: 0
        val newer = installed && p.version > local
        val box = ui.card(18f)
        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ui.tv(p.title, 15.5f, pal.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(ui.pill(
            when {
                newer -> "可更新 v" + p.version
                installed -> "已装 v" + local
                else -> "未装"
            },
            if (installed && !newer) pal.accent else if (newer) pal.pink else pal.dim
        ))
        box.addView(top)
        box.addView(ui.space(6f))
        box.addView(ui.tv(p.note, 12f, pal.dim))
        box.addView(ui.space(4f))
        box.addView(ui.tv(
            "远程 v${p.version} · ${p.words} 条" + if (p.size > 0) " · ${p.size / 1024} KB" else "",
            11f, pal.dim
        ))
        box.addView(ui.space(12f))

        val status = ui.tv("", 11.5f, pal.dim)
        if (installed) {
            val row = LinearLayout(a)
            row.orientation = LinearLayout.HORIZONTAL
            row.addView(ui.ghost("切到这个阶段") {
                Repo.setStage(p.id)
                a.open(0)
            }, LinearLayout.LayoutParams(0, ui.dp(38f), 1.4f))
            val gap = View(a)
            row.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
            row.addView(ui.ghost("删除") {
                Repo.removePack(p.id)
                a.open(4)
            }, LinearLayout.LayoutParams(0, ui.dp(38f), 1f))
            box.addView(row)
            if (newer) {
                box.addView(ui.space(8f))
                box.addView(ui.primary("更新到 v" + p.version) {
                    status.text = "正在拉取…"
                    Remote.fetch(p.url) { bytes, err ->
                        a.runOnUiThread {
                            if (bytes == null) {
                                status.text = err ?: "失败了"
                                return@runOnUiThread
                            }
                            val ok = Repo.installPack(p.id, p.title, bytes)
                            status.text = if (ok) "更新完了，进度还在 (•̀ᴗ•́)و" else "写文件失败"
                            if (ok) a.open(4)
                        }
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(42f)))
            }
        } else {
            box.addView(ui.primary("下载") {
                status.text = "正在拉取…"
                Remote.fetch(p.url) { bytes, err ->
                    a.runOnUiThread {
                        if (bytes == null) {
                            status.text = err ?: "失败了"
                            return@runOnUiThread
                        }
                        val ok = Repo.installPack(p.id, p.title, bytes)
                        status.text = if (ok) "装好了 (๑•̀ㅂ•́)و✧" else "写文件失败"
                        if (ok) {
                            a.open(0)
                        }
                    }
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(42f)))
        }
        box.addView(status)
        return box
    }

    /** 把 assets/pack_sample.json 摊开给人看：真格式，只是截了 4 条 */
    private fun showJson(a: MainActivity) {
        val ui = a.ui
        val pal = a.pal
        val text = try {
            String(a.assets.open("pack_sample.json").readBytes(), Charsets.UTF_8)
        } catch (t: Throwable) {
            "{}"
        }
        val d = Dialog(a)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val wrap = LinearLayout(a)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.background = ui.round(20f, pal.surf, pal.line)
        wrap.setPadding(ui.dp(16f), ui.dp(14f), ui.dp(16f), ui.dp(14f))

        val top = LinearLayout(a)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(ui.tv("packs/phrasal.json", 14f, pal.text, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(ui.label("DECRYPTED", pal.accent))
        wrap.addView(top)
        wrap.addView(ui.space(8f))

        val sv = ScrollView(a)
        val body = ui.tv(text, 9.8f, pal.dim, mono = true)
        body.setPadding(ui.dp(10f), ui.dp(10f), ui.dp(10f), ui.dp(10f))
        body.background = ui.round(12f, pal.surf2, pal.line)
        sv.addView(body, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wrap.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(330f)))
        wrap.addView(ui.space(10f))

        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(ui.ghost("复制") {
            try {
                val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("anchor pack json", text))
                a.toast("复制好了 (๑•̀ㅂ•́)و✧")
            } catch (_: Throwable) {
            }
        }, LinearLayout.LayoutParams(0, ui.dp(38f), 1f))
        val gap = View(a)
        row.addView(gap, LinearLayout.LayoutParams(ui.dp(8f), 1))
        row.addView(ui.primary("关闭") { d.dismiss() },
            LinearLayout.LayoutParams(0, ui.dp(38f), 1.3f))
        wrap.addView(row)

        d.setContentView(wrap)
        d.window?.setBackgroundDrawableResource(android.R.color.transparent)
        d.window?.setLayout(
            (a.resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        d.show()
    }
}
