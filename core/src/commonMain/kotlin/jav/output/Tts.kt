package jav.output

/** A speech synthesizer: text → 16-bit-ish float PCM at [sampleRate], delivered in chunks as it's made. */
interface Tts {
    val name: String
    val ready: Boolean
    val sampleRate: Int
    /** Blocking. [onAudio] gets each piece; returning false stops generation. */
    fun speak(text: String, voice: Voice, speed: Float, onAudio: (FloatArray) -> Boolean)
    fun close() {}
}

/** Where the sound goes (JavaSound on the PC, AudioTrack on Android). */
interface AudioSink {
    /** Blocking write (paces playback). */
    fun write(pcm: FloatArray, sampleRate: Int, volume: Float)
    /** Waits until everything written has played. */
    fun drain()
    /** Stops at once and drops what's buffered. */
    fun stop()
    fun close() {}
}

class MissingTts(private val why: String) : Tts {
    override val name = "no voice: $why"
    override val ready = false
    override val sampleRate = 24_000
    override fun speak(text: String, voice: Voice, speed: Float, onAudio: (FloatArray) -> Boolean) = throw IllegalStateException(why)
}

/** What happens to the other sound playing while Jav talks ([OutputConfig.music]); blocking calls, run off the main thread. */
interface MusicControl {
    /** Jav starts talking: lower, mute or pause what else plays. */
    fun begin(mode: String)
    /** Jav is done: back as it was. */
    fun end()
    /** The modes this device can do ("none" is always there). */
    val modes: List<String> get() = listOf("none", "lower", "mute", "pause")
}
