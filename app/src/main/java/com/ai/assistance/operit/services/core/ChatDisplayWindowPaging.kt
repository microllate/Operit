package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.ChatMessage

internal const val DISPLAY_PAGE_TRIGGER_COUNT = 5
internal const val MAX_DISPLAY_PAGE_COUNT = 2

internal data class DisplayPageRange(
    val startIndex: Int,
    val endIndexExclusive: Int,
    val startTimestampInclusive: Long,
    val endTimestampInclusive: Long,
)

internal fun splitDisplayPages(
    messages: List<ChatMessage>,
    triggerMessagesPerPage: Int = DISPLAY_PAGE_TRIGGER_COUNT,
): List<List<ChatMessage>> {
    if (messages.isEmpty()) {
        return emptyList()
    }

    return resolveDisplayPageRanges(
        messages = messages,
        senderOf = ChatMessage::sender,
        timestampOf = ChatMessage::timestamp,
        triggerMessagesPerPage = triggerMessagesPerPage,
    ).map { range ->
        messages.subList(range.startIndex, range.endIndexExclusive)
    }
}

internal fun countDisplayPages(messages: List<ChatMessage>): Int = splitDisplayPages(messages).size

internal fun resolveDisplayPageRanges(
    messages: List<ChatMessageLocatorPreview>,
    triggerMessagesPerPage: Int = DISPLAY_PAGE_TRIGGER_COUNT,
): List<DisplayPageRange> =
    resolveDisplayPageRanges(
        messages = messages,
        senderOf = ChatMessageLocatorPreview::sender,
        timestampOf = ChatMessageLocatorPreview::timestamp,
        triggerMessagesPerPage = triggerMessagesPerPage,
    )

internal fun takeNewestDisplayPages(
    messages: List<ChatMessage>,
    pageCount: Int,
): List<ChatMessage> {
    if (messages.isEmpty() || pageCount <= 0) {
        return emptyList()
    }
    return splitDisplayPages(messages)
        .takeLast(pageCount)
        .flatten()
}

internal fun takeOldestDisplayPages(
    messages: List<ChatMessage>,
    pageCount: Int,
): List<ChatMessage> {
    if (messages.isEmpty() || pageCount <= 0) {
        return emptyList()
    }
    return splitDisplayPages(messages)
        .take(pageCount)
        .flatten()
}

// Trim only whole offscreen pages. A short summary page may temporarily need an
// extra neighbour; recompute the retained range on each move so it can shrink again.
internal fun retainVisibleDisplayPages(
    messages: List<ChatMessage>,
    visibleEdge: Long?,
    loadingOlder: Boolean,
): List<ChatMessage> {
    val pages = splitDisplayPages(messages)
    val minimum = MAX_DISPLAY_PAGE_COUNT - 1
    if (pages.size <= minimum) return messages
    val edgePage = pages.indexOfFirst { page -> page.any { it.timestamp == visibleEdge } }
    return if (loadingOlder) {
        pages.take(maxOf(minimum, edgePage + 1)).flatten()
    } else {
        val start = pages.size - minimum
        pages.drop(if (edgePage < 0) start else minOf(start, edgePage)).flatten()
    }
}

private inline fun <T> resolveDisplayPageRanges(
    messages: List<T>,
    senderOf: (T) -> String,
    timestampOf: (T) -> Long,
    triggerMessagesPerPage: Int,
): List<DisplayPageRange> {
    if (messages.isEmpty()) {
        return emptyList()
    }

    val safeTriggerMessagesPerPage = triggerMessagesPerPage.coerceAtLeast(1)
    val pageStartIndicesNewestFirst = mutableListOf<Int>()
    var cursor = messages.lastIndex

    while (cursor >= 0) {
        var pageStartIndex = 0
        var triggerCountInCurrentPage = 0
        var pageClosed = false

        while (cursor >= 0 && !pageClosed) {
            val message = messages[cursor]
            if (isDisplayPageTriggerMessage(senderOf(message))) {
                triggerCountInCurrentPage += 1

                if (senderOf(message) == "summary") {
                    pageStartIndex = cursor
                    cursor -= 1
                    pageClosed = true
                }

                if (!pageClosed && triggerCountInCurrentPage >= safeTriggerMessagesPerPage) {
                    pageStartIndex = cursor
                    cursor -= 1
                    pageClosed = true
                }
            }

            if (!pageClosed) {
                cursor -= 1
            }
        }

        if (!pageClosed) {
            pageStartIndex = 0
            cursor = -1
        }

        pageStartIndicesNewestFirst += pageStartIndex
    }

    val pageStartIndicesOldestFirst = pageStartIndicesNewestFirst.reversed()
    return pageStartIndicesOldestFirst.mapIndexed { index, pageStartIndex ->
        val pageEndExclusive =
            pageStartIndicesOldestFirst.getOrNull(index + 1) ?: messages.size
        DisplayPageRange(
            startIndex = pageStartIndex,
            endIndexExclusive = pageEndExclusive,
            startTimestampInclusive = timestampOf(messages[pageStartIndex]),
            endTimestampInclusive = timestampOf(messages[pageEndExclusive - 1]),
        )
    }
}

private fun isDisplayPageTriggerMessage(sender: String): Boolean {
    return sender == "user" || sender == "summary"
}
