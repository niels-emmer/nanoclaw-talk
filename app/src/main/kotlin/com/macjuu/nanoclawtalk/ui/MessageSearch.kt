package com.macjuu.nanoclawtalk.ui

import com.macjuu.nanoclawtalk.data.ChatItem

/**
 * Thread search (D30): a case-insensitive substring match over the cached thread.
 *
 * The whole cached thread is already in memory (`ThreadRepository.items` holds every cached
 * message), so the match runs over that list instead of a Room FTS index — no schema change
 * and no index to keep in step with the cache. Notices and turns that have not reached the
 * host yet carry no seq, so they are not results: there is no message to jump to.
 * Results are newest first.
 */
internal fun searchMessages(
    items: List<ChatItem>,
    query: String,
): List<ChatItem> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return items
        .filter { it.seq != null && it.notice == null && it.text.contains(needle, ignoreCase = true) }
        .sortedByDescending { it.seq ?: 0L }
}
