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

    private fun bar() = IntArray(64 * 96).apply { fill(255, 8 * 64, 13 * 64) }
    private fun hint() = bar().apply { fill(90, 10 * 64 + 19, 10 * 64 + 32) }
    private fun mask(frame: IntArray) = SearchTapGuard.withoutRotatingText(bar(), frame, field, anchor)

    @Test fun rotatingHintDoesNotChangeBaseline() {
        val frame = hint()
        assertEquals("target changed", FrameMotion().check(bar(), frame, field))
        assertArrayEquals(bar(), mask(frame))
        assertArrayEquals(hint(), frame)
    }
    @Test fun missingOrMovedEdges() {
        assertNull(SearchTapGuard.withoutRotatingText(IntArray(6144), IntArray(6144), field, anchor))
        for (row in listOf(7, 8, 12, 13)) assertNull(mask(hint().apply { this[row * 64 + 23] = 80 }))
        assertNull(mask(IntArray(8)))
    }
    @Test fun buttonIconAndDenseChanges() {
        for (col in listOf(2, 7, 48, 54, 61)) assertNull(mask(hint().apply { this[640 + col] = 0 }))
        assertNull(mask(hint().apply { fill(0, 650, 681) }))
        assertNull(SearchTapGuard.withoutRotatingText(bar(), hint(), field, anchor.copy(text = "领奖")))
    }
    @Test fun unrelatedPopupSurvivesMask() {
        val popup = hint().apply { fill(255, 1950, 2600) }
        val filtered = requireNotNull(mask(popup))
        assertNotNull(FrameMotion().check(bar(), filtered, field))
    }
}
