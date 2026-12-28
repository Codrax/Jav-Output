package jav.output.desktop

import jav.output.JavaSoundSink
import jav.output.KokoroTts
import jav.output.OutputConfig
import jav.output.OutputEngine
import jav.output.OutputServer
import jav.output.SherpaTts
import jav.output.Voices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Jav's voice on the PC.
 *   (no options)                 serve ws://127.0.0.1:7750/brain + the HTTP API
 *   --say "text" [--voice id]    say it and exit
 *   --samples <dir>              one WAV per voice into <dir> (to listen to them)
 *   --models <dir>               the Kokoro folder (default: models/kokoro-int8-multi-lang-v1_0)
 */
fun main(args: Array<String>) = runBlocking {
    val opts = args.toList().zipWithNext().filter { it.first.startsWith("--") }.associate { it.first.removePrefix("--") to it.second }
    val dir = File(opts["models"] ?: "models/kokoro-int8-multi-lang-v1_0")
    var cfg = OutputConfig()
    opts["voice"]?.let { cfg = cfg.copy(voice = it) }
    val t0 = System.currentTimeMillis()
    val tts = SherpaTts.open(dir, 4) { println(it) }
    (tts as? KokoroTts<*>)?.warm(Voices.byId(cfg.voice))
    println("${tts.name} ready in ${System.currentTimeMillis() - t0} ms")

    opts["samples"]?.let { out ->
        File(out).mkdirs()
        for (v in Voices.all) {
            val pcm = mutableListOf<FloatArray>()
            val s = System.currentTimeMillis()
            tts.speak("Hi, I'm Jav. This is how I sound as ${v.name}.", v, 1f) { pcm += it; true }
            val all = pcm.flatMap { it.asList() }.toFloatArray()
            Wav.write(File(out, "${v.id}.wav"), all, tts.sampleRate)
            println("${v.name} (${v.gender}, ${v.accent}): ${System.currentTimeMillis() - s} ms for ${"%.1f".format(all.size / tts.sampleRate.toFloat())} s")
        }
        return@runBlocking
    }

    val engine = OutputEngine(cfg, tts, JavaSoundSink()) { println(it) }
    engine.music = jav.output.DesktopMusic { println(it) }
    opts["say"]?.let { text ->
        engine.say(text)
        engine.speaking.first { it }
        engine.speaking.first { !it }
        delay(200)
        engine.close()
        return@runBlocking
    }
    val server = OutputServer(engine) { println(it) }
    server.start(cfg.listenHost, cfg.listenPort)
    println("Jav's voice on ${cfg.listenHost}:${cfg.listenPort} (ws /brain, POST /say)")
    while (true) delay(60_000)
}

object Wav {
    fun write(f: File, pcm: FloatArray, rate: Int) {
        val data = java.nio.ByteBuffer.allocate(44 + pcm.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(pcm.size * 2)
        pcm.forEach { data.putShort((it * 32767f).toInt().coerceIn(-32768, 32767).toShort()) }
        f.writeBytes(data.array())
    }
}
