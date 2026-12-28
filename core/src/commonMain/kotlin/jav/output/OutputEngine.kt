package jav.output

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Jav's voice: what the brain says, spoken in order. Each piece is split into sentences; the next sentence is made
 * while the current one plays, so speech starts after the first sentence (~0.7 s on the PC). [stop] silences at once.
 * Audio stays in RAM.
 */
class OutputEngine(
    config: OutputConfig,
    @Volatile var tts: Tts,
    private val sink: AudioSink,
    private val log: (String) -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _config = MutableStateFlow(config)
    val config: StateFlow<OutputConfig> = _config.asStateFlow()

    private class Item(val msg: OutputMessage)
    private val queue = ArrayDeque<Item>()
    private val lock = Mutex()
    private var worker: Job? = null

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()
    /** speaking / spoke messages for the brain. */
    private val _events = MutableSharedFlow<OutputMessage>(extraBufferCapacity = 32)
    val events: SharedFlow<OutputMessage> = _events.asSharedFlow()
    /** What's being said now (debug UI). */
    private val _now = MutableStateFlow<String?>(null)
    val now: StateFlow<String?> = _now.asStateFlow()

    fun updateConfig(c: OutputConfig) { _config.value = c }

    fun status() = OutputStatus(voice = _config.value.voice, speaking = _speaking.value, queued = queue.size, engine = tts.name, ready = tts.ready)

    fun handle(m: OutputMessage) {
        when (m.type) {
            "say" -> m.text?.takeIf { it.isNotBlank() }?.let { say(m) }
            "stop" -> scope.launch { stop() }
        }
    }

    fun say(text: String, voice: String? = null) = say(OutputMessage("say", text = text, voice = voice, kind = "answer"))

    private fun say(m: OutputMessage) {
        if (!_config.value.enabled) return
        scope.launch {
            lock.withLock {
                queue.addLast(Item(m))
                if (worker?.isActive != true) worker = scope.launch { drainQueue() }
            }
        }
    }

    suspend fun stop() {
        val w = lock.withLock { queue.clear(); worker.also { worker = null } }
        sink.stop()
        w?.cancelAndJoin()
        if (_speaking.value) finished(0)
    }

    private suspend fun next(): Item? = lock.withLock {
        // A progress update that's already outdated by a waiting answer isn't said.
        while (queue.size > 1 && queue.first().msg.kind == "update") log("skipped update: ${queue.removeFirst().msg.text}")
        queue.removeFirstOrNull()
    }

    private suspend fun drainQueue() {
        var lastId = 0L
        while (scope.isActive) {
            val item = next() ?: break
            lastId = item.msg.id
            speakOne(item.msg)
        }
        runInterruptible(Dispatchers.Default) { sink.drain() }
        finished(lastId)
    }

    private fun finished(id: Long) {
        _speaking.value = false
        _now.value = null
        _events.tryEmit(OutputMessage("spoke", id = id))
    }

    private suspend fun speakOne(m: OutputMessage) {
        val c = _config.value
        val voice = Voices.byId(m.voice ?: c.voice)
        val engine = tts
        if (!engine.ready) { log("can't speak: ${engine.name}"); return }
        val pieces = Sentences.split(Sentences.clean(m.text ?: return))
        // Made on one thread, played on another: the channel holds what's made and not played yet.
        val audio = Channel<FloatArray>(Channel.UNLIMITED)
        val maker = scope.launch(Dispatchers.Default) {
            try {
                for (p in pieces) {
                    if (!isActive) break
                    runInterruptible { engine.speak(p, voice, c.speed) { pcm -> audio.trySend(pcm); isActive } }
                }
            } catch (e: Exception) {
                if (isActive) log("voice failed: ${e.message}")
            } finally { audio.close() }
        }
        _now.value = m.text
        try {
            for (pcm in audio) {
                if (!_speaking.value) { _speaking.value = true; _events.tryEmit(OutputMessage("speaking", id = m.id)) }
                runInterruptible(Dispatchers.Default) { sink.write(pcm, engine.sampleRate, c.volume) }
            }
        } finally { maker.cancel() }
    }

    /** The host's [MusicControl] (null = other sound is left alone). */
    @Volatile var music: MusicControl? = null
    private var musicMode: String? = null
    /** The host holds it too (owner: "it's hearing me a lot harder when I have music"): from the wake until the conversation ends. */
    private val held = MutableStateFlow(false)
    fun hold(on: Boolean) { held.value = on }
    init {
        scope.launch(Dispatchers.Default) {
            kotlinx.coroutines.flow.combine(speaking, held) { a, b -> a || b }.distinctUntilChanged().collect { on ->
                val m = music ?: return@collect
                runCatching {
                    if (on) { val mode = _config.value.music; if (mode != "none" && musicMode == null) { musicMode = mode; m.begin(mode) } }
                    else if (musicMode != null) { musicMode = null; m.end() }
                }.onFailure { log("music ${if (on) "lower" else "restore"} failed: ${it.message}") }
            }
        }
    }

    fun close() { scope.launch { stop() }; runCatching { if (musicMode != null) music?.end() }; tts.close(); sink.close() }
}
