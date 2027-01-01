package com.ai.assistance.operit.core.tools.defaultTool.standard

import com.ai.assistance.operit.api.chat.library.MemoryLibrary
import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.api.chat.enhance.ToolExecutionManager
import com.ai.assistance.operit.core.tools.MemoryQueryResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.ToolExecutor
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.preferences.MemorySearchSettingsPreferences
import com.ai.assistance.operit.data.preferences.MemorySpaceProfileDocumentRepository
import com.ai.assistance.operit.data.repository.MemoryRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.*
import com.ai.assistance.operit.data.preferences.preferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Executes queries against the AI's memory graph and the explicit user.md update tool.
 */
class MemoryQueryToolExecutor(private val context: Context) : ToolExecutor {

    companion object {
        private const val TAG = "MemoryQueryToolExecutor"
        private val commonMemoryWrites = Mutex()
        private const val MAX_QUERY_SNAPSHOTS_PER_PROFILE = 32
        private const val DEFAULT_RELEVANCE_THRESHOLD = 0.0

        private data class QuerySnapshotState(
            val id: String,
            val seenMemoryIds: MutableSet<Long> = ConcurrentHashMap.newKeySet<Long>(),
            val lock: Any = Any(),
            @Volatile var lastAccessAtMs: Long = System.currentTimeMillis()
        )

        private val querySnapshotsByProfile =
            ConcurrentHashMap<String, ConcurrentHashMap<String, QuerySnapshotState>>()
    }

    private val memoryRepositories = ConcurrentHashMap<String, MemoryRepository>()
    private val settingsRepositories = ConcurrentHashMap<String, MemorySearchSettingsPreferences>()

    private fun resolveActiveMemorySpaceId(): String {
        return kotlinx.coroutines.runBlocking { preferencesManager.activeMemorySpaceIdFlow.first() }
    }

    private fun resolveCallerCardId(tool: AITool): String? {
        val explicitCallerCardId =
            tool.parameters
                .find { it.name == "caller_card_id" }
                ?.value
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        if (explicitCallerCardId != null) {
            return explicitCallerCardId
        }
        return ToolExecutionManager.currentToolRuntimeContext()
            ?.callerCardId
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private suspend fun resolveRoleCardProfileId(callerCardId: String?): String? {
        val resolvedCardId = callerCardId?.takeIf { it.isNotBlank() } ?: return null
        val characterCard = CharacterCardManager.getInstance(context).getCharacterCard(resolvedCardId)
        val bindingMode =
            CharacterCardMemoryProfileBindingMode.normalize(characterCard.memoryProfileBindingMode)
        val boundProfileId = characterCard.memoryProfileId?.takeIf { it.isNotBlank() }
        return if (
            bindingMode == CharacterCardMemoryProfileBindingMode.FIXED_PROFILE &&
            boundProfileId != null
        ) {
            boundProfileId
        } else {
            null
        }
    }

    private suspend fun resolveActiveProfileId(tool: AITool): String {
        return resolveRoleCardProfileId(resolveCallerCardId(tool))
            ?: resolveActiveMemorySpaceId()
    }

    private fun getMemoryRepository(profileId: String): MemoryRepository =
        memoryRepositories.computeIfAbsent(profileId) { MemoryRepository(context, it) }

    private fun getMemorySearchSettingsPreferences(profileId: String): MemorySearchSettingsPreferences =
        settingsRepositories.computeIfAbsent(profileId) { MemorySearchSettingsPreferences(context, it) }

    private fun getQuerySnapshotStore(profileId: String): ConcurrentHashMap<String, QuerySnapshotState> {
        return querySnapshotsByProfile.computeIfAbsent(profileId) { ConcurrentHashMap() }
    }

    private fun getOrCreateQuerySnapshot(profileId: String, requestedSnapshotId: String?): Pair<QuerySnapshotState, Boolean> {
        val store = getQuerySnapshotStore(profileId)
        val now = System.currentTimeMillis()

        if (requestedSnapshotId == null) {
            while (true) {
                val generatedSnapshot = QuerySnapshotState(
                    id = UUID.randomUUID().toString(),
                    lastAccessAtMs = now
                )
                if (store.putIfAbsent(generatedSnapshot.id, generatedSnapshot) == null) {
                    trimOldSnapshots(store)
                    return generatedSnapshot to true
                }
            }
        }

        store[requestedSnapshotId]?.let { existingSnapshot ->
            existingSnapshot.lastAccessAtMs = now
            return existingSnapshot to false
        }

        val requestedSnapshot = QuerySnapshotState(
            id = requestedSnapshotId,
            lastAccessAtMs = now
        )
        val existingSnapshot = store.putIfAbsent(requestedSnapshotId, requestedSnapshot)
        val resolvedSnapshot = existingSnapshot ?: requestedSnapshot
        val snapshotCreated = existingSnapshot == null
        resolvedSnapshot.lastAccessAtMs = now
        if (snapshotCreated) {
            trimOldSnapshots(store)
        }
        return resolvedSnapshot to snapshotCreated
    }

    private fun trimOldSnapshots(store: ConcurrentHashMap<String, QuerySnapshotState>) {
        if (store.size <= MAX_QUERY_SNAPSHOTS_PER_PROFILE) {
            return
        }
        val overflow = store.size - MAX_QUERY_SNAPSHOTS_PER_PROFILE
        store.values
            .sortedBy { it.lastAccessAtMs }
            .take(overflow)
            .forEach { stale ->
                store.remove(stale.id, stale)
            }
    }

    private fun parseTimeBoundary(value: String?, isEnd: Boolean): Long? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val timezone = TimeZone.getDefault()

        fun parseExact(pattern: String): Date? {
            val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = timezone
            }
            val position = ParsePosition(0)
            val parsed = formatter.parse(trimmed, position)
            return if (parsed != null && position.index == trimmed.length) parsed else null
        }

        parseExact("yyyy-MM-dd HH:mm")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        parseExact("yyyy-MM-dd")?.let { parsed ->
            return Calendar.getInstance(timezone).apply {
                time = parsed
                set(Calendar.HOUR_OF_DAY, if (isEnd) 23 else 0)
                set(Calendar.MINUTE, if (isEnd) 59 else 0)
                set(Calendar.SECOND, if (isEnd) 59 else 0)
                set(Calendar.MILLISECOND, if (isEnd) 999 else 0)
            }.timeInMillis
        }

        return null
    }

    override fun invoke(tool: AITool): ToolResult {
        return kotlinx.coroutines.runBlocking {
            return@runBlocking when (tool.name) {
                "search_chat_history" -> searchHistory(tool)
                "query_memory" -> executeQueryMemory(tool)
                "get_memory_by_title" -> executeGetMemoryByTitle(tool)
                "remember_common_fact" -> executeRememberCommonFact(tool)
                "update_user_profile" -> executeUpdateUserProfile(tool)
                "update_user_preferences" -> executeLegacyUserPreferencesUpdate(tool)
                else -> ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Unknown tool: ${tool.name}"
                )
            }
        }
    }

    private suspend fun searchHistory(tool: AITool): ToolResult {
        fun parameter(key: String) = tool.parameters.firstOrNull { it.name == key }?.value?.trim().orEmpty()
        fun fail(reason: String) = ToolResult(tool.name, false, StringResultData(""), error = reason)
        // Never fall back to the foreground chat: background requests can outlive a UI switch.
        val chatId = ToolExecutionManager.currentToolRuntimeContext()?.chatId?.takeIf { it.isNotBlank() }
            ?: return fail("Missing caller chat ID")
        val query = parameter("query")
        val messageId = parameter("message_id")
        val radius = parameter("context").ifEmpty { "0" }.toIntOrNull()?.takeIf { it in 0..3 }
            ?: return fail("Expected context 0–3")
        val offset = parameter("offset").ifEmpty { "0" }.toIntOrNull()?.takeIf { it >= 0 }
            ?: return fail("Invalid offset")
        val history = com.ai.assistance.operit.data.repository.ChatHistoryManager.getInstance(context)
        if (messageId.isNotEmpty()) {
            val id = messageId.toLongOrNull()?.takeIf { it > 0 } ?: return fail("Invalid message_id")
            val result = history.expandVisibleHistory(chatId, id, radius, offset)
                ?: return fail("Message unavailable or invalid offset")
            return ToolResult(tool.name, true, StringResultData(result))
        }
        if (radius != 0 || offset != 0) return fail("context and offset require message_id")
        if (query.length !in 1..128) return fail("Expected a query of 1–128 characters")
        if (query != "*" && query.split('|').any { part -> part.none { !it.isWhitespace() && it != '*' } })
            return fail("Expected a keyword in each alternative")
        val limit = parameter("limit").ifEmpty { "3" }.toIntOrNull()?.takeIf { it in 1..20 }
            ?: return fail("Expected limit 1–20")
        val cursor = parameter("cursor").ifEmpty { "${Long.MAX_VALUE}:${Long.MAX_VALUE}" }.split(':')
        if (cursor.size !in 2..3) return fail("Invalid cursor")
        val time = cursor[0].toLongOrNull() ?: return fail("Invalid cursor")
        val id = cursor[1].toLongOrNull() ?: return fail("Invalid cursor")
        val score = if (cursor.size == 2) null else (cursor[2].toIntOrNull()?.takeIf { it in 0..100 }
            ?: return fail("Invalid cursor"))
        val result = history.searchVisibleHistory(chatId, query, time, id, limit, score)
        return ToolResult(tool.name, true, StringResultData(result))
    }

    private suspend fun executeQueryMemory(tool: AITool): ToolResult {
        val profileId = resolveActiveProfileId(tool)
        val memoryRepository = getMemoryRepository(profileId)
        fun param(key: String) = tool.parameters.find { it.name == key }?.value?.trim()?.takeIf { it.isNotEmpty() }
        val query = param("query").orEmpty()
        val within = param("within")
        val index = param("chunk_index")?.takeUnless { it == "0" }
        val range = param("chunk_range")
        val documentRead = within != null || index != null || range != null
        val folder = MemoryLibrary.COMMON_FACT_FOLDER
        val settings = getMemorySearchSettingsPreferences(profileId).load()
        val limitParam = tool.parameters.find { it.name == "limit" }?.value
        val limit = limitParam?.toIntOrNull()
        val startTimeParam = tool.parameters.find { it.name == "start_time" }?.value
        val endTimeParam = tool.parameters.find { it.name == "end_time" }?.value
        val snapshotIdParam = tool.parameters.find { it.name == "snapshot_id" }?.value
        val thresholdParam = tool.parameters.find { it.name == "threshold" }?.value
        val normalizedSnapshotId = snapshotIdParam?.trim()?.takeIf { it.isNotEmpty() }
        val threshold = thresholdParam?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

        if (!thresholdParam.isNullOrBlank() && threshold == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid threshold. Expected a non-negative number."
            )
        }

        if (threshold != null && threshold < 0.0) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid threshold. Expected a non-negative number."
            )
        }

        val startTimeMs = parseTimeBoundary(startTimeParam, isEnd = false)
        if (!startTimeParam.isNullOrBlank() && startTimeMs == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid start_time. Expected format YYYY-MM-DD or YYYY-MM-DD HH:mm."
            )
        }

        val endTimeMs = parseTimeBoundary(endTimeParam, isEnd = true)
        if (!endTimeParam.isNullOrBlank() && endTimeMs == null) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid end_time. Expected format YYYY-MM-DD or YYYY-MM-DD HH:mm."
            )
        }

        if (startTimeMs != null && endTimeMs != null && startTimeMs > endTimeMs) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid time range: start_time must be <= end_time."
            )
        }
        
        // 如果查询是 "*" 且用户没有显式指定 limit，则返回所有结果
        val isWildcardQuery = query.trim() == "*"
        val defaultLimit = if (isWildcardQuery && limit == null) {
            Int.MAX_VALUE // 使用最大值表示返回所有结果
        } else {
            20 // 普通查询默认返回 20 条
        }
        val finalLimit = limit ?: defaultLimit

        if (query.isBlank()) {
            return ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Query parameter cannot be empty.")
        }

        // limit 无上限，但至少为 1
        val validLimit = finalLimit.coerceAtLeast(1)

        AppLogger.d(
            TAG,
            "Executing memory query: '$query' in folder: '$folder', start_time: ${startTimeMs ?: "null"}, end_time: ${endTimeMs ?: "null"}, limit: $validLimit, threshold=${threshold ?: DEFAULT_RELEVANCE_THRESHOLD}, mode=${settings.scoreMode}, keywordWeight=${settings.keywordWeight}, tagWeight=${settings.tagWeight}, vectorWeight=${settings.vectorWeight}, edgeWeight=${settings.edgeWeight}"
        )

        return try {
            fun inScope(memory: Memory): Boolean {
                val path = MemoryRepository.normalizeFolderPath(memory.folderPath).orEmpty()
                return (path == folder || path.startsWith("$folder/")) &&
                    memory.source == MemoryLibrary.COMMON_FACT_SOURCE &&
                    (startTimeMs == null || memory.createdAt.time >= startTimeMs) &&
                    (endTimeMs == null || memory.createdAt.time <= endTimeMs)
            }
            // A literal title needs no embedding or tokenization. Explicit score filters still apply.
            val exact = if (!isWildcardQuery && (threshold ?: 0.0) == 0.0) {
                memoryRepository.findMemoriesByTitle(query).filter(::inScope)
            } else emptyList()
            val terms = if (exact.isEmpty() && !isWildcardQuery) memoryRepository.memoryExcerptTerms(query) else emptyList()
            val combinedResults = if (exact.isNotEmpty()) exact else {
                val hits = memoryRepository.searchMemories(
                    query = query,
                    folderPath = folder,
                    scoreMode = settings.scoreMode,
                    keywordWeight = settings.keywordWeight,
                    tagWeight = settings.tagWeight,
                    semanticWeight = settings.vectorWeight,
                    edgeWeight = settings.edgeWeight,
                    relevanceThreshold = threshold ?: DEFAULT_RELEVANCE_THRESHOLD,
                    createdAtStartMs = startTimeMs,
                    createdAtEndMs = endTimeMs
                ).filter(::inScope)
                // Preserve the repository's semantic ranking within each coverage group.
                if (terms.size < 2 || '|' in query || '*' in query) hits else hits
                    .map { hit -> hit to terms.count { term ->
                        hit.title.contains(term, true) || hit.content.contains(term, true)
                    } }
                    .sortedByDescending { it.second }.map { it.first }
            }
            // Chunk reads address a document, not another page of the snapshot.
            if (documentRead) {
                val document = combinedResults.firstOrNull { it.isDocumentNode }
                    ?: return ToolResult(tool.name, false, StringResultData(""), error = "No matching document")
                return handleDocumentChunkRetrieval(tool.name, memoryRepository, document, index, range, within, limitParam)
            }
            val (snapshotState, snapshotCreated) = getOrCreateQuerySnapshot("$profileId:common", normalizedSnapshotId)
            // Keep de-duplication stable even when multiple calls share the same snapshot in parallel.
            val (excludedBySnapshotCount, returnedMemories) = synchronized(snapshotState.lock) {
                val excludedCount = combinedResults.count { it.id in snapshotState.seenMemoryIds }
                val unseenResults = combinedResults.filterNot { it.id in snapshotState.seenMemoryIds }
                val selectedResults = unseenResults.take(validLimit)
                if (selectedResults.isNotEmpty()) {
                    snapshotState.seenMemoryIds.addAll(selectedResults.map { it.id })
                }
                snapshotState.lastAccessAtMs = System.currentTimeMillis()
                excludedCount to selectedResults
            }

            val formattedResult = buildResultData(
                memoryRepository = memoryRepository,
                memories = returnedMemories,
                query = query,
                limit = validLimit,
                terms = terms,
                snapshotId = snapshotState.id,
                snapshotCreated = snapshotCreated,
                excludedBySnapshotCount = excludedBySnapshotCount
            )
            AppLogger.d(TAG, "Memory query result for '$query':\n$formattedResult")
            ToolResult(toolName = tool.name, success = true, result = formattedResult)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Memory query failed", e)
            ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = "Failed to execute memory query: ${e.message}")
        }
    }

    private suspend fun executeGetMemoryByTitle(tool: AITool): ToolResult {
        val profileId = resolveActiveProfileId(tool)
        val memoryRepository = getMemoryRepository(profileId)
        val title = tool.parameters.find { it.name == "title" }?.value
        if (title.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "title parameter is required"
            )
        }

        // 提取可选的分块相关参数
        val chunkIndexParam = tool.parameters.find { it.name == "chunk_index" }?.value
        val chunkRangeParam = tool.parameters.find { it.name == "chunk_range" }?.value
        val queryParam = tool.parameters.find { it.name == "query" }?.value
        val chunkLimitParam = tool.parameters.find { it.name == "limit" }?.value

        AppLogger.d(TAG, "Getting memory by title: $title, chunk_index: $chunkIndexParam, chunk_range: $chunkRangeParam, query: $queryParam, limit: $chunkLimitParam")

        return try {
            val candidates = memoryRepository.findMemoriesByTitle(title)
            val memory = candidates.firstOrNull { candidate ->
                candidate.source == MemoryLibrary.COMMON_FACT_SOURCE &&
                    candidate.folderPath == MemoryLibrary.COMMON_FACT_FOLDER
            }
            if (memory == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Memory not found with title: $title"
                )
            }

            // 如果是文档节点且提供了分块参数，则进行特殊处理
            if (memory.isDocumentNode && (chunkIndexParam != null || chunkRangeParam != null || queryParam != null)) {
                return handleDocumentChunkRetrieval(
                    toolName = tool.name,
                    memoryRepository = memoryRepository,
                    memory = memory,
                    chunkIndexParam = chunkIndexParam,
                    chunkRangeParam = chunkRangeParam,
                    queryParam = queryParam,
                    limitParam = chunkLimitParam
                )
            }

            // 默认行为：返回完整记忆
            val formattedResult = buildResultData(memoryRepository, listOf(memory), title, 1)
            AppLogger.d(TAG, "Found memory by title '$title':\n$formattedResult")
            ToolResult(
                toolName = tool.name,
                success = true,
                result = formattedResult
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get memory by title", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to get memory by title: ${e.message}"
            )
        }
    }

    private suspend fun handleDocumentChunkRetrieval(
        toolName: String,
        memoryRepository: MemoryRepository,
        memory: Memory,
        chunkIndexParam: String?,
        chunkRangeParam: String?,
        queryParam: String?,
        limitParam: String?
    ): ToolResult = withContext(Dispatchers.IO) {
        val totalChunks = memoryRepository.getTotalChunkCount(memory.id)
        val validLimit = (limitParam?.toIntOrNull() ?: 20).coerceAtLeast(1)
        
        try {
            // 优先级：query > chunk_range > chunk_index
            val chunks = when {
                // 模糊搜索分块
                !queryParam.isNullOrBlank() -> {
                    AppLogger.d(TAG, "Searching chunks in document '${memory.title}' with query: '$queryParam', limit: $validLimit")
                    memoryRepository.searchChunksInDocument(memory.id, queryParam, validLimit)
                }
                // 范围查询
                !chunkRangeParam.isNullOrBlank() -> {
                    val rangeParts = chunkRangeParam.split("-")
                    if (rangeParts.size != 2) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Invalid chunk_range format. Expected 'start-end' (e.g., '3-7')"
                        )
                    }
                    // 解析为1-based索引，转换为0-based
                    val startIndex = (rangeParts[0].toIntOrNull() ?: 1) - 1
                    val endIndex = (rangeParts[1].toIntOrNull() ?: totalChunks) - 1
                    
                    if (startIndex < 0 || endIndex >= totalChunks || startIndex > endIndex) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Chunk range out of bounds. Document has $totalChunks chunks. Valid range: 1-$totalChunks"
                        )
                    }
                    AppLogger.d(TAG, "Retrieving chunk range ${startIndex + 1}-${endIndex + 1} from document '${memory.title}'")
                    memoryRepository.getChunksByRange(memory.id, startIndex, endIndex)
                }
                // 单个分块
                !chunkIndexParam.isNullOrBlank() -> {
                    // 解析为1-based索引，转换为0-based
                    val chunkIndex = (chunkIndexParam.toIntOrNull() ?: 1) - 1
                    if (chunkIndex < 0 || chunkIndex >= totalChunks) {
                        return@withContext ToolResult(
                            toolName = toolName,
                            success = false,
                            result = StringResultData(""),
                            error = "Chunk index out of bounds. Document has $totalChunks chunks. Valid range: 1-$totalChunks"
                        )
                    }
                    AppLogger.d(TAG, "Retrieving chunk ${chunkIndex + 1} from document '${memory.title}'")
                    val chunk = memoryRepository.getChunkByIndex(memory.id, chunkIndex)
                    listOfNotNull(chunk)
                }
                else -> emptyList()
            }

            if (chunks.isEmpty()) {
                return@withContext ToolResult(
                    toolName = toolName,
                    success = false,
                    result = StringResultData(""),
                    error = "No matching chunks found"
                )
            }

            // 格式化返回结果
            val content = "Document: ${memory.title}\n" +
                chunks.joinToString("\n---\n") { chunk ->
                    "Chunk ${chunk.chunkIndex + 1}/$totalChunks:\n${chunk.content}"
                }

            val chunkIndices = chunks.map { it.chunkIndex }
            val chunkInfo = if (chunks.size == 1) {
                "Chunk ${chunks[0].chunkIndex + 1}/$totalChunks"
            } else {
                "Chunks ${chunks.map { it.chunkIndex + 1 }.joinToString(", ")}/$totalChunks"
            }

            AppLogger.d(TAG, "Retrieved ${chunks.size} chunks from document '${memory.title}': $chunkInfo")
            
            ToolResult(
                toolName = toolName,
                success = true,
                result = StringResultData(content)
            )
        } catch (e: NumberFormatException) {
            ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Invalid number format in chunk parameters: ${e.message}"
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to retrieve document chunks", e)
            ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Failed to retrieve document chunks: ${e.message}"
            )
        }
    }

    private suspend fun executeRememberCommonFact(tool: AITool): ToolResult {
        val title = tool.parameters.find { it.name == "title" }?.value.orEmpty().trim()
        val content = tool.parameters.find { it.name == "content" }?.value.orEmpty().trim()
        if (title.isBlank() || content.isBlank()) {
            return ToolResult(tool.name, false, StringResultData(""), error = "Both title and content are required")
        }

        val folder = MemoryLibrary.COMMON_FACT_FOLDER
        val repository = getMemoryRepository(resolveActiveProfileId(tool))
        return try {
            val memory = commonMemoryWrites.withLock {
                val existing = repository.findMemoryByTitleInFolder(title, folder)
                when {
                    existing == null -> repository.createMemory(
                        title, content, source = MemoryLibrary.COMMON_FACT_SOURCE, folderPath = folder
                    )
                    existing.content == content && existing.source == MemoryLibrary.COMMON_FACT_SOURCE -> existing
                    else -> repository.updateMemory(
                        existing, existing.title, content, newSource = MemoryLibrary.COMMON_FACT_SOURCE
                    )
                }
            }
            if (memory == null) {
                ToolResult(tool.name, false, StringResultData(""), error = "Failed to save common memory")
            } else {
                ToolResult(tool.name, true, StringResultData("Saved '${memory.title}' in $folder (UUID: ${memory.uuid})"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to save common memory", e)
            ToolResult(tool.name, false, StringResultData(""), error = "Failed to save common memory: ${e.message}")
        }
    }

    private suspend fun executeUpdateUserProfile(tool: AITool): ToolResult {
        AppLogger.d(TAG, "Executing user.md update")

        return try {
            val markdown = tool.parameters.find { it.name == "markdown" }?.value
            if (markdown == null) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "markdown parameter is required"
                )
            }

            withContext(Dispatchers.IO) {
                MemorySpaceProfileDocumentRepository.getInstance(context).save(
                    resolveActiveProfileId(tool),
                    markdown
                )
            }

            val message = "Successfully updated user.md"
            AppLogger.d(TAG, message)
            
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(message)
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update user.md", e)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update user.md: ${e.message}"
            )
        }
    }

    /**
     * Compatibility adapter for released tool packages and persisted tool calls. The replacement
     * prompt exposes only update_user_profile; this path preserves an old call's information in
     * user.md without restoring the structured-profile runtime.
     */
    private suspend fun executeLegacyUserPreferencesUpdate(tool: AITool): ToolResult {
        val fieldLabels =
            mapOf(
                "birth_date" to "Birth date (Unix milliseconds)",
                "gender" to "Gender",
                "personality" to "Personality",
                "identity" to "Identity",
                "occupation" to "Occupation",
                "ai_style" to "Preferred assistant style"
            )
        val updates =
            tool.parameters.mapNotNull { parameter ->
                fieldLabels[parameter.name]?.let { label -> label to parameter.value }
            }
        if (updates.isEmpty()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "At least one preference parameter must be provided"
            )
        }

        return try {
            val repository = MemorySpaceProfileDocumentRepository.getInstance(context)
            val memorySpaceId = resolveActiveProfileId(tool)
            withContext(Dispatchers.IO) {
                val current = repository.load(memorySpaceId).trimEnd()
                val importedSection =
                    buildString {
                        appendLine("## Imported profile update")
                        appendLine()
                        updates.forEach { (label, value) -> appendLine("- $label: $value") }
                    }.trimEnd()
                repository.save(memorySpaceId, "$current\n\n$importedSection\n")
            }
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData("Successfully preserved the preference update in user.md")
            )
        } catch (error: Exception) {
            AppLogger.e(TAG, "Failed to preserve legacy preference update in user.md", error)
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update user.md: ${error.message}"
            )
        }
    }

    private fun excerpt(text: String, terms: List<String>, size: Int): String {
        if (text.length <= size) return text
        val match = terms.firstNotNullOfOrNull { term ->
            text.indexOf(term, ignoreCase = true).takeIf { it >= 0 }
        } ?: 0
        val start = (match - size / 3).coerceIn(0, text.length - size)
        val end = start + size
        return (if (start > 0) "…" else "") + text.substring(start, end) + (if (end < text.length) "…" else "")
    }

    private suspend fun buildResultData(
        memoryRepository: MemoryRepository,
        memories: List<Memory>,
        query: String,
        limit: Int,
        terms: List<String> = emptyList(),
        snapshotId: String? = null,
        snapshotCreated: Boolean = false,
        excludedBySnapshotCount: Int = 0
    ): MemoryQueryResultData = withContext(Dispatchers.IO) {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val isWildcardQuery = query.trim() == "*"
        
        val memoryInfos = memories.mapIndexed { rank, memory ->
            val brief = isWildcardQuery || limit > 20 || rank > 0
            val content: String
            val chunkInfo: String?
            val chunkIndices: List<Int>?
            
            if (memory.isDocumentNode) {
                // 对于文档节点，执行"二次探查"，获取匹配的区块内容
                AppLogger.d(TAG, "Memory result is a document ('${memory.title}'). Fetching specific matching chunks for query: '$query'")
                val matchingChunks = when {
                    isWildcardQuery || limit > 20 -> emptyList()
                    memory.title.equals(query, ignoreCase = true) ->
                        memoryRepository.searchChunksInDocument(memory.id, "", minOf(limit, 5))
                    else -> memoryRepository.searchChunksInDocument(memory.id, query, if (brief) 1 else minOf(limit, 5))
                }
                val totalChunks = memoryRepository.getTotalChunkCount(memory.id)

                if (matchingChunks.isNotEmpty()) {
                    // 收集分块索引（使用1-based显示）
                    chunkIndices = matchingChunks.map { it.chunkIndex }
                    
                    // 生成分块信息摘要
                    chunkInfo = if (matchingChunks.size == 1) {
                        "Chunk ${matchingChunks[0].chunkIndex + 1}/$totalChunks"
                    } else {
                        "Chunks ${matchingChunks.map { it.chunkIndex + 1 }.take(5).joinToString(", ")}/$totalChunks"
                    }
                    
                    if (isWildcardQuery || limit > 20) {
                        // 截断模式：只显示文档标题和分块信息
                        content = "Document: ${memory.title} ($totalChunks chunks)"
                    } else {
                        // 将匹配的区块内容拼接起来，每个区块显示编号
                        content = "Document: ${memory.title}\n" +
                            matchingChunks.take(5) // 最多取5个最相关的区块
                                .joinToString("\n---\n") { chunk -> 
                                    "Chunk ${chunk.chunkIndex + 1}/$totalChunks:\n${chunk.content}"
                                }
                    }
                } else {
                    // 如果二次探查未找到（理论上很少见，因为全局搜索已经认为它相关），提供一个回退信息
                    chunkInfo = null
                    chunkIndices = null
                    if (isWildcardQuery || limit > 20) {
                        content = "Document: ${memory.title}"
                    } else {
                        content = "Document '${memory.title}' was found, but no specific chunks matched the query '$query'. The document's general content is: ${memory.content}"
                    }
                }
            } else {
                chunkInfo = null
                chunkIndices = null
                content = memory.content
            }

            MemoryQueryResultData.MemoryInfo(
                title = memory.title,
                content = if (brief) excerpt(content, terms, if (isWildcardQuery || limit > 20) 100 else 360) else content,
                source = memory.source,
                tags = memory.tags.map { it.name },
                createdAt = sdf.format(memory.createdAt),
                chunkInfo = chunkInfo,
                chunkIndices = chunkIndices
            )
        }
        MemoryQueryResultData(
            memories = memoryInfos,
            snapshotId = snapshotId,
            snapshotCreated = snapshotCreated,
            excludedBySnapshotCount = excludedBySnapshotCount
        )
    }


    override fun validateParameters(tool: AITool): ToolValidationResult {
        if (tool.name == "query_memory") {
            val query = tool.parameters.find { it.name == "query" }?.value
            if (query.isNullOrBlank()) {
                return ToolValidationResult(valid = false, errorMessage = "Missing or empty required parameter: query")
            }
        }
        return ToolValidationResult(valid = true)
    }
}
