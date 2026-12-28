package jav.output

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.TimeUnit

/**
 * Other sound while Jav talks on Linux (owner: none / lower / mute / pause): lower and mute act on every other app's
 * PipeWire / PulseAudio stream (`pactl`, Jav's own left alone), pause = the MPRIS players that are playing (`playerctl`),
 * played again after. Windows: nothing yet.
 */
class DesktopMusic(private val log: (String) -> Unit = {}) : MusicControl {
    private val windows = System.getProperty("os.name").lowercase().contains("win")
    private val me = ProcessHandle.current().pid().toString()
    /** Stream index → its channel volumes (%) or mute state before. */
    private val lowered = HashMap<Int, List<Int>>()
    private val muted = HashSet<Int>()
    private val paused = ArrayList<String>()

    override val modes get() = if (windows) listOf("none") else listOf("none", "lower", "mute", "pause")

    @Synchronized override fun begin(mode: String) {
        if (windows) return
        when (mode) {
            "lower", "mute" -> for (s in others()) {
                val idx = s["index"]?.jsonPrimitive?.intOrNull ?: continue
                if (mode == "mute") {
                    if (s["mute"]?.jsonPrimitive?.booleanOrNull == true) continue
                    if (run("pactl", "set-sink-input-mute", "$idx", "1")) muted += idx
                } else {
                    val vols = (s["volume"] as? JsonObject)?.values?.mapNotNull {
                        it.jsonObject["value_percent"]?.jsonPrimitive?.contentOrNull?.removeSuffix("%")?.toIntOrNull()
                    } ?: continue
                    if (vols.isEmpty() || vols.all { it == 0 }) continue
                    if (run("pactl", "set-sink-input-volume", "$idx", *vols.map { "${it * 25 / 100}%" }.toTypedArray())) lowered[idx] = vols
                }
            }
            "pause" -> {
                val players = exec("playerctl", "-l").lines().map { it.trim() }.filter { it.isNotBlank() }
                for (p in players) if (exec("playerctl", "-p", p, "status").trim() == "Playing" && run("playerctl", "-p", p, "pause")) paused += p
            }
        }
    }

    @Synchronized override fun end() {
        for ((idx, vols) in lowered) run("pactl", "set-sink-input-volume", "$idx", *vols.map { "$it%" }.toTypedArray())
        for (idx in muted) run("pactl", "set-sink-input-mute", "$idx", "0")
        for (p in paused) run("playerctl", "-p", p, "play")
        lowered.clear(); muted.clear(); paused.clear()
    }

    /** Every playing stream that isn't Jav's own. */
    private fun others(): List<JsonObject> {
        val list = runCatching { Json.parseToJsonElement(exec("pactl", "-f", "json", "list", "sink-inputs")).jsonArray }.getOrNull() ?: JsonArray(emptyList())
        return list.mapNotNull { it as? JsonObject }.filter { s ->
            val props = s["properties"] as? JsonObject
            val pid = props?.get("application.process.id")?.jsonPrimitive?.contentOrNull
            val node = props?.get("node.name")?.jsonPrimitive?.contentOrNull.orEmpty()
            s["corked"]?.jsonPrimitive?.booleanOrNull != true && pid != me && !node.contains("javy", true) && !node.contains("jav-output", true)
        }
    }

    private fun exec(vararg cmd: String): String = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(3, TimeUnit.SECONDS); out
    }.getOrDefault("")

    private fun run(vararg cmd: String): Boolean = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        p.inputStream.readAllBytes()
        p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0
    }.getOrDefault(false).also { if (!it) log("${cmd.joinToString(" ")} failed") }
}
