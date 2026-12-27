package com.macjuu.nanoclawtalk.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechSanitizerTest {
    @Test
    fun `strips markdown syntax, links, urls and html while keeping the prose`() {
        val markdown =
            """
            # Title

            Hello **world** — see [the docs](https://example.com/docs) and ![a diagram](img.png).
            A bare link https://example.com/secret should not be read aloud.
            Inline `code` keeps its text. <b>HTML</b> loses its tags.

            - first item
            - second item
            """.trimIndent()

        val spoken = SpeechSanitizer.toSpoken(markdown)

        assertTrue(spoken.contains("Title"))
        assertTrue(spoken.contains("Hello world — see the docs and a diagram."))
        assertTrue(spoken.contains("Inline code keeps its text."))
        assertTrue(spoken.contains("HTML loses its tags."))
        assertTrue(spoken.contains("first item"))
        assertTrue(spoken.contains("second item"))
        for (banned in listOf("**", "](", "https://", "example.com", "`", "<b>", "- first")) {
            assertFalse("spoken text must not contain $banned", spoken.contains(banned))
        }
    }

    @Test
    fun `omits fenced code blocks and table rows and collapses whitespace`() {
        val markdown =
            """
            Before.

            ```kotlin
            val secret = "do not read this aloud"
            ```

            | col a | col b |
            | ----- | ----- |
            | 1     | 2     |

            After   with   gaps.
            """.trimIndent()

        val spoken = SpeechSanitizer.toSpoken(markdown)

        assertEquals("Before.\nAfter with gaps.", spoken)
    }

    @Test
    fun `empty or code-only input yields nothing to speak`() {
        assertEquals("", SpeechSanitizer.toSpoken(""))
        assertEquals("", SpeechSanitizer.toSpoken("```\nonly code\n```"))
    }

    @Test
    fun `splitForSpeech keeps short text whole and splits long text under the limit`() {
        assertEquals(listOf("short reply"), SpeechSanitizer.splitForSpeech("short reply"))

        val sentence = "This is a sentence that is long enough to matter. "
        val long = sentence.repeat(120)
        val chunks = SpeechSanitizer.splitForSpeech(long, maxChars = 500)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 500 })
        assertTrue(chunks.all { it.isNotBlank() })
        // Nothing is lost apart from the whitespace the cut consumed.
        assertEquals(long.replace(" ", ""), chunks.joinToString("").replace(" ", ""))
    }

    @Test
    fun `url-like link labels and non-http schemes are never spoken`() {
        val markdown =
            "See [https://example.com/token-abc](https://example.com/x) " +
                "and ftp://files.example and www.example.org here."

        val spoken = SpeechSanitizer.toSpoken(markdown)

        assertEquals("See and and here.", spoken)
    }
}
