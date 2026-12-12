package com.maxx.anchor

import java.util.concurrent.atomic.AtomicInteger

/**
 * 一键预热：把要用的东西提前搬到内存/缓存里，
 * 之后点朗读就不会再冒合成音，也不用等网络。
 *   ① 解开语音数据、把 espeak 引擎点着
 *   ② 当前阶段的随包真人读音全拷进缓存（第一次播不用再解压）
 *   ③ 包里没有的词，趁现在把真人录音抓下来
 */
object Warm {

    @Volatile var running = false
        private set
    @Volatile var label = ""
        private set
    @Volatile var pct = 0
        private set

    fun start(a: MainActivity, onUpdate: () -> Unit, onDone: (String) -> Unit) {
        if (running) return
        running = true
        pct = 0
        label = "准备引擎…"
        Thread {
            var human = 0
            var fetched = 0
            var total = 0
            try {
                a.runOnUiThread { onUpdate() }

                /* ① 引擎 */
                OfflineTts.warm(a)
                var waited = 0
                while (!OfflineTts.available(a) && waited < 60) {
                    Thread.sleep(100)
                    waited++
                }
                pct = 8
                label = "引擎就绪"
                a.runOnUiThread { onUpdate() }

                val pool = Repo.stageFilter()
                total = minOf(pool.size, 1500)
                if (total <= 0) {
                    pct = 100
                    label = "没有可预热的词"
                    a.runOnUiThread { onUpdate() }
                    return@Thread
                }
                VoicePack.warm(a)

                /* ② 随包真人：拷进缓存 */
                val needOnline = ArrayList<String>(total)
                for (k in 0 until total) {
                    val idx = pool[k]
                    val w = Repo.word[idx]
                    if (VoicePack.file(a, Repo.langId, w) != null) {
                        human++
                    } else {
                        needOnline.add(w)
                    }
                    if (k % 8 == 0) {
                        pct = 8 + (k * 62 / total)
                        label = "真人读音 $human / ${k + 1}"
                        a.runOnUiThread { onUpdate() }
                    }
                }
                pct = 72
                label = "包里没有的，联网补 ${needOnline.size} 个"
                a.runOnUiThread { onUpdate() }

                /* ③ 没覆盖的词，联网补；限 150 个，别把人流量吃干净 */
                val limit = minOf(needOnline.size, 300)
                if (limit > 0) {
                    val cur = AtomicInteger(0)
                    val threads = ArrayList<Thread>()
                    val per = 4
                    val chunk = (limit + per - 1) / per
                    for (t in 0 until per) {
                        val from = t * chunk
                        val to = minOf(limit, from + chunk)
                        if (from >= to) continue
                        val th = Thread {
                            for (k in from until to) {
                                val w = needOnline[k]
                                try {
                                    Speech.prefetchNow(a, w)
                                } catch (_: Throwable) {
                                }
                                val done = cur.incrementAndGet()
                                if (done % 5 == 0) {
                                    pct = 72 + done * 27 / limit
                                    label = "联网补录音 $done / $limit"
                                    a.runOnUiThread { onUpdate() }
                                }
                            }
                        }
                        threads.add(th)
                        th.start()
                    }
                    for (th in threads) th.join()
                    fetched = limit
                }
            } catch (_: Throwable) {
            } finally {
                running = false
                pct = 100
                label = "完成"
                a.runOnUiThread {
                    onUpdate()
                    onDone("预热完成 · 随包真人 $human 句" + if (fetched > 0) "，联网补 $fetched 句" else "")
                }
            }
        }.start()
    }
}