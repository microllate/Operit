package com.ai.assistance.operit.core.chat

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageHistoryRetentionTest {
    private fun image(id: String) = "<link type=\"image\" id=\"$id\">image</link>"
    private fun user(text: String) = PromptTurn(PromptTurnKind.USER, text)

    @Test
    fun textFollowUpsKeepTheExactUserAndToolImagePrefix() {
        val prefix = listOf(
            user("compare ${image("a")} ${image("b")}"),
            PromptTurn(PromptTurnKind.TOOL_RESULT, "screen ${image("c")}", toolName = "screen"),
            PromptTurn(PromptTurnKind.ASSISTANT, "done"),
            user("follow-up")
        )
        val before = AIMessageManager.limitImageLinksInChatHistory(prefix, keepLastUserImageTurns = null)
        val after = AIMessageManager.limitImageLinksInChatHistory(
            prefix + List(8) { user("more $it") }, keepLastUserImageTurns = null
        )
        assertEquals(prefix, before)
        assertEquals(before, after.take(before.size))
    }

    @Test
    fun numericLimitStillDropsOlderImagesAndPreservesText() {
        val history = listOf(user("old ${image("a")}"), user("next"), user("new ${image("b")}"))
        val limited = AIMessageManager.limitImageLinksInChatHistory(history, 2)
        assertEquals(listOf(user("old"), history[1], history[2]), limited)
        assertEquals(
            listOf(user("old"), history[1], user("new")),
            AIMessageManager.limitImageLinksInChatHistory(history, 0)
        )
    }

    @Test
    fun summaryDoesNotResurrectOldImageLinks() {
        val summary = PromptTurn(PromptTurnKind.SUMMARY, "summary ${image("old")}")
        val current = user(image("current"))
        val result = AIMessageManager.limitImageLinksInChatHistory(
            listOf(summary, current), keepLastUserImageTurns = null
        )
        assertEquals(listOf(summary.copy(content = "summary"), current), result)
    }

    @Test
    fun toolImageAfterSummaryDoesNotNeedAPrecedingUserTurn() {
        val history = listOf(
            PromptTurn(PromptTurnKind.SUMMARY, "summary"),
            PromptTurn(PromptTurnKind.TOOL_RESULT, image("screenshot")),
            user("next")
        )
        assertEquals(history, AIMessageManager.limitImageLinksInChatHistory(history, null))
    }
}
