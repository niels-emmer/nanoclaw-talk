package com.macjuu.nanoclawtalk.voice

/**
 * Turns a Markdown reply into something worth hearing.
 *
 * The screen shows the full Markdown; TTS gets plain prose: fenced code blocks and tables
 * are omitted, links become their text, bare URLs and HTML tags are dropped, and Markdown
 * markers are removed. Collapses whitespace so the engine does not pause on layout.
 */
object SpeechSanitizer {
    private val FENCED_CODE = Regex("```[\\s\\S]*?```")
    private val IMAGE = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
    private val BARE_URL = Regex("https?://\\S+")
    private val HTML_TAG = Regex("<[^>]+>")
    private val HEADING = Regex("^\\s{0,3}#{1,6}\\s+", RegexOption.MULTILINE)
    private val QUOTE = Regex("^\\s{0,3}>\\s?", RegexOption.MULTILINE)
    private val BULLET = Regex("^\\s{0,3}[-*+]\\s+", RegexOption.MULTILINE)
    private val NUMBERED = Regex("^\\s{0,3}\\d+\\.\\s+", RegexOption.MULTILINE)
    private val INLINE_CODE = Regex("`([^`]+)`")
    private val EMPHASIS = Regex("[*_~]{1,3}")
    private val HORIZONTAL_RULE = Regex("^\\s*([-*_]\\s*){3,}$", RegexOption.MULTILINE)
    private val SPACES = Regex("[ \\t]+")
    private val NEWLINE_RUN = Regex("\\s*\\n\\s*")

    fun toSpoken(markdown: String): String {
        var text = markdown.replace("\r\n", "\n")
        text = FENCED_CODE.replace(text, " ")
        text = IMAGE.replace(text) { it.groupValues[1] }
        text = LINK.replace(text, "$1")
        text = BARE_URL.replace(text, " ")
        text = HTML_TAG.replace(text, " ")
        text = text.lines().filterNot { it.trimStart().startsWith("|") }.joinToString("\n")
        text = HEADING.replace(text, "")
        text = QUOTE.replace(text, "")
        text = BULLET.replace(text, "")
        text = NUMBERED.replace(text, "")
        text = INLINE_CODE.replace(text, "$1")
        text = EMPHASIS.replace(text, "")
        text = HORIZONTAL_RULE.replace(text, "")
        text = SPACES.replace(text, " ")
        text = NEWLINE_RUN.replace(text, "\n")
        return text.trim()
    }

    /**
     * Splits spoken text into utterances under [maxChars] (TextToSpeech's own input limit is
     * ~4000), preferring paragraph, then sentence, then word boundaries.
     */
    fun splitForSpeech(
        spoken: String,
        maxChars: Int = 3500,
    ): List<String> {
        if (spoken.length <= maxChars) return listOf(spoken).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        var rest = spoken.trim()
        while (rest.length > maxChars) {
            val window = rest.substring(0, maxChars)
            val cut =
                window.lastIndexOf("\n\n").takeIf { it > maxChars / 2 }
                    ?: window.lastIndexOf(". ").takeIf { it > maxChars / 2 }?.plus(1)
                    ?: window.lastIndexOf(' ').takeIf { it > maxChars / 2 }
                    ?: maxChars
            chunks.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) chunks.add(rest)
        return chunks.filter { it.isNotBlank() }
    }
}
