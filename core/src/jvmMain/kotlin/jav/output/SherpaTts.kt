package jav.output

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File

/** Kokoro on the PC (sherpa-onnx's Java API; its native libraries come from the native-lib jar on the classpath). */
class SherpaTts(files: KokoroFiles, threads: Int = 4) : KokoroTts<OfflineTts>(files, threads) {
    override fun open(british: Boolean): OfflineTts {
        val k = OfflineTtsKokoroModelConfig.Builder().setModel(files.model).setVoices(files.voices).setTokens(files.tokens)
            .setDataDir(files.espeak).setLexicon(files.lexicon(british)).setLang(files.lang(british)).build()
        val m = OfflineTtsModelConfig.Builder().setKokoro(k).setNumThreads(threads).build()
        return OfflineTts(OfflineTtsConfig.Builder().setModel(m).setMaxNumSentences(1).build())
    }

    override fun generate(e: OfflineTts, text: String, speaker: Int, speed: Float, onAudio: (FloatArray) -> Boolean) {
        e.generateWithCallback(text, speaker, speed, com.k2fsa.sherpa.onnx.OfflineTtsCallback { pcm -> if (onAudio(pcm)) 1 else 0 })
    }

    override fun free(e: OfflineTts) = e.release()

    companion object {
        /** A [Tts] for the folder, or a [MissingTts] saying what's missing. */
        fun open(dir: File, threads: Int = 4, log: (String) -> Unit = {}): Tts {
            val missing = KokoroFiles.needed.filter { !File(dir, it).exists() }
            if (missing.isNotEmpty()) return MissingTts("missing in $dir: ${missing.joinToString()} (scripts/fetch.sh)")
            return runCatching { SherpaTts(KokoroFiles(dir.absolutePath), threads) }.getOrElse { MissingTts(it.message ?: "sherpa-onnx failed") }
                .also { log("voice: ${it.name}") }
        }
    }
}
