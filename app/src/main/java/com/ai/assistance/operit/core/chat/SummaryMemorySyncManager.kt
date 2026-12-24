package com.ai.assistance.operit.core.chat

import android.content.Context
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.repository.MemoryRepository
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Stores conversation summaries as individual issue memories in the workspace folder. */
internal class SummaryMemorySyncManager(private val context: Context, private val spaceId: String) {
    data class Issue(
        val key: String,
        val title: String,
        val keywords: List<String>,
        val goal: String,
        val progress: String,
        val result: String,
        val next: String
    ) {
        fun toMarkdown(): String = buildString {
            appendLine("### ${title.replace('\n', ' ')}")
            appendLine("问题编号：$key")
            appendLine("关键词：${keywords.joinToString("、")}")
            appendLine("【用户目标】$goal")
            appendLine("【任务过程】$progress")
            appendLine("【完成项目】$result")
            append("【下一步策略】$next")
        }
    }

    companion object {
        internal fun workspaceFolder(workspacePath: String): String {
            val path = workspacePath.trim().trimEnd('/', '\\')
            val name = path.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "workspace" }.replace("/", "_").replace("\\", "_")
            return "工作区/$name-${digest(path).take(12)}"
        }

        private fun digest(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        private val issueKeyPattern = Regex("[a-z0-9][a-z0-9_-]{0,63}")

        fun issueTag(key: String): String? =
            key.trim().takeIf(issueKeyPattern::matches)?.let { "问题:$it" }

        const val CHAT_SUMMARY_ROOT = "对话摘要"

        fun chatFolder(chatId: String): String {
            require(chatId.isNotBlank())
            return "$CHAT_SUMMARY_ROOT/${digest(chatId).take(16)}"
        }

        // Only edit one trailing delimiter after the final string. Never rewrite quoted content.
        internal fun normalizeIssueTail(json: String): String {
            val end = json.lastIndexOf('"')
            if (end < 0) return json
            val tail = json.substring(end + 1).filterNot { it.isWhitespace() }
            val expected = "}]}"
            if (tail == expected || tail == "]}]}" || tail.any { it != '}' && it != ']' }) return json
            val (longer, shorter) = if (tail.length > expected.length) tail to expected else expected to tail
            if (longer.length != shorter.length + 1 ||
                longer.indices.none { longer.removeRange(it, it + 1) == shorter }) return json
            return json.substring(0, end + 1) + expected
        }

        fun parseIssues(response: String): List<Issue> {
            val json = response.trim().removePrefix("```json").removePrefix("```")
                .removeSuffix("```").trim()
            val reader = org.json.JSONTokener(normalizeIssueTail(json))
            val array = JSONObject(reader).getJSONArray("issues")
            require(reader.nextClean().code == 0) { "Unexpected text after issue summary" }
            require(array.length() in 1..30) { "Expected 1–30 issue summaries" }
            return List(array.length()) { index ->
                val item = array.getJSONObject(index)
                val key = item.getString("key").trim()
                val title = item.getString("title").trim()
                require(issueTag(key) != null && title.isNotBlank())
                val terms: JSONArray = item.getJSONArray("keywords")
                val keywords = List(terms.length().coerceAtMost(8)) { terms.getString(it).trim().take(80) }
                    .filter { it.isNotBlank() }.distinct()
                Issue(key, title.take(140), keywords, item.getString("goal").trim(),
                    item.getString("progress").trim(), item.getString("result").trim(),
                    item.getString("next").trim())
            }.also { issues ->
                require(issues.distinctBy { it.key }.size == issues.size) { "Duplicate issue keys" }
            }
        }

        suspend fun linkIssueMemory(
            repository: MemoryRepository,
            workspaceFolder: String,
            issueTag: String,
            memory: Memory
        ) {
            val isSummary = memory.source == "chat_summary"
            val candidates = repository.getMemoriesByFolderPath(workspaceFolder)
                .asSequence()
                .filter { it.id != memory.id && (it.source == "chat_summary") != isSummary }
                .filter { candidate -> candidate.tags.any { it.name == issueTag } }
                .sortedByDescending { it.createdAt }
                .take(if (isSummary) 3 else 1)
                .toList()
            for (candidate in candidates) {
                val summary = if (isSummary) memory else candidate
                val note = if (isSummary) candidate else memory
                repository.linkMemories(summary, note, "same_issue")
            }
        }
    }

    suspend fun saveChatSummary(chatId: String, chatTitle: String, summary: String) {
        val folder = chatFolder(chatId)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val eventKey = digest("$chatId|$timestamp|$summary").take(16)
        val repository = MemoryRepository(context, spaceId)
        checkNotNull(repository.createMemory(
            title = "对话摘要 ${chatTitle.trim().take(100)} [$timestamp/$eventKey]",
            content = summary,
            source = "chat_summary",
            folderPath = folder,
            tags = listOf("历史摘要", "聊天:$chatId")
        )) { "Unable to save chat summary" }
    }

    suspend fun recentIssueKeys(workspacePath: String): List<Pair<String, String>> {
        val repository = MemoryRepository(context, spaceId)
        return repository.getMemoriesByFolderPath(workspaceFolder(workspacePath))
            .sortedByDescending { it.createdAt }
            .asSequence()
            .mapNotNull { memory ->
                val tag = memory.tags.firstOrNull { it.name.startsWith("问题:") } ?: return@mapNotNull null
                val key = tag.name.removePrefix("问题:")
                if (issueTag(key) != tag.name) return@mapNotNull null
                key to memory.title.substringBefore(" [").replace('\n', ' ').take(100)
            }
            .distinctBy { it.first }
            .take(24)
            .toList()
    }

    suspend fun saveIssues(workspacePath: String, chatId: String, issues: List<Issue>) {
        val folder = workspaceFolder(workspacePath)
        val workspaceName = workspacePath.trim().trimEnd('/', '\\')
            .substringAfterLast('/').substringAfterLast('\\').ifBlank { "workspace" }
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val eventKey = digest(
            "$workspacePath|$chatId|$timestamp|" + issues.joinToString("\n\n") { it.toMarkdown() }
        ).take(16)
        val repository = MemoryRepository(context, spaceId)
        for (issue in issues) {
            val tag = requireNotNull(issueTag(issue.key))
            val title = "${issue.title} [$timestamp/$eventKey/${issue.key}]"
            val memory = repository.findMemoryByTitleInFolder(title, folder)
                ?: repository.createMemory(
                    title = title,
                    content = "工作区：$workspacePath\n聊天：$chatId\n事件时间：$timestamp\n\n${issue.toMarkdown()}",
                    source = "chat_summary",
                    folderPath = folder,
                    tags = (listOf("历史摘要", "工作区:$workspaceName", tag) + issue.keywords).distinct()
                ) ?: error("Unable to save issue summary")
            linkIssueMemory(repository, folder, tag, memory)
        }
    }
}
