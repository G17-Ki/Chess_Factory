package com.yijie.xiangqi.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 程序化音效播放器：首次使用时由 [PcmSynth] 合成 PCM，编码为 WAV 写入 cacheDir/sfx（文件名带合成版本号），
 * 再由低延迟 [SoundPool] 预加载。无任何下载或打包的音频素材。
 */
class SoundEngine(context: Context, private val settings: FeedbackSettings) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val ids = ConcurrentHashMap<Sfx, Int>()
    private val loaded: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status -> if (status == 0) loaded += sampleId }
        scope.launch {
            val dir = File(app.cacheDir, "sfx").apply { mkdirs() }
            dir.listFiles()?.filter { !it.name.startsWith("v${PcmSynth.VERSION}_") }?.forEach { it.delete() }
            for (sfx in Sfx.entries) {
                runCatching {
                    val file = File(dir, cacheFileName(sfx))
                    if (!file.exists() || Wav.parseHeader(file.readBytes().copyOf(Wav.HEADER_SIZE)) == null) {
                        val tmp = File(dir, file.name + ".tmp")
                        tmp.writeBytes(Wav.encode(PcmSynth.render(sfx)))
                        tmp.renameTo(file)
                    }
                    ids[sfx] = pool.load(file.absolutePath, 1)
                }.onFailure { Log.w(TAG, "sfx ${sfx.name} unavailable", it) }
            }
        }
    }

    /** 播放音效；静音、音量为 0 或尚未加载完成时静默跳过。支持微调语速/音高 [rate]（连杀段位攀升反馈）。 */
    fun play(sfx: Sfx, rate: Float = 1f) {
        val gain = settings.gain()
        if (gain <= 0f) return
        val id = ids[sfx] ?: return
        if (id !in loaded) return
        val priority = when (sfx) {
            Sfx.MATE, Sfx.CHECK, Sfx.STRIKE -> 3
            Sfx.CAPTURE, Sfx.ERROR, Sfx.SUCCESS, Sfx.WARNING -> 2
            Sfx.MOVE -> 1
        }
        pool.play(id, gain, gain, priority, 0, rate.coerceIn(0.85f, 1.45f))
    }

    fun release() {
        scope.cancel()
        pool.release()
    }

    companion object {
        private const val TAG = "SoundEngine"
        fun cacheFileName(sfx: Sfx) = "v${PcmSynth.VERSION}_${sfx.fileName}.wav"
    }
}
