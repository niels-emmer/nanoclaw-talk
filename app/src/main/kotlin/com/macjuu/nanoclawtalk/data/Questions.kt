package com.macjuu.nanoclawtalk.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One answer button on an agent question card: the visible label and the value sent back. */
@Serializable
data class QuestionOption(
    val label: String,
    val value: String,
)

/** How far this device's answer to a question got; null = never answered here. */
enum class AnswerState { SENDING, SENT, FAILED }

/**
 * An agent question (a `question` event, i.e. the agent's ask_user_question card). It is not
 * a bubble: the conversation renders it as a card whose buttons answer it.
 */
data class ChatQuestion(
    val questionId: String,
    val title: String,
    /** The question body the agent asked. */
    val text: String,
    val options: List<QuestionOption>,
    val answeredValue: String? = null,
    val answerState: AnswerState? = null,
)

/** The question contract the host enforces, mirrored: at most four usable options. */
internal object Questions {
    const val MAX_OPTIONS = 4

    /** Keep only what the app can show and send: a visible label, a value, at most four. */
    fun sanitize(options: List<QuestionOption>): List<QuestionOption> =
        options
            .filter { it.label.isNotBlank() && it.value.isNotBlank() }
            .take(MAX_OPTIONS)

    /** Options are cached as JSON in the message row (Room has no list columns). */
    fun encode(options: List<QuestionOption>): String =
        MobileApi.json.encodeToString(ListSerializer(QuestionOption.serializer()), options)

    fun decode(raw: String?): List<QuestionOption> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            MobileApi.json.decodeFromString(ListSerializer(QuestionOption.serializer()), raw)
        }.getOrDefault(emptyList())
    }
}
