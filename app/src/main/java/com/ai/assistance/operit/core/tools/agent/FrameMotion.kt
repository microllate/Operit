package com.ai.assistance.operit.core.tools.agent

import kotlin.math.abs

// Per-observation history only. Never learn from the frame being authorized.
internal class FrameMotion {
    private val hits = IntArray(16 * 24)
    private val previousDelta = IntArray(64 * 96)
    private val reversed = BooleanArray(hits.size)
    private fun tile(i: Int) = (i / 256) * 16 + (i % 64) / 4

    fun observe(a: IntArray, b: IntArray) {
        val counts = IntArray(hits.size)
        for (i in a.indices) {
            if (!changed(a[i], b[i])) continue
            val cell = tile(i)
            counts[cell]++
            // A single fade-in can span multiple samples. Require an actual reversal.
            val delta = intensity(b[i]) - intensity(a[i])
            if (abs(delta) > 24) {
                if (delta * previousDelta[i] < 0) reversed[cell] = true
                previousDelta[i] = delta
            }
        }
        for (i in counts.indices) if (counts[i] >= 3) hits[i]++
    }

    // Never classify a persistent, one-off transition as animation. Reject broad changes,
    // new clusters, the navigation strip and any motion immediately around the intended tap.
    fun check(a: IntArray, b: IntArray, point: Pair<Int, Int>): String? {
        if (a.size != 64 * 96 || b.size != a.size) return "size"
        val x = point.first * 64 / 1000
        val y = point.second * 96 / 1000
        var moving = 0
        var unknown = 0
        for (i in a.indices) {
            if (!changed(a[i], b[i])) continue
            val row = i / 64
            if (abs(row - y) <= 8 && abs(i % 64 - x) <= 10) return "target changed"
            if (row >= 88) return "navigation changed"
            val cell = tile(i)
            if ((hits[cell] < 2 || !reversed[cell]) && ++unknown >= 10) return "unseen change"
            if (++moving > 1024) return "large change"
        }
        if (moving >= 10 && hits.count { it >= 2 } > 96) return "unstable page"
        return null
    }

    companion object {
        private val coordinates = Regex("""([0-9]{1,3})\s*,\s*([0-9]{1,3})""")
        fun point(value: String): Pair<Int, Int>? {
            val match = coordinates.matchEntire(value.trim().removeSurrounding("[", "]").trim()) ?: return null
            val (x, y) = match.destructured
            return x.toInt() to y.toInt()
        }

        private fun intensity(color: Int) = (color and 255) + ((color shr 8) and 255) + ((color shr 16) and 255)

        fun changed(x: Int, y: Int) = abs((x and 255) - (y and 255)) > 24 ||
            abs(((x shr 8) and 255) - ((y shr 8) and 255)) > 24 ||
            abs(((x shr 16) and 255) - ((y shr 16) and 255)) > 24
    }
}
