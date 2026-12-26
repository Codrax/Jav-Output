package jav.output

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** The PC's speakers (JavaSound, 16-bit mono). The line stays open between answers. */
class JavaSoundSink : AudioSink {
    private var line: SourceDataLine? = null
    private var rate = 0

    @Synchronized private fun lineFor(sampleRate: Int): SourceDataLine {
        line?.takeIf { rate == sampleRate }?.let { return it }
        line?.close()
        val f = AudioFormat(sampleRate.toFloat(), 16, 1, true, false)
        return AudioSystem.getSourceDataLine(f).also { it.open(f, sampleRate / 5 * 2); it.start(); line = it; rate = sampleRate }
    }

    override fun write(pcm: FloatArray, sampleRate: Int, volume: Float) {
        val l = lineFor(sampleRate)
        val b = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val s = (pcm[i] * volume * 32767f).toInt().coerceIn(-32768, 32767)
            b[2 * i] = s.toByte(); b[2 * i + 1] = (s shr 8).toByte()
        }
        l.write(b, 0, b.size)
    }

    override fun drain() { line?.drain() }
    override fun stop() { line?.let { it.stop(); it.flush(); it.start() } }
    @Synchronized override fun close() { line?.close(); line = null }
}
