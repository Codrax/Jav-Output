package jav.output

import kotlinx.serialization.Serializable

/**
 * The brain ⇄ output socket (ws://127.0.0.1:7750/brain), one JSON object per text frame.
 * Brain → output: `say` (speak [text]; queued after what's already playing), `stop` (silence now, drop the queue).
 * Output → brain: `speaking` when sound starts and `spoke` when the last of it played (for echo suppression).
 */
@Serializable
data class OutputMessage(
    val type: String,
    val id: Long = 0,
    val text: String? = null,
    val sessionId: String? = null,
    /** update | answer (the brain's kinds; updates may be skipped when an answer is already waiting). */
    val kind: String? = null,
    val voice: String? = null,
)

@Serializable
data class OutputStatus(
    val module: String = "jav-output",
    val voice: String,
    val speaking: Boolean,
    val queued: Int,
    val engine: String,
    val ready: Boolean,
)
