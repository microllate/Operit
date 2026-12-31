package com.ai.assistance.operit.core.tools.agent

import com.ai.assistance.operit.core.tools.agent.SearchTapGuard.Label
import kotlin.math.abs

/** One virtual search. Store observations, never a reusable absolute tap or a screenshot. */
internal object SearchRoute {
    private val noSubmit = Regex("不要|禁止|无需|别|不必|只输入|仅输入|do not|don't|without|never", RegexOption.IGNORE_CASE)
    private val request = Regex("""(?:搜索|搜一搜|搜商品|\bsearch(?: for)?\b)\s*[:：]?\s*[“「《"']?$""", RegexOption.IGNORE_CASE)

    fun requested(task: String, query: String): Boolean {
        if (query.length !in 2..48 || query.isBlank() || query.any { it.isISOControl() } ||
            SearchTapGuard.isRisk(query)) return false
        return task.split('，', '。', '；', ';', '\n').any { clause ->
            val pos = clause.indexOf(query)
            pos >= 0 && !noSubmit.containsMatchIn(clause) && request.containsMatchIn(clause.substring(0, pos)) &&
                clause.substring(pos + query.length).trim().trim('”', '」', '》', '"', '\'').isEmpty()
        } && !Regex("不要提交|禁止提交|不提交|只输入|仅输入|do not submit|don't submit", RegexOption.IGNORE_CASE).containsMatchIn(task)
    }

    fun sameButton(a: Label, b: Label) = a.text.trim() == b.text.trim() &&
        abs(a.left - b.left) <= 10 && abs(a.right - b.right) <= 10 &&
        abs(a.top - b.top) <= 5 && abs(a.bottom - b.bottom) <= 5

    private fun inField(label: Label, button: Label) = label.left >= 110 &&
        label.left < label.right && label.right < button.left - 25 &&
        label.bottom - label.top in 6..42 &&
        abs(label.top + label.bottom - button.top - button.bottom) <= 16

    // Only neutralize sparse changes covered by recognized hint glyphs. Preserve all
    // unrelated pixels for FrameMotion, including any overlay outside the input.
    fun normalize(base: IntArray, live: IntArray, point: Pair<Int, Int>,
                  before: List<Label>, after: List<Label>): IntArray? {
        if (base.size != 6144 || live.size != base.size) return null
        val a = SearchTapGuard.button(before) ?: return null
        val b = SearchTapGuard.button(after) ?: return null
        if (!sameButton(a, b) || SearchTapGuard.rejection(point, before) != null ||
            SearchTapGuard.rejection(point, after) != null) return null
        val hints = before.filter { inField(it, a) } + after.filter { inField(it, b) }
        if (hints.isEmpty() || hints.any { SearchTapGuard.isRisk(it.text) }) return null
        val out = live.copyOf()
        var changes = 0
        for (row in 0 until 32) {
            val y = (2 * row + 1) * 1000 / 192
            if (abs(2 * y - b.top - b.bottom) > 50) continue
            var count = 0
            for (col in 0 until 64) {
                val i = row * 64 + col
                if (!FrameMotion.changed(base[i], live[i])) continue
                val x = (2 * col + 1) * 1000 / 128
                if (x !in 140 until b.left - 35 || hints.none {
                        x in it.left-8..it.right+8 && y in it.top-5..it.bottom+5
                    }) return null
                if (++count > 16 || ++changes > 32) return null
                out[i] = base[i]
            }
        }
        return out.takeIf { changes > 0 }
    }

    fun submit(labels: List<Label>, query: String): Label? {
        val button = SearchTapGuard.button(labels) ?: return null
        if (query.isBlank() || labels.count { inField(it, button) && it.text.trim() == query } != 1) return null
        if (labels.any { it != button && it.right >= button.left - 20 && it.left <= button.right + 20 &&
                it.bottom >= button.top - 12 && it.top <= button.bottom + 12 }) return null
        return button
    }
}
