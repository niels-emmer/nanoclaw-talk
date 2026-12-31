package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.Sender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ConversationRowsTest {
    private val today = LocalDate.of(2026, 12, 27)
    private val utc = ZoneOffset.UTC

    @Test
    fun `parses ISO-8601, offset and SQLite UTC timestamps`() {
        assertEquals(Instant.parse("2026-12-27T18:24:48.367Z"), parseTimestamp("2026-12-27T18:24:48.367Z"))
        assertEquals(Instant.parse("2026-12-27T17:24:48Z"), parseTimestamp("2026-12-27T18:24:48+01:00"))
        assertEquals(Instant.parse("2026-12-27T18:24:51Z"), parseTimestamp("2026-12-27 18:24:51"))
        assertNull(parseTimestamp(null))
        assertNull(parseTimestamp("not a timestamp"))
    }

    @Test
    fun `labels today, yesterday and older days`() {
        assertEquals(DayLabel.Today, dayLabelFor(today, today))
        assertEquals(DayLabel.Yesterday, dayLabelFor(today.minusDays(1), today))
        assertEquals(DayLabel.Date(today.minusDays(2)), dayLabelFor(today.minusDays(2), today))
    }

    @Test
    fun `inserts one day separator per calendar day and a time label per message`() {
        val items =
            listOf(
                ChatItem("m-1", Sender.USER, "yesterday", seq = 1, timestamp = "2026-12-26 09:05:00"),
                ChatItem("m-2", Sender.REPLY, "same day", seq = 2, timestamp = "2026-12-26T09:06:00Z"),
                ChatItem("m-3", Sender.USER, "today", seq = 3, timestamp = "2026-12-27 18:24:51"),
                ChatItem("p-1", Sender.USER, "pending", timestamp = null),
            )

        val rows = buildChatRows(items, today, utc)

        assertEquals(6, rows.size)
        val day1 = rows[0] as ChatRow.Day
        assertEquals(DayLabel.Yesterday, day1.label)
        assertEquals("09:05", (rows[1] as ChatRow.Message).timeLabel)
        assertEquals("09:06", (rows[2] as ChatRow.Message).timeLabel)
        val day2 = rows[3] as ChatRow.Day
        assertEquals(DayLabel.Today, day2.label)
        assertEquals("18:24", (rows[4] as ChatRow.Message).timeLabel)
        assertEquals("p-1", rows[5].key)
        assertNull((rows[5] as ChatRow.Message).timeLabel)
    }

    @Test
    fun `day separator keys stay unique when dates repeat in seq order`() {
        // seq order is not chronological: a replayed user row can sit behind a later reply,
        // so the dates bounce 29 -> 28 -> 30 -> 29 -> 30. Every row key must be unique or
        // the LazyColumn throws "Key was already used".
        val items =
            listOf(
                ChatItem("m-46", Sender.USER, "a", seq = 46, timestamp = "2026-12-28T17:48:04Z"),
                ChatItem("m-47", Sender.REPLY, "b", seq = 47, timestamp = "2026-12-28 17:44:40"),
                ChatItem("m-48", Sender.USER, "c", seq = 48, timestamp = "2026-12-29T17:05:52Z"),
                ChatItem("m-49", Sender.REPLY, "d", seq = 49, timestamp = "2026-12-28 17:49:37"),
                ChatItem("m-50", Sender.USER, "e", seq = 50, timestamp = "2026-12-30T19:10:31Z"),
                ChatItem("m-51", Sender.REPLY, "f", seq = 51, timestamp = "2026-12-29 06:01:30"),
                ChatItem("m-53", Sender.REPLY, "g", seq = 53, timestamp = "2026-12-29 17:06:10"),
                ChatItem("m-55", Sender.REPLY, "h", seq = 55, timestamp = "2026-12-30 19:10:47"),
            )

        val rows = buildChatRows(items, today, utc)

        val keys = rows.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        // A separator is placed at each date change, including a repeat of an earlier date.
        val dayLabels = rows.filterIsInstance<ChatRow.Day>().map { it.label }
        assertEquals(
            listOf(
                DayLabel.Date(LocalDate.of(2026, 12, 28)),
                DayLabel.Date(LocalDate.of(2026, 12, 29)),
                DayLabel.Date(LocalDate.of(2026, 12, 28)),
                DayLabel.Date(LocalDate.of(2026, 12, 30)),
                DayLabel.Date(LocalDate.of(2026, 12, 29)),
                DayLabel.Date(LocalDate.of(2026, 12, 30)),
            ),
            dayLabels,
        )
    }

    @Test
    fun `messages without timestamps render without day separators`() {
        val rows = buildChatRows(listOf(ChatItem("p-1", Sender.USER, "queued")), today, utc)
        assertEquals(1, rows.size)
        assertEquals(ChatRow.Message(ChatItem("p-1", Sender.USER, "queued"), null), rows[0])
    }

    @Test
    fun `host label extraction tolerates blank and malformed urls`() {
        assertEquals("office-pc.tail8ccade.ts.net", hostLabelFor("https://office-pc.tail8ccade.ts.net/nanoclaw"))
        assertNull(hostLabelFor(""))
        assertNull(hostLabelFor("::not a url::"))
    }
}
