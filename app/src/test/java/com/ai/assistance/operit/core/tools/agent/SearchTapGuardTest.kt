package com.ai.assistance.operit.core.tools.agent

import org.junit.Assert.*
import org.junit.Test

class SearchTapGuardTest {
    private val anchor = SearchTapGuard.Label("搜索", 810, 93, 915, 117)
    private val field = 460 to 105
    private fun blocked(x: Int, y: Int) = SearchTapGuard.rejection(x to y, listOf(anchor)) != null

    @Test fun validInput() {
        assertFalse(blocked(460, 105))
        assertNull(SearchTapGuard.rejection(field, listOf(anchor.copy(text = "Search"))))
    }
    @Test fun rejectActivityAndSubmit() {
        assertTrue(blocked(65, 105))
        assertTrue(blocked(860, 105))
        assertTrue(blocked(460, 173))
        assertTrue(blocked(460, 38))
    }
    @Test fun refuseUncertainEvidence() {
        assertNotNull(SearchTapGuard.rejection(field, emptyList()))
        assertNotNull(SearchTapGuard.rejection(field, listOf(anchor, anchor)))
        assertNotNull(SearchTapGuard.rejection(field, listOf(anchor.copy(text = "热门搜索"))))
    }
    @Test fun rejectNearbyRisks() {
        for (text in listOf("打卡", "领奖", "购买", "支付", "授权", "Claim")) {
            val risk = anchor.copy(text = text, left = 410, right = 490)
            assertNotNull(SearchTapGuard.rejection(field, listOf(anchor, risk)))
            assertNull(SearchTapGuard.rejection(field, listOf(anchor, risk.copy(top = 220, bottom = 245))))
        }
    }
    @Test fun scope() {
        assertTrue(SearchTapGuard.searchTask("搜索手机支架"))
        assertTrue(SearchTapGuard.searchTask("Search for holders"))
        assertFalse(SearchTapGuard.searchTask("research"))
        assertFalse(SearchTapGuard.searchTask("打开设置"))
    }
}
