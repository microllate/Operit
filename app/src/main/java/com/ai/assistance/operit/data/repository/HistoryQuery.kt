package com.ai.assistance.operit.data.repository

import com.ai.assistance.operit.util.TextSegmenter

internal class HistoryQuery(private val query: String) {
    data class Match(val score: Int, val start: Int, val end: Int)

    // OR of AND groups. Ordered literal pieces avoid regex backtracking on long messages.
    private val groups = query.split('|').map { branch ->
        branch.trim().replace(Regex("\\s*\\*+\\s*"), "*").split(Regex("\\s+")).filter(String::isNotEmpty).distinct().map { term ->
            term.split('*').filter(String::isNotEmpty)
        }
    }.distinct()
    private val words = if ('|' !in query && groups.size == 1 && groups.first().size == 1 && '*' !in query &&
        query.length >= 5 && query.any { it in '\u4e00'..'\u9fff' }) {
        TextSegmenter.segment(query).filter { word ->
            word.any { it.isLetterOrDigit() } && word !in stopWords && word != query
        }.distinct().take(32)
    } else emptyList()

    // Only narrow the SQL scan when every hit must contain this literal.
    val anchor = if (words.isEmpty()) groups.singleOrNull()?.flatten()
        ?.maxByOrNull { it.length }.orEmpty() else ""

    fun match(text: String): Match? {
        if (query == "*") return Match(100, 0, 0)
        if (groups.size > 1 && groups.all { it.size == 1 && it.first().size == 1 }) {
            val matches = groups.mapNotNull { matchGroup(text, it) }
            if (matches.isEmpty()) return null
            val start = matches.minOf { it.start }
            val end = matches.maxOf { it.end }
            val coverage = 50 + 50 * matches.size / groups.size
            return Match(coverage - minOf(24, (end - start) / 24), start, end)
        }
        if ('|' !in query && '*' !in query) {
            val exact = text.indexOf(query, ignoreCase = true)
            if (exact >= 0) return Match(100, exact, exact + query.length)
        }
        if (words.isNotEmpty()) {
            val found = words.mapNotNull { word ->
                val at = text.indexOf(word, ignoreCase = true)
                if (at < 0) null else at to at + word.length
            }
            if (found.size * 2 < words.size) return null
            return Match(80 * found.size / words.size, found.minOf { it.first }, found.maxOf { it.second })
        }
        return groups.mapNotNull { group -> matchGroup(text, group) }.maxByOrNull { it.score }
    }

    private fun matchGroup(text: String, group: List<List<String>>): Match? {
        var start = text.length
        var end = 0
        for (pieces in group) {
            var offset = 0
            for (piece in pieces) {
                val at = text.indexOf(piece, offset, ignoreCase = true)
                if (at < 0) return null
                start = minOf(start, at)
                offset = at + piece.length
            }
            end = maxOf(end, offset)
        }
        val width = end - start
        return Match(90 - minOf(40, width / 10), start, end)
    }

    companion object {
        private val stopWords = setOf("之前", "上次", "我们", "多少", "什么", "怎么", "如何", "请问", "一下", "有没有", "时候", "为什么", "那个", "这个")
    }
}
