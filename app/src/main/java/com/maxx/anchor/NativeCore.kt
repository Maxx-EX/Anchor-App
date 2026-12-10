package com.maxx.anchor

/**
 * ANCHOR v2 算力内核的 Kotlin 门面。
 * 所有记忆计算（稳定度、四通道、组队、持久化）都在 C 里，这里只做转接。
 */
object NativeCore {
    init { System.loadLibrary("anchor") }

    external fun loadData(tsv: ByteArray): Int
    external fun count(): Int
    external fun field(idx: Int, f: Int): String
    external fun mastery(idx: Int): Float
    external fun seen(idx: Int): Int
    external fun retention(idx: Int, now: Long): Float
    external fun pickChannel(idx: Int, seed: Int): Int

    @JvmStatic
    external fun settle(idx: Int, ch: Int, score: Float, elapsed: Int, hint: Int, load: Float, now: Long)

    external fun buildQueue(newLimit: Int, reviewLimit: Int, ratio: Int, now: Long): IntArray
    external fun load(now: Long): Float
    external fun exportState(): ByteArray
    external fun importState(data: ByteArray): Int
    external fun resetAll()
    external fun stats(level: Int, now: Long): IntArray

    const val F_LEVEL = 0
    const val F_WORD = 1
    const val F_PHON = 2
    const val F_POS = 3
    const val F_MEAN = 4
    const val F_EX = 5
    const val F_EXCN = 6
}