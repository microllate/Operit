package com.ai.assistance.operit.data.repository

import org.junit.Assert.*
import org.junit.Test

class HistoryTextTest {
    private val call = """<tool_A1 name="read"><param name="path">/sdcard/a</param></tool_A1>"""
    private val log = "x".repeat(500) + "needle"
    private val result = """<tool_result_X9 name="read" status="ok"><content>$log</content></tool_result_X9>"""

    @Test fun compactPreviewPutsAnswerFirst() {
        val preview = HistoryText.render("$call$result\n \n\n已完成", true)
        assertTrue(preview.startsWith("已完成"))
        assertTrue("path=/sdcard/a" in preview && "status=\"ok\"" in preview)
        assertFalse("needle" in preview || "<tool" in preview || "\n\n" in preview)
    }

    @Test fun expandedLogIsOrderedAndSearchable() {
        val full = HistoryText.render("$call$result\n已完成", false)
        assertTrue(full.indexOf("path=") in 0 until full.indexOf(log))
        assertTrue(full.endsWith("已完成"))
        val at = full.indexOf("needle")
        assertTrue("needle" in HistoryText.snippet(full, at, at + 6))
    }

    @Test fun errorAndSelfClosingCall() {
        val full = HistoryText.render("<tool name='check'/><tool_result><content>partial</content>\n<error>failed</error></tool_result>", false)
        assertTrue("check" in full && "partial\n错误: failed" in full)
    }

    @Test fun preservePayloadAndIncompleteReply() {
        val body = "a\n\n  b\\n<xml/>"
        assertTrue(body in HistoryText.render("<tool_result><content>$body</content></tool_result>", false))
        assertTrue(HistoryText.render("<tool_Z>unfinished", true).contains("unfinished"))
    }

    @Test fun plainTextAndWorkspace() {
        val text = "hello\n\n<workspace_attachment>当前对话已附着工作区。</workspace_attachment>"
        assertEquals("hello", HistoryText.render(text, true))
        assertEquals(text, HistoryText.render(text, false))
    }

    @Test fun safeEmojiCut() {
        val text = "a".repeat(199) + "😃tail"
        assertTrue(HistoryText.snippet(text, 0, 0).endsWith("😃"))
    }
}
