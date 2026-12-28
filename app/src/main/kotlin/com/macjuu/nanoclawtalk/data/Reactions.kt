package com.macjuu.nanoclawtalk.data

/**
 * The four fixed reactions (decision D18). The app never sends a bare emoji to the host:
 * [messageText] turns the tap into a readable user turn for the agent, while the structured
 * reaction travels alongside it on the wire and is what the UI renders on the target bubble.
 */
object Reactions {
    const val GOOD_BOT = "👍"
    const val BAD_BOT = "👎"
    const val CONFIRMED = "✅"
    const val CONFUSED = "❓"

    /** Fixed picker order; anything else is rejected before queueing. */
    val allowed: List<String> = listOf(GOOD_BOT, BAD_BOT, CONFIRMED, CONFUSED)

    private const val MAX_EXCERPT_CHARS = 160
    private val WHITESPACE = Regex("\\s+")

    fun isValid(emoji: String): Boolean = emoji in allowed

    /** The meaning sent to the agent in the readable text. */
    fun meaning(emoji: String): String? =
        when (emoji) {
            GOOD_BOT -> {
                "good bot"
            }

            BAD_BOT -> {
                "bad bot"
            }

            CONFIRMED -> {
                "agree / confirm"
            }

            CONFUSED -> {
                "I do not understand"
            }

            else -> {
                null
            }
        }

    /**
     * One-line excerpt of the reply the reaction points at: whitespace collapsed and double
     * quotes neutralised so the quoted excerpt in [messageText] cannot be closed early.
     */
    fun excerpt(text: String): String {
        val flat = text.replace(WHITESPACE, " ").replace("\"", "'").trim()
        return if (flat.length <= MAX_EXCERPT_CHARS) flat else flat.take(MAX_EXCERPT_CHARS).trimEnd() + "…"
    }

    /** The user text the agent sees for a reaction — refers to the reply by its message id. */
    fun messageText(
        emoji: String,
        targetSeq: Long,
        targetText: String,
    ): String =
        "Reacted $emoji (${meaning(emoji) ?: "reaction"}) to your message #$targetSeq: \"${excerpt(targetText)}\""
}
