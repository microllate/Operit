package com.ai.assistance.operit.core.tools.agent

import kotlin.math.abs

/** Normalized virtual-display coordinates. Evidence can veto a tap, never redirect it. */
internal object SearchTapGuard {
    data class Label(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)
    private val danger = Regex("签到|打卡|领奖|领取|红包|支付|下单|购买|授权|sign in|claim|reward|buy now", RegexOption.IGNORE_CASE)
    private val search = Regex("搜索|搜一搜|搜商品|search", RegexOption.IGNORE_CASE)
    fun isButton(text: String) = search.matches(text.trim())
    fun isRisk(text: String) = danger.containsMatchIn(text)
    fun searchTask(task: String) = Regex("搜索|搜一搜|搜商品|\\bsearch\\b", RegexOption.IGNORE_CASE).containsMatchIn(task)

    fun button(labels: List<Label>): Label? = labels.singleOrNull {
        isButton(it.text) && it.left >= 670 && it.right <= 1000 &&
            it.right - it.left in 20..300 && it.bottom - it.top in 6..70 &&
            it.top >= 15 && it.bottom <= 290
    }

    fun rejection(point: Pair<Int, Int>, labels: List<Label>): String? {
        val (x, y) = point
        if (x !in 140..740 || y !in 30..260) return "outside search field corridor"
        if (labels.any { isRisk(it.text) && x in it.left-36..it.right+36 &&
                y in it.top-32..it.bottom+32 }) return "near unrelated action"
        val anchor = button(labels) ?: return "missing or ambiguous search button"
        if (x >= anchor.left - 35) return "near submit button"
        val radius = ((anchor.bottom - anchor.top) / 2 + 4).coerceIn(10, 22)
        if (abs(y - (anchor.top + anchor.bottom) / 2) > radius) return "different row"
        return null
    }

    // Only a verified search row can use this fallback. Never replace the session baseline.
    // Locate two long, unchanged horizontal edges in the 64x96 decoder samples, then
    // discount sparse glyph changes inside them. The submit area and margins stay protected.
    fun withoutRotatingText(base: IntArray, frame: IntArray, point: Pair<Int, Int>, anchor: Label): IntArray? {
        if (base.size != 64 * 96 || frame.size != base.size || rejection(point, listOf(anchor)) != null) return null
        val center = (anchor.top + anchor.bottom) * 96 / 2000
        val left = 9
        val right = anchor.left * 64 / 1000 - 4
        val x = point.first * 64 / 1000
        val y = point.second * 96 / 1000
        if (x !in left until right || center !in 3..26) return null
        fun edge(row: Int, direction: Int): Boolean {
            if (row !in 1..94) return false
            var support = 0
            for (col in left until right) {
                val i = row * 64 + col
                val outside = i + direction * 64
                if (FrameMotion.changed(base[i], frame[i]) || FrameMotion.changed(base[outside], frame[outside])) return false
                if (FrameMotion.changed(base[i], base[outside]) && FrameMotion.changed(frame[i], frame[outside])) support++
            }
            return support * 3 >= (right - left) * 2
        }
        val top = (1..4).map { center - it }.firstOrNull { edge(it, -1) } ?: return null
        val bottom = (1..4).map { center + it }.firstOrNull { edge(it, 1) } ?: return null
        if (y !in (top + 1) until bottom || bottom - top !in 3..7) return null
        val masked = frame.copyOf()
        var count = 0
        val width = right - left
        for (row in (top - 1)..(bottom + 1)) {
            var lineChanges = 0
            for (col in 0 until 64) {
                val i = row * 64 + col
                if (!FrameMotion.changed(base[i], frame[i])) continue
                if (col !in left until right || row <= top || row >= bottom || abs(row - center) > 1) return null
                if (++lineChanges * 2 > width || ++count > width) return null
                masked[i] = base[i]
            }
        }
        return masked.takeIf { count > 0 }
    }
}
