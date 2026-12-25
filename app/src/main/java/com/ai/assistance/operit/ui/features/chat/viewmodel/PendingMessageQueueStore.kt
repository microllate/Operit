package com.ai.assistance.operit.ui.features.chat.viewmodel

import com.ai.assistance.operit.ui.features.chat.components.style.input.common.PendingQueueMessageItem
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PendingMessageQueueState(
    val messages: List<PendingQueueMessageItem> = emptyList(),
    val isExpanded: Boolean = true,
    val wasBlocked: Boolean = false,
)

internal class PendingMessageQueueStore {
    private val lock = Any()
    private val nextMessageId = AtomicLong(1L)
    private val _states = MutableStateFlow<Map<String, PendingMessageQueueState>>(emptyMap())

    val states: StateFlow<Map<String, PendingMessageQueueState>> = _states.asStateFlow()

    fun enqueue(chatId: String, text: String, isQueueBlocked: Boolean) {
        synchronized(lock) {
            updateState(chatId) { state ->
                state.copy(
                    messages = state.messages + PendingQueueMessageItem(nextMessageId.getAndIncrement(), text),
                    isExpanded = true,
                    wasBlocked = isQueueBlocked,
                )
            }
        }
    }

    fun prioritize(chatId: String, messageId: Long) = synchronized(lock) {
        val messages = _states.value[chatId]?.messages ?: return@synchronized
        val item = messages.firstOrNull { it.id == messageId } ?: return@synchronized
        updateState(chatId) { it.copy(messages = listOf(item) + messages.filterNot { it.id == messageId }) }
    }

    fun remove(chatId: String, messageId: Long): PendingQueueMessageItem? = synchronized(lock) {
        val state = _states.value[chatId] ?: return@synchronized null
        val messageIndex = state.messages.indexOfFirst { item -> item.id == messageId }
        if (messageIndex < 0) return@synchronized null

        val message = state.messages[messageIndex]
        updateState(chatId) {
            it.copy(messages = it.messages.filterNot { item -> item.id == messageId })
        }
        message
    }

    fun restore(chatId: String, message: PendingQueueMessageItem) {
        synchronized(lock) {
            updateState(chatId) { state ->
                if (state.messages.any { item -> item.id == message.id }) {
                    state
                } else {
                    state.copy(messages = listOf(message) + state.messages)
                }
            }
        }
    }

    fun setExpanded(chatId: String, expanded: Boolean) {
        synchronized(lock) {
            updateState(chatId) { state -> state.copy(isExpanded = expanded) }
        }
    }

    // Claim one entry at a time so edits, deletes and ordinary sends cannot duplicate it.
    suspend fun deliverBatch(chatId: String, deliver: suspend (PendingQueueMessageItem) -> Boolean) {
        val snapshot = states.value[chatId]?.messages.orEmpty()
        for (item in snapshot) {
            val pending = remove(chatId, item.id) ?: continue
            var delivered = false
            try {
                delivered = deliver(pending)
                if (!delivered) break
            } finally {
                if (!delivered) restore(chatId, pending)
            }
        }
    }

    fun consumeAutoDequeueSignal(chatId: String, isQueueBlocked: Boolean): Boolean =
        synchronized(lock) {
            val state = _states.value[chatId] ?: return@synchronized false
            val shouldAutoDequeue =
                state.wasBlocked &&
                    !isQueueBlocked &&
                    state.messages.isNotEmpty()
            updateState(chatId) { it.copy(wasBlocked = isQueueBlocked) }
            shouldAutoDequeue
        }

    fun removeChat(chatId: String) {
        synchronized(lock) {
            if (chatId in _states.value) {
                _states.value = _states.value - chatId
            }
        }
    }

    private fun updateState(
        chatId: String,
        transform: (PendingMessageQueueState) -> PendingMessageQueueState,
    ) {
        val updatedStates = _states.value.toMutableMap()
        updatedStates[chatId] = transform(updatedStates[chatId] ?: PendingMessageQueueState())
        _states.value = updatedStates
    }
}
