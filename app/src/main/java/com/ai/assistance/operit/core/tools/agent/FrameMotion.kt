package com.ai.assistance.operit.core.tools.agent

import kotlin.math.abs

// Per-observation history only. Never learn from the frame being authorized.
internal class FrameMotion {
    private val hits = IntArray(16 * 24)
    private fun tile(i: Int) = (i / 256) * 16 + (i % 64) / 4

    fun observe(a: IntArray, b: IntArray) {
        val counts = IntArray(hits.size)
        for (i in a.indices) if (changed(a[i], b[i])) counts[tile(i)]++
        for (i in counts.indices) if (counts[i] >= 3) hits[i]++
    }

    // Only a stationary header tap may tolerate previously animated content below it.
    fun headerMatches(a: IntArray, b: IntArray): Boolean {
        if (hits.count { it >= 2 } !in 1..48) return false
        var moving = 0
        for (i in a.indices) {
            if (!changed(a[i], b[i])) continue
            if (i < 64 * 28 || i >= 64 * 88 || hits[tile(i)] < 2 || ++moving > 512) return false
        }
        return true
    }

    companion object {
        private val headerPoint = Regex("""[0-9]{1,3}\s*,\s*(?:[3-9][0-9]|1[0-7][0-9])""")
        fun isHeaderPoint(value: String) = headerPoint.matches(value.trim().removeSurrounding("[", "]").trim())

        fun changed(x: Int, y: Int) = abs((x and 255) - (y and 255)) > 24 ||
            abs(((x shr 8) and 255) - ((y shr 8) and 255)) > 24 ||
            abs(((x shr 16) and 255) - ((y shr 16) and 255)) > 24
    }
}
