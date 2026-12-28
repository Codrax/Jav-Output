package jav.output

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val OutputJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

@Serializable
data class OutputConfig(
    /** The brain connects its WebSocket to ws://host:port/brain. */
    val listenHost: String = "127.0.0.1",
    val listenPort: Int = 7750,
    /** A [Voices] id ("heart", "michael", …). */
    val voice: String = "heart",
    /** 1.0 = Kokoro's normal pace; 0.8 slower … 1.3 faster. */
    val speed: Float = 1.0f,
    /** 0..1.5, on top of the system volume (owner: up to 150 %; above 1 the loud parts clip). */
    val volume: Float = 1.0f,
    /** Other sound while Jav talks (owner: "none / lower volume / mute / pause when talking and music on"):
     *  "none" | "lower" | "mute" | "pause" ([MusicControl]). */
    val music: String = "lower",
    /** Off = Jav is silent (the answer still shows on screen). */
    val enabled: Boolean = true,
    /** 0 = auto (4: more doesn't help Kokoro, measured on the PC). */
    val threads: Int = 0,
)

/** Jav's voices (owner: natural, fast, 3 male and 3 female). Kokoro v1.0 speaker ids in kokoro-multi-lang-v1_0. */
@Serializable
data class Voice(val id: String, val name: String, val gender: String, val accent: String, val speaker: Int) {
    val british get() = accent == "British"
}

object Voices {
    val all = listOf(
        Voice("heart", "Heart", "female", "American", 3),
        Voice("bella", "Bella", "female", "American", 2),
        Voice("emma", "Emma", "female", "British", 21),
        Voice("michael", "Michael", "male", "American", 16),
        Voice("fenrir", "Fenrir", "male", "American", 14),
        Voice("george", "George", "male", "British", 26),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
    /** The default for Jav's gender (Customize): female → Heart, male → Michael. */
    fun forGender(gender: String) = if (gender == "male") byId("michael") else byId("heart")
}
