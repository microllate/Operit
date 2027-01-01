package com.ai.assistance.operit.data.repository

/** Score against the summary boundary, not wall time: cursors must survive a day change. */
internal class HistoryRanking(query: String, private val boundary: Long, private val project: String?) {
    private val search = HistoryQuery(query)
    val anchor = search.anchor
    private val browse = query == "*"
    private val diagnostics = failure.containsMatchIn(query)
    private val searchingSearch = query.contains("search_chat_history", ignoreCase = true)
    data class Candidate(val score: Int, val snippet: String)

    fun scoreCeiling(timestamp: Long): Int {
        if (browse) return 100
        val days = (boundary - timestamp).coerceAtLeast(0L) / 86_400_000L
        return 100 - days.coerceAtMost(6L).toInt()
    }

    fun select(source: String, timestamp: Long): Candidate? {
        if (browse) {
            val preview = HistoryText.render(source, brief = true)
            return if (preview.isBlank()) null else Candidate(100, HistoryText.snippet(preview, 0, 0))
        }
        val blocks = mutableListOf<HistoryText.Block>()
        val text = HistoryText.render(source, brief = false, blocks = blocks)
        val age = 100 - scoreCeiling(timestamp)
        var best: Candidate? = null
        fun consider(part: String, quality: Int, companionText: String = "") {
            val match = search.match(part) ?: return
            val excerpt = HistoryText.snippet(part, match.start, match.end)
            val related = !project.isNullOrBlank() && project.length >= 3 &&
                (excerpt.contains(project, true) || companionText.contains(project, true))
            val score = (match.score - age + quality - (if (related || project.isNullOrBlank()) 0 else 3)).coerceIn(0, 100)
            if (score <= (best?.score ?: -1)) return
            val hint = if (companionText.isEmpty() || excerpt.length > 275) "" else "\n" + HistoryText.snippet(companionText, 0, 0)
            best = Candidate(score, excerpt + hint)
        }
        // Match each action separately so an earlier failed attempt cannot mask a later success.
        var pos = 0
        for ((i, block) in blocks.withIndex()) {
            if (pos < block.start) consider(text.substring(pos, block.start), 0)
            val adjacent = blocks.getOrNull(if (block.result) i - 1 else i + 1)
            val peer = adjacent?.takeIf {
                it.result != block.result && paired(block, it) &&
                    text.substring(minOf(it.end, block.end), maxOf(it.start, block.start)).isBlank()
            }
            val outcome = if (block.result) block else peer
            val status = outcome?.let { statusAttr.find(it.attrs)?.groupValues?.get(1)?.lowercase() }
            val quality = when {
                !searchingSearch && "search_chat_history" in block.attrs -> -35
                status == "success" || status == "ok" -> if (diagnostics) -4 else 0
                status == "error" || status == "failed" || status == "failure" -> if (diagnostics) 0 else -16
                else -> -5
            }
            val companionText = if (peer == null) "" else text.substring(peer.start, minOf(peer.end, peer.start + 202))
            consider(text.substring(block.start, block.end), quality, companionText)
            if (!block.result && peer != null && (best?.score ?: -1) < 100 - age + quality) {
                consider(text.substring(block.start, peer.end), quality)
            }
            pos = block.end
        }
        if (pos < text.length) consider(text.substring(pos), 0)
        // Preserve AND/wildcard matches spanning multiple calls without promoting scattered log hits.
        if (blocks.isNotEmpty() && best == null) consider(text, -24)
        return best
    }

    private fun paired(a: HistoryText.Block, b: HistoryText.Block): Boolean {
        val name = nameAttr.find(a.attrs)?.groupValues?.get(1) ?: return false
        if (name != nameAttr.find(b.attrs)?.groupValues?.get(1)) return false
        val left = idAttr.find(a.attrs)?.groupValues?.get(1)
        val right = idAttr.find(b.attrs)?.groupValues?.get(1)
        return left == null || right == null || left == right
    }

    companion object {
        private val nameAttr = Regex("""\bname\s*=\s*["']([^"']+)["']""")
        private val idAttr = Regex("""\b(?:codex_call_id|call_id)\s*=\s*["']([^"']+)["']""")
        private val statusAttr = Regex("""\bstatus\s*=\s*["']([^"']+)["']""")
        private val failure = Regex("失败|报错|错误|异常|故障|error|fail|exception|denied", RegexOption.IGNORE_CASE)
    }
}
