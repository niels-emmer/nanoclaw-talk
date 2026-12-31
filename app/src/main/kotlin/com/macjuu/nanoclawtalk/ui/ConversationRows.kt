package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatItem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Day separator label: relative for today/yesterday, localized date otherwise. */
internal sealed interface DayLabel {
    data object Today : DayLabel

    data object Yesterday : DayLabel

    data class Date(
        val date: LocalDate,
    ) : DayLabel
}

/** One row in the LazyColumn: a day separator or a message bubble. */
internal sealed interface ChatRow {
    val key: String

    data class Day(
        override val key: String,
        val label: DayLabel,
    ) : ChatRow

    data class Message(
        val item: ChatItem,
        val timeLabel: String?,
    ) : ChatRow {
        override val key: String get() = item.key
    }
}

private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val SQLITE_LOCAL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/**
 * The host sends two timestamp shapes: ISO-8601 with a zone (app client timestamps) and
 * SQLite's `yyyy-MM-dd HH:mm:ss` (UTC, no zone suffix). Both parse to an [Instant].
 */
internal fun parseTimestamp(raw: String?): Instant? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    return attempt { Instant.parse(value) }
        ?: attempt { OffsetDateTime.parse(value).toInstant() }
        ?: attempt { LocalDateTime.parse(value, SQLITE_LOCAL).toInstant(ZoneOffset.UTC) }
}

private inline fun <T> attempt(block: () -> T): T? =
    try {
        block()
    } catch (_: Exception) {
        null
    }

internal fun dayLabelFor(
    date: LocalDate,
    today: LocalDate,
): DayLabel =
    when (date) {
        today -> DayLabel.Today
        today.minusDays(1) -> DayLabel.Yesterday
        else -> DayLabel.Date(date)
    }

/**
 * Insert a day separator whenever the calendar day changes; attach a HH:mm label to each.
 *
 * Messages are ordered by `seq`, which is not chronological: user and reply timestamps come
 * from different writers and a replayed turn can sit behind a later reply, so the same date
 * can come round again. The separator key therefore includes its anchor item's key — a bare
 * `day-<date>` key would repeat and crash the LazyColumn (D25).
 */
internal fun buildChatRows(
    items: List<ChatItem>,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<ChatRow> {
    val rows = ArrayList<ChatRow>(items.size + 2)
    var lastDate: LocalDate? = null
    for (item in items) {
        val instant = parseTimestamp(item.timestamp)
        val localDate = instant?.atZone(zone)?.toLocalDate()
        if (localDate != null && localDate != lastDate) {
            rows += ChatRow.Day("day-$localDate-${item.key}", dayLabelFor(localDate, today))
            lastDate = localDate
        }
        val timeLabel = instant?.atZone(zone)?.toLocalTime()?.format(HH_MM)
        rows += ChatRow.Message(item, timeLabel)
    }
    return rows
}
