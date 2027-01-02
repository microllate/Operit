package com.ai.assistance.operit.core.tools.agent

import org.junit.Assert.*
import org.junit.Test

class FrameMotionTest {
    private val base = IntArray(64 * 96)
    private val banner = base.clone().apply { fill(255, 2048, 2560) }
    private val tap = 500 to 120
    private val motion = FrameMotion()

    private fun cycle() {
        motion.observe(base, banner)
        motion.observe(banner, base)
    }

    @Test fun repeatedBannerAwayFromTarget() {
        cycle()
        assertNull(motion.check(base, banner, tap))
        assertNull(motion.check(base, banner, 240 to 690))
    }

    @Test fun staticAndOneOffChanges() {
        assertNull(motion.check(base, base, tap))
        motion.observe(base, banner)
        motion.observe(banner, banner)
        assertNotNull(motion.check(base, banner, tap))
    }

    @Test fun fadeInIsNotRecurring() {
        val middle = base.clone().apply { fill(100, 2048, 2560) }
        motion.observe(base, middle)
        motion.observe(middle, banner)
        assertNotNull(motion.check(base, banner, tap))
    }

    @Test fun motionAtTapBlocked() {
        cycle()
        assertEquals("target changed", motion.check(base, banner, 500 to 380))
        assertEquals("target changed", motion.check(base, banner.clone().apply { this[11*64+32] = 255 }, tap))
    }

    @Test fun newDialogAndNavigationBlocked() {
        cycle()
        assertNotNull(motion.check(base, banner.clone().apply { fill(255, 3000, 3400) }, tap))
        assertNotNull(motion.check(base, banner.clone().apply { this[lastIndex] = 255 }, tap))
    }

    @Test fun broadMotionBlocked() {
        val page = base.clone().apply { fill(255, 2048, 4608) }
        motion.observe(base, page)
        motion.observe(page, base)
        assertNotNull(motion.check(base, page, tap))
        assertNotNull(motion.check(base, banner, tap))
    }

    @Test fun historyIsIsolated() {
        cycle()
        assertNotNull(FrameMotion().check(base, banner, tap))
        assertNotNull(motion.check(base, IntArray(2), tap))
    }

    @Test fun coordinates() {
        assertEquals(tap, FrameMotion.point("[500, 120]"))
        assertEquals(tap, FrameMotion.point("500,120"))
        for (value in listOf("-1,20", "1000,25", "10,1000", "10,2,3", "", "[10,90")) {
            assertNull(FrameMotion.point(value))
        }
    }
}
