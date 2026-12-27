package com.macjuu.nanoclawtalk.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.macjuu.nanoclawtalk.data.ChatItem
import com.macjuu.nanoclawtalk.data.PendingVisual
import com.macjuu.nanoclawtalk.data.Sender
import com.macjuu.nanoclawtalk.data.SyncStatus
import com.macjuu.nanoclawtalk.data.ThreadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * "Working…" is true while any turn is still being sent (including queued follow-ups)
 * or the newest message is a user message without a reply yet.
 */
internal fun isWorking(items: List<ChatItem>): Boolean {
    val sending = items.any { it.pending == PendingVisual.SENDING }
    val last = items.lastOrNull()
    val awaitingReply = last != null && last.sender == Sender.USER && last.pending == null
    return sending || awaitingReply
}

data class ConversationUiState(
    val items: List<ChatItem> = emptyList(),
    val syncStatus: SyncStatus = SyncStatus.Idle,
    val working: Boolean = false,
    val hasFailed: Boolean = false,
)

@HiltViewModel
class ConversationViewModel
    @Inject
    constructor(
        private val repository: ThreadRepository,
    ) : ViewModel() {
        val state: StateFlow<ConversationUiState> =
            combine(repository.items, repository.syncStatus) { items, status ->
                ConversationUiState(
                    items = items,
                    syncStatus = status,
                    working = isWorking(items),
                    hasFailed = items.any { it.pending == PendingVisual.FAILED },
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationUiState())

        fun refresh() {
            viewModelScope.launch { repository.sync() }
        }

        fun send(text: String) {
            if (text.isBlank() || text.trim().length > ThreadRepository.MAX_MESSAGE_LENGTH) return
            viewModelScope.launch { repository.send(text) }
        }

        fun retryFailed() {
            viewModelScope.launch {
                repository.retryFailed()
                repository.sync()
            }
        }
    }
