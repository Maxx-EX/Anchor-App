package com.maxx.anchor

import org.json.JSONObject

/**
 * 词包载荷的 JSON 版本。
 *
 * 容器还是 ANPK（C 侧解密、校验 CRC），但里面的明文从 TSV 换成了
 * 一份能直接读的 JSON，字段见 docs/PACK_FORMAT.md：
 *
 *   { "format":"anchor/pack", "schema":1, "id":"phr", "lang":"en",
 *     "title":"短语动词", "version":3, "count":164,
 *     "words":[ {"w":"account for","ph":"","pos":"","m":"解释；占（比例）",
 *                "e":"...","ec":"...","p":"..."} ] }
 *
 * 拿到之后转回 9 列 TSV 交给 C，解析只有一趟，和以前一样快。
 * 老包（明文是 TSV）不受影响，load 里按首字符分流。
 */
object PackJson {
    private const val COLS = 9

    fun looksLikeJson(text: String): Boolean {
        var i = 0
        while (i < text.length && text[i].isWhitespace()) i++
        return i < text.length && text[i] == '{'
    }

    /** 解析失败返回空串，调用方按“没词”处理，不会崩 */
    fun toTsv(text: String): String {
        val root = try {
            JSONObject(text)
        } catch (t: Throwable) {
            return ""
        }
        val id = root.optString("id", root.optString("level", "u"))
        val arr = root.optJSONArray("words") ?: return ""
        val sb = StringBuilder(text.length)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val w = cell(o.optString("w"))
            if (w.isEmpty()) continue
            sb.append(cell(id)).append('\t')
                .append(w).append('\t')
                .append(cell(o.optString("ph"))).append('\t')
                .append(cell(o.optString("pos"))).append('\t')
                .append(cell(o.optString("m"))).append('\t')
                .append(cell(o.optString("e"))).append('\t')
                .append(cell(o.optString("ec"))).append('\t')
                .append(cell(o.optString("p"))).append('\t')
                .append(cell(o.optString("x"))).append('\n')
        }
        return sb.toString()
    }

    /** 词条数：优先信 count，没有就数数组 */
    fun count(text: String, fallback: Int): Int {
        return try {
            val root = JSONObject(text)
            val n = root.optInt("count", -1)
            if (n >= 0) n else root.optJSONArray("words")?.length() ?: fallback
        } catch (t: Throwable) {
            fallback
        }
    }

    /** 一列里不能有制表符和换行，否则会把行拆歪 */
    private fun cell(s: String): String {
        if (s.isEmpty()) return s
        // 除了真换行，还要挡 ECDICT 里那种字面量 "\n"（两个字符）
        var v = s.replace("\\n", "；")
        if (v.indexOf('\t') >= 0) v = v.replace('\t', ' ')
        if (v.indexOf('\n') >= 0) v = v.replace('\n', '；')
        if (v.indexOf('\r') >= 0) v = v.replace('\r', ' ')
        return v
    }
}