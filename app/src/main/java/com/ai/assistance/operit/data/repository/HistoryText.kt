package com.ai.assistance.operit.data.repository

import com.ai.assistance.operit.util.ChatMarkupRegex

/** Read-only projections of visible content, after provider metadata and thinking are removed. */
internal object HistoryText {
    private val tool = Regex(
        """<(${ChatMarkupRegex.TOOL_RESULT_TAG_NAME_REGEX_SOURCE}|${ChatMarkupRegex.TOOL_TAG_NAME_REGEX_SOURCE})\b([^>]*+)>""",
        RegexOption.IGNORE_CASE
    )
    private val param = Regex("""<param\s+name\s*=\s*["']([^"']+)["']\s*>""", RegexOption.IGNORE_CASE)
    private val lineGap = Regex("""\n(?:[ \t]*+\n)++""")
    private const val workspace = "<workspace_attachment>当前对话已附着工作区。</workspace_attachment>"
    private val resultSeparator = Regex("""</content>\s*<error>""")

    private fun unwrapResult(body: String): String = when {
        body.startsWith("<content>") && body.endsWith("</content>") -> body.removeSurrounding("<content>", "</content>")
        body.startsWith("<error>") && body.endsWith("</error>") -> "错误: " + body.removeSurrounding("<error>", "</error>")
        body.startsWith("<content>") && body.endsWith("</error>") && resultSeparator.containsMatchIn(body) ->
            body.removeSurrounding("<content>", "</error>").replaceFirst(resultSeparator, "\n错误: ")
        else -> body
    }

    // Scan opening tags once. A truncated tool must never swallow the rest of a reply.
    data class Block(val start: Int, val end: Int, val result: Boolean, val attrs: String)

    fun render(source: String, brief: Boolean, blocks: MutableList<Block>? = null): String {
        val text = if (brief) source.replace(workspace, "") else source
        if (!text.contains("<tool", ignoreCase = true)) return if (brief) text.replace(lineGap, "\n").trim() else text
        val narrative = StringBuilder()
        val out = if (brief) StringBuilder() else narrative
        var start = 0
        while (true) {
            val open = tool.find(text, start) ?: break
            narrative.append(text, start, open.range.first)
            if (brief) narrative.append('\n')
            val tag = open.groupValues[1]
            val attrs = open.groupValues[2].trim()
            val result = ChatMarkupRegex.isToolResultTagName(tag)
            start = open.range.last + 1
            val close = "</$tag>"
            val end = if (attrs.endsWith('/')) -1 else text.indexOf(close, start, ignoreCase = true)
            val label = if (result) "结果" else "调用"
            val info = attrs.removeSuffix("/").trim()
            val blockStart = out.length
            out.append("\n[$label")
            if (info.isNotEmpty()) out.append(' ').append(info)
            out.append(']')
            if (end >= 0) {
                val body = text.substring(start, end).trim()
                val value = if (result) {
                    unwrapResult(body)
                } else {
                    param.replace(body) { "\n${it.groupValues[1]}=" }.replace("</param>", "").trimStart()
                }
                out.append(' ')
                if (brief && value.length > 96) out.append(slice(value, 0, 96)).append('…')
                else out.append(value)
                start = end + close.length
            }
            blocks?.add(Block(blockStart, out.length, result, info))
            out.append('\n')
        }
        narrative.append(text, start, text.length)
        if (blocks != null) return narrative.toString() // Preserve offsets in the full projection.
        if (!brief) return narrative.toString().trim()
        return narrative.append(out).toString().replace(lineGap, "\n").trim()
    }

    private fun slice(text: String, from: Int, to: Int): String {
        val left = if (from > 0 && text.getOrNull(from)?.isLowSurrogate() == true) from - 1 else from
        val right = if (text.getOrNull(to)?.isLowSurrogate() == true) to + 1 else to
        return text.substring(left, right)
    }

    fun snippet(text: String, start: Int, end: Int): String {
        val left = maxOf(0, start - 120)
        val right = minOf(text.length, end + 200)
        val excerpt = if (right - left <= 480) slice(text, left, right) else
            slice(text, left, left + 240) + " … " + slice(text, right - 240, right)
        return excerpt.replace(lineGap, "\n").trim()
    }
}
