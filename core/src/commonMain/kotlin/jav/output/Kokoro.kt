package jav.output

/**
 * The Kokoro model folder (kokoro-int8-multi-lang-v1_0, English parts): model.int8.onnx, voices.bin, tokens.txt,
 * espeak-ng-data (pronounces words the lexicon doesn't have: names, "opened", numbers), lexicon-us-en.txt /
 * lexicon-gb-en.txt (British voices read the British one).
 */
class KokoroFiles(val dir: String) {
    val model get() = "$dir/model.int8.onnx"
    val voices get() = "$dir/voices.bin"
    val tokens get() = "$dir/tokens.txt"
    val espeak get() = "$dir/espeak-ng-data"
    fun lexicon(british: Boolean) = "$dir/lexicon-${if (british) "gb" else "us"}-en.txt"
    fun lang(british: Boolean) = if (british) "en" else "en-us"   // espeak-ng: "en" is British English
    companion object {
        /** What has to be there; [missing] lists what isn't. */
        val needed = listOf("model.int8.onnx", "voices.bin", "tokens.txt", "espeak-ng-data", "lexicon-us-en.txt", "lexicon-gb-en.txt")
    }
}

/**
 * Kokoro through sherpa-onnx, one engine at a time: switching between an American and a British voice reloads it
 * with the other lexicon (~0.6 s). [open] builds a platform engine; [generate] runs it.
 */
abstract class KokoroTts<E : Any>(protected val files: KokoroFiles, protected val threads: Int) : Tts {
    private var engine: E? = null
    private var british: Boolean? = null
    override val ready get() = true
    override val name get() = "Kokoro 82M (int8)"
    override val sampleRate = 24_000

    protected abstract fun open(british: Boolean): E
    protected abstract fun generate(e: E, text: String, speaker: Int, speed: Float, onAudio: (FloatArray) -> Boolean)
    protected abstract fun free(e: E)

    @Synchronized
    private fun engineFor(v: Voice): E {
        engine?.takeIf { british == v.british }?.let { return it }
        engine?.let(::free)
        return open(v.british).also { engine = it; british = v.british }
    }

    /** Loads the engine now (startup), so the first answer doesn't wait. */
    fun warm(voice: Voice) { engineFor(voice) }

    @Synchronized
    override fun speak(text: String, voice: Voice, speed: Float, onAudio: (FloatArray) -> Boolean) =
        generate(engineFor(voice), text, voice.speaker, speed, onAudio)

    @Synchronized
    override fun close() { engine?.let(::free); engine = null }
}
