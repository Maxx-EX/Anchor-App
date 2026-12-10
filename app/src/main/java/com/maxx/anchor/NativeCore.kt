package com.maxx.anchor

/**
 * C 内核门面。记忆状态、稳定度、组队全在 anchor.c 里算，
 * Kotlin 这边只做索引、界面和网络。
 */
object NativeCore {
    init { System.loadLibrary("anchor") }

    const val F_LEVEL = 0
    const val F_WORD = 1
    const val F_PHON = 2
    const val F_POS = 3
    const val F_MEAN = 4
    const val F_EX = 5
    const val F_EXCN = 6
    const val F_PHRASE = 7
    const val F_EXTRA = 8

    /** 四通道：认 / 忆 / 拼 / 用 */
    const val CH_RECOG = 0
    const val CH_RECALL = 1
    const val CH_SPELL = 2
    const val CH_USE = 3

    external fun loadData(tsv: ByteArray): Int

    /** 分段装载：底库 + 若干词包，C 侧边解密边拼接，只解析一次 */
    external fun beginPack()
    external fun addPack(blob: ByteArray, tag: String?): Int
    external fun endPack(): Int

    /** 只读 ANPK 头：{格式版本, 内容版本, 语言, 类型, 明文长度, crc} */
    external fun packInfo(blob: ByteArray): IntArray?

    /** ANPK 容器解密；返回 null 表示不是容器或校验失败 */
    external fun decryptBytes(blob: ByteArray): ByteArray?

    /** 自己打包：明文 → ANPK 容器（lang 1=en 2=ja 3=zh，kind 1=词包） */
    external fun sealPack(plain: ByteArray, lang: Int, kind: Int, version: Int): ByteArray?
    external fun count(): Int

    /** 一次拿到 (level, word, meaning) 三列，格式见 anchor.c */
    external fun indexBlob(): ByteArray
    external fun field(idx: Int, f: Int): String
    external fun mastery(idx: Int): Float
    external fun seen(idx: Int): Int
    external fun retention(idx: Int, now: Long): Float
    external fun load(now: Long): Float
    external fun pickChannel(idx: Int, seed: Int): Int

    @JvmStatic
    external fun settle(idx: Int, ch: Int, score: Float, elapsed: Int, hint: Int, load: Float, now: Long)

    external fun buildQueue(newLimit: Int, reviewLimit: Int, ratio: Int, now: Long): IntArray
    external fun setFilter(ids: IntArray?): Int
    external fun exportState(): ByteArray
    external fun importState(data: ByteArray): Int
    external fun importLegacyState(data: ByteArray, map: ByteArray): Int
    external fun resetAll()
    external fun stats(level: Int, now: Long): IntArray
}