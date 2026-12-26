package jav.output

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer

/**
 * Port 7750: `/brain` WebSocket (the brain dials in and keeps it open: say / stop in, speaking / spoke out), plus
 * a small HTTP API for testing: GET /health, /status, /voices; POST /say {"text", "voice"?}, POST /stop.
 */
class OutputServer(private val voice: OutputEngine, private val log: (String) -> Unit = {}) {
    private var server: EmbeddedServer<*, *>? = null
    @Volatile var brainConnected = false
        private set

    fun start(host: String, port: Int) {
        server = embeddedServer(CIO, port = port, host = host) {
            install(WebSockets)
            routing {
                get("/health") { call.respondText("ok") }
                get("/status") { call.respondText(OutputJson.encodeToString(OutputStatus.serializer(), voice.status()), ContentType.Application.Json) }
                get("/voices") { call.respondText(OutputJson.encodeToString(ListSerializer(Voice.serializer()), Voices.all), ContentType.Application.Json) }
                post("/say") {
                    val m = runCatching { OutputJson.decodeFromString(OutputMessage.serializer(), call.receiveText()) }.getOrNull()
                    if (m?.text.isNullOrBlank()) { call.respondText("body: {\"text\":\"…\"}", status = HttpStatusCode.BadRequest); return@post }
                    voice.handle(m!!.copy(type = "say"))
                    call.respondText("", status = HttpStatusCode.Accepted)
                }
                post("/stop") { voice.stop(); call.respondText("", status = HttpStatusCode.Accepted) }
                webSocket("/brain") {
                    log("brain connected")
                    brainConnected = true
                    val out = launch { voice.events.collect { send(Frame.Text(OutputJson.encodeToString(OutputMessage.serializer(), it))) } }
                    try {
                        for (f in incoming) {
                            if (f !is Frame.Text) continue
                            runCatching { OutputJson.decodeFromString(OutputMessage.serializer(), f.readText()) }
                                .onSuccess { voice.handle(it) }.onFailure { log("bad message: ${it.message}") }
                        }
                    } finally {
                        out.cancel(); brainConnected = false
                        log("brain disconnected")
                    }
                }
            }
        }.start(wait = false)
    }

    fun stop() = server?.stop(300, 1_000)
}
