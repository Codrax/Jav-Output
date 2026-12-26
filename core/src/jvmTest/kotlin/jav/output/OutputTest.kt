package jav.output

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OutputTest {
    @Test fun splitsSentences() {
        assertEquals(listOf("Hi, I'm Jav.", "The tower is 330 m tall.", "It opened in 1889!"),
            Sentences.split("Hi, I'm Jav. The tower is 330 m tall. It opened in 1889!"))
        assertEquals(listOf("Version 2.5 is out."), Sentences.split("Version 2.5 is out."))
        assertTrue(Sentences.split("a, ".repeat(100)).all { it.length <= 200 })
        assertEquals("See for details. 5 percent and more", Sentences.clean("See https://x.com/a for **details**. 5% & more"))
    }

    private class FakeTts : Tts {
        val spoken = mutableListOf<String>()
        override val name = "fake"; override val ready = true; override val sampleRate = 1000
        override fun speak(text: String, voice: Voice, speed: Float, onAudio: (FloatArray) -> Boolean) { spoken += text; onAudio(FloatArray(10)) }
    }
    private class FakeSink : AudioSink {
        var written = 0
        override fun write(pcm: FloatArray, sampleRate: Int, volume: Float) { written += pcm.size; Thread.sleep(20) }
        override fun drain() {}
        override fun stop() {}
    }

    @Test fun speaksInOrderAndReportsSpoke() = runBlocking {
        val tts = FakeTts(); val sink = FakeSink()
        val e = OutputEngine(OutputConfig(), tts, sink)
        val events = mutableListOf<String>()
        val job = CoroutineScope(Dispatchers.Default).launch { e.events.collect { events += it.type } }
        delay(50)
        e.handle(OutputMessage("say", id = 1, text = "One. Two.", kind = "answer"))
        withTimeout(3_000) { while ("spoke" !in events) delay(10) }
        assertEquals(listOf("One.", "Two."), tts.spoken)
        assertEquals(listOf("speaking", "spoke"), events)
        job.cancel()
    }

    @Test fun skipsOutdatedUpdates() = runBlocking {
        val tts = FakeTts(); val sink = FakeSink()
        val e = OutputEngine(OutputConfig(), tts, sink)
        e.handle(OutputMessage("say", id = 1, text = "First answer.", kind = "answer"))
        delay(5)
        e.handle(OutputMessage("say", id = 2, text = "Checking.", kind = "update"))
        e.handle(OutputMessage("say", id = 3, text = "Done.", kind = "answer"))
        withTimeout(3_000) { while (tts.spoken.lastOrNull() != "Done.") delay(10) }
        assertTrue("Checking." !in tts.spoken)
    }
}

