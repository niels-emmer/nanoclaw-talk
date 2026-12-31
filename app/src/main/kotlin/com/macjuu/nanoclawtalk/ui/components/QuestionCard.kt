package com.macjuu.nanoclawtalk.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macjuu.nanoclawtalk.R
import com.macjuu.nanoclawtalk.data.AnswerState
import com.macjuu.nanoclawtalk.data.ChatQuestion
import com.macjuu.nanoclawtalk.data.QuestionOption
import com.macjuu.nanoclawtalk.ui.theme.AppTheme
import com.macjuu.nanoclawtalk.ui.theme.BubbleShapeAgent
import com.macjuu.nanoclawtalk.ui.theme.MonoLabel
import com.macjuu.nanoclawtalk.ui.theme.Spacing

/**
 * An agent question (a `question` event): the agent's ask_user_question card, rendered as a
 * card of answer buttons rather than a bubble. Tapping an option answers it; the chosen option
 * stays highlighted and the card reports sending / sent / not sent (tap again to retry). The
 * agent is blocked until the host receives the answer, so the card is the only way forward.
 */
@Composable
fun QuestionCard(
    question: ChatQuestion,
    onAnswer: (String) -> Unit,
    modifier: Modifier = Modifier,
    timestampLabel: String? = null,
) {
    val colors = AppTheme.colors
    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxCardWidth = maxWidth * 0.8f
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                Column {
                    Box(
                        modifier =
                            Modifier
                                .widthIn(max = maxCardWidth)
                                .clip(BubbleShapeAgent)
                                .background(colors.bubbleAgent)
                                .border(1.dp, colors.bubbleAgentBorder, BubbleShapeAgent)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (question.title.isNotBlank()) {
                                Text(
                                    text = question.title.uppercase(),
                                    style = MonoLabel.copy(fontSize = 10.sp, letterSpacing = 1.2.sp),
                                    color = colors.bubbleTimestamp,
                                )
                            }
                            MarkdownText(
                                markdown = question.text,
                                textColor = MaterialTheme.colorScheme.onSurface,
                            )
                            question.options.forEach { option ->
                                QuestionOptionButton(
                                    option = option,
                                    question = question,
                                    onAnswer = onAnswer,
                                )
                            }
                            QuestionStateLine(question = question)
                        }
                    }
                    val footer =
                        when {
                            question.answerState == null -> timestampLabel
                            else -> null
                        }
                    if (footer != null) {
                        Text(
                            text = footer,
                            style = MonoLabel.copy(fontSize = 10.sp),
                            color = colors.bubbleTimestamp,
                            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One answer option: outlined and tappable until answered, filled once it is the choice. */
@Composable
private fun QuestionOptionButton(
    option: QuestionOption,
    question: ChatQuestion,
    onAnswer: (String) -> Unit,
) {
    val state = question.answerState
    val chosen = question.answeredValue == option.value && (state == AnswerState.SENDING || state == AnswerState.SENT)
    if (chosen) {
        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth(),
            colors =
                ButtonDefaults.buttonColors(
                    disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
        ) {
            QuestionOptionLabel(option.label)
        }
    } else {
        OutlinedButton(
            onClick = { onAnswer(option.value) },
            // Sending and sent lock the card; a failed answer re-enables every option.
            enabled = state == null || state == AnswerState.FAILED,
            modifier = Modifier.fillMaxWidth(),
        ) {
            QuestionOptionLabel(option.label)
        }
    }
}

@Composable
private fun QuestionOptionLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
    )
}

/** Sending / sent / not sent, on one quiet line under the options. */
@Composable
private fun QuestionStateLine(question: ChatQuestion) {
    val colors = AppTheme.colors
    when (question.answerState) {
        null -> {
            Unit
        }

        AnswerState.SENDING -> {
            Text(
                text = stringResource(R.string.question_sending),
                style = MaterialTheme.typography.bodySmall,
                color = colors.bubbleTimestamp,
            )
        }

        AnswerState.SENT -> {
            Text(
                text = stringResource(R.string.question_sent),
                style = MaterialTheme.typography.bodySmall,
                color = colors.statusOkForeground,
            )
        }

        AnswerState.FAILED -> {
            Text(
                text = stringResource(R.string.question_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
