package jav.output

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/** Kokoro on Android (the sherpa-onnx AAR's Kotlin API; files in app storage, not assets). */
class SherpaTts(files: KokoroFiles, threads: Int = 4) : KokoroTts<OfflineTts>(files, threads) {
    override fun open(british: Boolean): OfflineTts {
        val k = OfflineTtsKokoroModelConfig(model = files.model, voices = files.voices, tokens = files.tokens, dataDir = files.espeak,
            lexicon = files.lexicon(british), lang = files.lang(british))
        return OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(kokoro = k, numThreads = threads), maxNumSentences = 1))
    }

    override fun generate(e: OfflineTts, text: String, speaker: Int, speed: Float, onAudio: (FloatArray) -> Boolean) {
        // sherpa's JNI calls `Integer invoke(float[])` on the callback: a lambda only has invoke(Object), so a typed object.
        e.generateWithCallback(text, speaker, speed, object : (FloatArray) -> Int {
            override fun invoke(pcm: FloatArray): Int = if (onAudio(pcm)) 1 else 0
        })
    }

    override fun free(e: OfflineTts) = e.release()

    companion object {
        fun open(dir: File, threads: Int = 4, log: (String) -> Unit = {}): Tts {
            val missing = KokoroFiles.needed.filter { !File(dir, it).exists() }
            if (missing.isNotEmpty()) return MissingTts("missing in $dir: ${missing.joinToString()}")
            return runCatching { SherpaTts(KokoroFiles(dir.absolutePath), threads) }.getOrElse { MissingTts(it.message ?: "sherpa-onnx failed") }
                .also { log("voice: ${it.name}") }
        }
    }
}
