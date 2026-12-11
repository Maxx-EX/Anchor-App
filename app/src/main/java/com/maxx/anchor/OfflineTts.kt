package com.maxx.anchor

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 把 espeak-ng 整个塞进 APK 了：合成在本地算，一秒出音，不联网也不会变男声。
 * 音色是规则合成的电子女声 —— 不如在线那条真人，但永远在。
 */
object OfflineTts {

    @Volatile private var ready = false
    @Volatile private var rate = 0
    private var track: AudioTrack? = null
    private var seq = 0

    private external fun nInit(dir: String): Int
    private external fun nVoice(name: String): Int
    private external fun nTune(wpm: Int, pitch: Int)
    private external fun nRate(): Int
    private external fun nSynth(text: String): ByteArray?
    private external fun nShutdown()

    /** 声音数据第一次用时解开到私有目录，之后只比一个版本号 */
    private fun ensureData(ctx: Context): File? {
        val dir = File(ctx.filesDir, "espeak-ng-data")
        val stamp = File(ctx.filesDir, "espeak.stamp")
        val want = "1.53-3lang"
        if (stamp.isFile && stamp.readText().trim() == want && File(dir, "phontab").isFile) return dir
        try {
            dir.deleteRecursively()
            dir.mkdirs()
            ctx.assets.open("espeak.zip").use { raw ->
                ZipInputStream(raw.buffered()).use { zin ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val e = zin.nextEntry ?: break
                        val out = File(dir, e.name)
                        if (e.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()
                            out.outputStream().use { o ->
                                while (true) {
                                    val n = zin.read(buf)
                                    if (n <= 0) break
                                    o.write(buf, 0, n)
                                }
                            }
                        }
                        zin.closeEntry()
                    }
                }
            }
            stamp.writeText(want)
            return dir
        } catch (t: Throwable) {
            return null
        }
    }

    private fun prepare(ctx: Context): Boolean {
        if (ready) return true
        synchronized(this) {
            if (ready) return true
            val dir = try { ensureData(ctx) } catch (t: Throwable) { null } ?: return false
            try {
                System.loadLibrary("anchor")
            } catch (t: Throwable) {
                return false
            }
            val r = try { nInit(dir.absolutePath) } catch (t: Throwable) { -1 }
            if (r <= 0) return false
            rate = r
            ready = true
            tuneVoice()
            return true
        }
    }

    private fun voiceName(): String {
        val base = when (Repo.langId) {
            "ja" -> "ja"
            "zh" -> "cmn"
            else -> "en-us"
        }
        // +f3 是 espeak 的女声变体：基频抬高、共振峰偏前
        return "$base+f3"
    }

    private fun tuneVoice() {
        try {
            nVoice(voiceName())
            val style = Pref.voiceStyle
            // 每种语言自己的节奏：日语的基础音长拖，得给快一点才像说话
            val (base, pitchBase) = when (Repo.langId) {
                "ja" -> 215 to 72
                "zh" -> 180 to 64
                else -> 165 to 64
            }
            val wpm = when (style) {
                0 -> base
                1 -> base + 18
                else -> base - 16
            }
            val pitch = when (style) {
                0 -> pitchBase
                1 -> pitchBase + 8
                else -> pitchBase - 7
            }
            nTune(wpm, pitch)
        } catch (_: Throwable) {
        }
    }

    fun available(ctx: Context): Boolean = prepare(ctx)

    private val lock = Any()

    fun stop() {
        seq++
        synchronized(lock) {
            val t = track ?: return
            track = null
            try { t.pause() } catch (_: Throwable) {}
            try { t.flush() } catch (_: Throwable) {}
            try { t.release() } catch (_: Throwable) {}
        }
    }

    fun speak(ctx: Context, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        if (!prepare(ctx)) return
        // 先掐掉上一句：连着点两下不会叠着播，那样听起来就像卡带
        stop()
        val my = ++seq
        Thread {
            try {
                tuneVoice()
                val pcm = nSynth(body) ?: return@Thread
                if (my != seq) return@Thread
                play(pcm)
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun play(pcm: ByteArray) {
        val sr = if (rate > 0) rate else 22050
        val bytes = pcm.size
        // 同一时刻只留一条音轨，前面那条先收干净
        synchronized(lock) {
            track?.let { old ->
                track = null
                try { old.pause() } catch (_: Throwable) {}
                try { old.flush() } catch (_: Throwable) {}
                try { old.release() } catch (_: Throwable) {}
            }
        }
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            t.write(pcm, 0, bytes)
            t.setVolume(1f)
            t.play()
            synchronized(lock) { track = t }
            // 播完自己收掉，静态模式不释放会一直占着
            val ms = (bytes / 2L) * 1000L / sr
            Thread {
                try {
                    Thread.sleep(ms + 200)
                    synchronized(lock) {
                        if (track === t) {
                            track = null
                            try { t.stop() } catch (_: Throwable) {}
                            try { t.release() } catch (_: Throwable) {}
                        }
                    }
                } catch (_: Throwable) {
                }
            }.start()
        } catch (th: Throwable) {
            try { t.release() } catch (_: Throwable) {}
        }
    }

    /** 预热：启动后空闲时把数据和引擎先备好，第一次点朗读不用等 */
    fun warm(ctx: Context) {
        Thread {
            try { prepare(ctx) } catch (_: Throwable) {}
        }.start()
    }
}