package com.ai.assistance.operit.core.tools.agent

import org.junit.Assert.*
import org.junit.Test

class SearchRouteTest {
    private val button = SearchTapGuard.Label("搜索", 810, 93, 915, 117)
    private val hint = SearchTapGuard.Label("手机支架", 200, 93, 500, 117)
    private val labels = listOf(button, hint)
    private val base = IntArray(6144)
    private val frame = base.copyOf().apply { this[660] = 255 }
    private fun masked(after: List<SearchTapGuard.Label>) =
        SearchRoute.normalize(base, frame, 460 to 105, labels, after)

    @Test fun explicitQueryOnly() {
        assertTrue(SearchRoute.requested("打开淘宝，搜索“手机支架”，上滑", "手机支架"))
        assertFalse(SearchRoute.requested("不要搜索手机支架", "手机支架"))
        assertFalse(SearchRoute.requested("搜索手机支架，不要提交", "手机支架"))
        assertFalse(SearchRoute.requested("搜索手机支架", "手机"))
    }
    @Test fun changingHint() {
        assertArrayEquals(base, masked(listOf(button, hint.copy(text = "平板支架"))))
        assertEquals(255, frame[660])
    }
    @Test fun rejectMotionAndRisks() {
        assertNull(masked(listOf(button.copy(left = 770), hint)))
        assertNull(masked(listOf(button, hint.copy(text = "领奖"))))
        frame[695] = 255
        assertNull(masked(labels))
    }
    @Test fun verifySubmit() {
        assertEquals(button, SearchRoute.submit(labels, hint.text))
        assertNull(SearchRoute.submit(labels, "手机"))
        assertNull(SearchRoute.submit(labels + button, hint.text))
        assertNull(SearchRoute.submit(labels + button.copy(text = "支付"), hint.text))
        assertNull(SearchRoute.submit(listOf(button, hint.copy(top = 200, bottom = 222)), hint.text))
    }
}
