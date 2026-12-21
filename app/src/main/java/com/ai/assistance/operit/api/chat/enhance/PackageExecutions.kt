package com.ai.assistance.operit.api.chat.enhance

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ResolvedCharacterCardToolAccess
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Only approved invocations enter this registry. Receipts never restart a plugin. */
internal object PackageExecutions {
    private const val WAIT_MS = 20_000L
    private const val PAGE = 20_000
    private const val MAX_TASKS = 12
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = mutableMapOf<String, Task>()

    private class Task(
        val owner: ToolExecutionManager.ToolRuntimeContext,
        val source: String,
        val result: Deferred<ToolResult>,
        var offset: Int = 0
    )

    private fun error(name: String, message: String) =
        ToolResult(name, false, StringResultData(""), message)

    suspend fun start(
        owner: ToolExecutionManager.ToolRuntimeContext,
        name: String,
        runtime: CoroutineContext,
        execute: suspend () -> ToolResult
    ): ToolResult {
        val id = UUID.randomUUID().toString()
        val source = name.substringBefore(':')
        val task = synchronized(tasks) {
            if (tasks.size >= MAX_TASKS) return error(name, "Package task limit reached. Collect pending results.")
            val busy = tasks.entries.firstOrNull {
                it.value.owner.chatId == owner.chatId && it.value.owner.callerCardId == owner.callerCardId &&
                    it.value.source == source && !it.value.result.isCompleted
            }
            if (busy != null) return error(name, "Not started. Wait for package_wait execution_id=" + busy.key)
            val work = scope.async(runtime) {
                try {
                    execute()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error(name, failure.message ?: failure.javaClass.simpleName)
                }
            }
            Task(owner, source, work).also { tasks[id] = it }
        }
        try {
            return receive(name, id, task)
        } finally {
            if (synchronized(tasks) { tasks.containsKey(id) }) {
                task.result.invokeOnCompletion {
                    scope.launch {
                        delay(300_000L)
                        synchronized(tasks) { tasks.remove(id) }
                    }
                }
            }
        }
    }

    suspend fun collect(
        id: String,
        owner: ToolExecutionManager.ToolRuntimeContext?,
        access: ResolvedCharacterCardToolAccess
    ): ToolResult {
        val task = synchronized(tasks) { tasks[id] }
        if (task == null || owner == null || !owner.allowPackageWait ||
            task.owner.chatId != owner.chatId || task.owner.callerCardId != owner.callerCardId ||
            task.owner.workspacePath != owner.workspacePath || !access.isExternalSourceAllowed(task.source)
        ) {
            return error("package_wait", "Unknown or expired package execution")
        }
        return receive("package_wait", id, task)
    }

    private suspend fun receive(name: String, id: String, task: Task): ToolResult {
        val result = withTimeoutOrNull(WAIT_MS) { task.result.await() }
            ?: return ToolResult(name, true, StringResultData(
                "RUNNING execution_id=$id. Continue independent work, then call package_wait. Do not restart."
            ))
        return synchronized(tasks) {
            if (tasks[id] !== task) return error(name, "Package result already collected or expired")
            val text = result.result.toString()
            if (!result.success || text.length <= PAGE) {
                tasks.remove(id)
                return result.copy(toolName = name)
            }
            val start = task.offset
            var end = minOf(start + PAGE, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            task.offset = end
            val more = end < text.length
            if (!more) tasks.remove(id)
            val header = "execution_id=$id offset=$start has_more_output=$more"
            ToolResult(name, true, StringResultData(header + "\n" + text.substring(start, end)))
        }
    }
}
