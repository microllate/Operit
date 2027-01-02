package com.ai.assistance.operit.data.repository

import org.junit.Assert.*
import org.junit.Test

class HistoryRankingTest {
    private val day = 86_400_000L
    private fun rank(query: String) = HistoryRanking(query, 10 * day, "Operit")
    private fun action(command: String, status: String, log: String) =
        """<tool name="shell"><param name="command">$command</param></tool><tool_result name="shell" status="$status"><content>$log</content></tool_result>"""

    @Test fun preferSuccessfulRetryAndKeepDiagnostics() {
        val source = action("artifact old", "error", "denied") + action("artifact new", "success", "saved")
        val hit = rank("artifact").select(source, 10 * day)!!
        assertTrue("new" in hit.snippet && "saved" in hit.snippet)
        assertFalse("old" in hit.snippet)
        assertTrue("old" in rank("denied").select(source, 10 * day)!!.snippet)
        assertNotNull(rank("artifact saved").select(source, day))
    }

    @Test fun preferLocalEvidenceToScatteredTermsAndSearchEchoes() {
        val search = rank("artifact|下载到")
        val local = search.select("artifact 下载到", day)!!
        val far = search.select("artifact" + "x".repeat(900) + "下载到", day)!!
        val echo = search.select("""<tool name="search_chat_history">artifact|下载到</tool>""", day)!!
        assertTrue(local.score > far.score && local.score > echo.score)
    }

    @Test fun projectAndTimeBreakTiesWithoutHidingOldLogs() {
        val search = rank("apk")
        val recent = search.select("Operit apk", 10 * day)!!
        assertTrue(recent.score > search.select("other apk", 10 * day)!!.score)
        assertTrue(recent.score > search.select("Operit apk", day)!!.score)
        assertNotNull(search.select(action("build", "success", "x".repeat(800) + "apk"), day))
        assertEquals(100, rank("*").select("old", day)!!.score)
    }
}
