package jav.output

/**
 * Splits text into pieces that are spoken one by one, so the first sound starts after the first sentence is made
 * (Kokoro takes ~0.5 s per second of speech on the PC). Long sentences are cut at commas.
 */
object Sentences {
    private val end = Regex("""(?<=[.!?…])\s+(?=[\p{Lu}\p{N}"'(])""")

    fun split(text: String, maxChars: Int = 180): List<String> = end.split(text.trim()).flatMap { s ->
        if (s.length <= maxChars) listOf(s) else s.split(Regex("""(?<=[,;:])\s+""")).fold(mutableListOf<String>()) { acc, part ->
            if (acc.isNotEmpty() && acc.last().length + part.length < maxChars) acc[acc.lastIndex] = acc.last() + " " + part else acc += part
            acc
        }
    }.map { it.trim() }.filter { it.any(Char::isLetterOrDigit) }

    /** What the synthesizer should read: symbols said as words, markdown and URLs dropped. */
    fun clean(text: String): String = text
        .replace(Regex("""https?://\S+"""), "")
        .replace(Regex("""[*_`#>]+"""), "")
        .replace("&", " and ").replace("%", " percent").replace("°C", " degrees Celsius").replace("°F", " degrees Fahrenheit").replace("°", " degrees")
        .replace(Regex("""\s+"""), " ").trim()
}
