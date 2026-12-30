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

    fun rejection(point: Pair<Int, Int>, labels: List<Label>): String? {
        val (x, y) = point
        if (x !in 140..740 || y !in 30..260) return "outside search field corridor"
        if (labels.any { isRisk(it.text) && x in it.left-36..it.right+36 &&
                y in it.top-32..it.bottom+32 }) return "near unrelated action"
        val anchor = labels.singleOrNull {
            isButton(it.text) && it.left >= 670 && it.right <= 1000 &&
                it.right - it.left in 20..300 && it.bottom - it.top in 6..70 &&
                it.top >= 15 && it.bottom <= 290
        } ?: return "missing or ambiguous search button"
        if (x >= anchor.left - 35) return "near submit button"
        val radius = ((anchor.bottom - anchor.top) / 2 + 4).coerceIn(10, 22)
        if (abs(y - (anchor.top + anchor.bottom) / 2) > radius) return "different row"
        return null
    }
}
