package jav.output.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import jav.output.AudioSink
import jav.output.KokoroTts
import jav.output.MissingTts
import jav.output.OutputConfig
import jav.output.OutputEngine
import jav.output.OutputJson
import jav.output.OutputServer
import jav.output.SherpaTts
import jav.output.Voices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Jav's voice on the phone: one engine per process, its server on 7750. Started by the app's service. */
object OutputHolder {
    private const val TAG = "JavOutput"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _engine = MutableStateFlow<OutputEngine?>(null)
    val engine: StateFlow<OutputEngine?> = _engine
    private var server: OutputServer? = null

    fun configFile(ctx: Context) = File(ctx.filesDir, "output-config.json")
    fun loadConfig(ctx: Context): OutputConfig = runCatching { OutputJson.decodeFromString(OutputConfig.serializer(), configFile(ctx).readText()) }.getOrNull() ?: OutputConfig()
    fun saveConfig(ctx: Context, c: OutputConfig) { configFile(ctx).writeText(OutputJson.encodeToString(OutputConfig.serializer(), c)) }

    @Synchronized
    fun start(ctx: Context) {
        if (_engine.value != null) return
        val app = ctx.applicationContext
        val config = loadConfig(app)
        // The engine exists at once (silent until the model is ready), so the brain can connect right away.
        val e = OutputEngine(config, MissingTts("loading"), AudioTrackSink()) { Log.i(TAG, it) }
        e.music = FocusMusic(app) { Log.i(TAG, it) }
        _engine.value = e
        server = OutputServer(e) { Log.i(TAG, it) }.also { runCatching { it.start(config.listenHost, config.listenPort) }.onFailure { Log.e(TAG, "port ${config.listenPort}: ${it.message}") } }
        scope.launch {
            val dir = copyModel(app)
            val tts = SherpaTts.open(dir, if (config.threads > 0) config.threads else 4) { Log.i(TAG, it) }
            runCatching { (tts as? KokoroTts<*>)?.warm(Voices.byId(config.voice)) }.onFailure { Log.e(TAG, "voice failed: ${it.message}") }
            e.tts = tts
            Log.i(TAG, "voice ready: ${tts.name}")
        }
    }

    /** The model from the APK's assets into app storage, once per APK (C reads files by path). */
    private fun copyModel(app: Context): File {
        val dir = File(app.filesDir, "kokoro")
        val stamp = File(dir, ".apk-${app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime}")
        if (stamp.isFile) return dir
        dir.deleteRecursively(); dir.mkdirs()
        fun copy(asset: String, to: File) {
            val list = app.assets.list(asset).orEmpty()
            if (list.isEmpty()) { to.parentFile?.mkdirs(); app.assets.open(asset).use { i -> to.outputStream().use { i.copyTo(it, 1 shl 16) } } }
            else { to.mkdirs(); list.forEach { copy("$asset/$it", File(to, it)) } }
        }
        copy("kokoro", dir)
        stamp.createNewFile()
        return dir
    }
}

/** The phone's speaker, as the assistant (follows the assistant volume, ducks music). */
class AudioTrackSink : AudioSink {
    private var track: AudioTrack? = null
    private var rate = 0

    @Synchronized private fun trackFor(sampleRate: Int): AudioTrack {
        track?.takeIf { rate == sampleRate }?.let { return it }
        track?.release()
        val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, sampleRate / 5 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM).build()
            .also { it.play(); track = it; rate = sampleRate }
    }

    override fun write(pcm: FloatArray, sampleRate: Int, volume: Float) {
        val t = trackFor(sampleRate)
        val out = if (volume == 1f) pcm else FloatArray(pcm.size) { (pcm[it] * volume).coerceIn(-1f, 1f) }
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
        t.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING)
    }

    override fun drain() {
        val t = track ?: return
        // Wait for the head to reach what was written (AudioTrack has no drain()).
        var last = -1; var same = 0
        while (same < 3) { Thread.sleep(40); val p = t.playbackHeadPosition; if (p == last) same++ else { same = 0; last = p } }
    }

    override fun stop() { track?.let { it.pause(); it.flush() } }
    @Synchronized override fun close() { track?.release(); track = null }
}

/**
 * Other sound while Jav talks (owner: none / lower / mute / pause), through audio focus: "lower" = the system ducks it
 * (MAY_DUCK), "pause" = players pause and carry on after. Android has no way to mute another app on its own: the music
 * volume is Jav's volume too, so there's no "mute" here.
 */
class FocusMusic(ctx: android.content.Context, private val log: (String) -> Unit = {}) : jav.output.MusicControl {
    private val audio = ctx.getSystemService(android.media.AudioManager::class.java)
    private var request: android.media.AudioFocusRequest? = null
    override val modes get() = listOf("none", "lower", "pause")

    @Synchronized override fun begin(mode: String) {
        val gain = when (mode) {
            "pause", "mute" -> android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            "lower" -> android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            else -> return
        }
        val r = android.media.AudioFocusRequest.Builder(gain)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { }
            .build()
        val res = audio.requestAudioFocus(r)
        log("music $mode: audio focus ${when (res) { android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> "granted"; android.media.AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> "delayed"; else -> "refused" }}")
        request = r
    }

    @Synchronized override fun end() {
        request?.let { audio.abandonAudioFocusRequest(it); log("music back") }
        request = null
    }
}
