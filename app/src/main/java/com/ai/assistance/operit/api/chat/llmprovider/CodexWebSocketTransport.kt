package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.util.AppLogger
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject

/** Holds one foreground chat's socket and the last response on that socket. */
internal class CodexWebSocketTransport {
    private val mutex = Mutex()
    @Volatile private var connection: Connection? = null
    @Volatile private var retired = false
    @Volatile private var ready = false
    private val warmupFinished = CompletableDeferred<Unit>()

    fun retire() {
        retired = true
        warmupFinished.complete(Unit)
        closeIdleConnection()
    }

    private fun closeIdleConnection() {
        if (mutex.tryLock()) {
            try {
                closeConnection()
            } finally {
                mutex.unlock()
            }
        }
    }

    fun cancelRequest() {
        connection?.socket?.cancel()
    }

    suspend fun prewarm(client: OkHttpClient, request: Request) {
        if (!mutex.tryLock()) return
        try {
            if (retired || connection != null) return
            val payload = websocketPayload(request)
            withTimeoutOrNull(8000L) {
                val socket = connect(client, request)
                exchange(socket, payload, warmup = true, consume = { next ->
                    while (next() != null) {
                        // A warmup response is never emitted or recorded as model usage.
                    }
                })
                if (socket.baseline != null) {
                    ready = true
                    AppLogger.d("CodexWebSocket", "Foreground context warmed")
                }
                true
            } ?: run {
                closeConnection()
                AppLogger.d("CodexWebSocket", "Foreground context warmup timed out")
            }
        } catch (e: Exception) {
            closeConnection()
            throw e
        } finally {
            mutex.unlock()
            warmupFinished.complete(Unit)
            if (retired) closeIdleConnection()
        }
    }

    suspend fun stream(
        client: OkHttpClient,
        request: Request,
        onResponseStarted: () -> Unit = {},
        consume: suspend (suspend () -> String?) -> Unit,
    ): Boolean {
        // Allow an already connected warmup one short grace period, never wait for DNS/TLS.
        val warming = connection
        if (!ready && !retired && warming != null && !warming.closed && warming.opened.isCompleted) {
            withTimeoutOrNull(300L) { warmupFinished.await() }
            AppLogger.d("CodexWebSocket", "Warmup overlap ready=$ready")
        }
        if (!ready || retired) return false
        try {
            return mutex.withLock {
                // A turn that has left the foreground uses the normal HTTP entry point.
                if (retired) return@withLock false
                try {
                    val payload = websocketPayload(request)
                    val socket = connect(client, request)
                    exchange(
                        socket, payload, warmup = false,
                        onResponseStarted = onResponseStarted, consume = consume,
                        requestId = request.tag(LlmRequestTraceContext::class.java)?.requestId
                    )
                    true
                } catch (e: Exception) {
                    closeConnection()
                    throw e
                }
            }
        } finally {
            if (retired) closeIdleConnection()
        }
    }

    private suspend fun connect(client: OkHttpClient, request: Request): Connection {
        val handshake = request.newBuilder()
            .get()
            .removeHeader("Content-Type")
            .header("OpenAI-Beta", "responses_websockets=2026-02-06")
            .build()
        val current = connection
        if (current != null && !current.closed &&
            current.handshake.url == handshake.url && current.handshake.headers == handshake.headers
        ) {
            return current
        }
        closeConnection()
        val replacement = Connection(handshake, client.readTimeoutMillis.toLong())
        replacement.socket = client.newWebSocket(handshake, replacement)
        connection = replacement
        withTimeoutOrNull(client.connectTimeoutMillis.toLong()) { replacement.opened.await() }
            ?: throw SocketTimeoutException("Codex WebSocket handshake timed out")
        return replacement
    }

    private suspend fun exchange(
        connection: Connection,
        fullRequest: JSONObject,
        warmup: Boolean,
        onResponseStarted: () -> Unit = {},
        consume: suspend (suspend () -> String?) -> Unit,
        requestId: String? = null,
    ) {
        val input = fullRequest.getJSONArray("input")
        // The payload is private to this exchange. Keep the full input for the next baseline.
        val options = JSONObject().apply {
            fullRequest.keys().forEach { key -> if (key != "input") put(key, fullRequest.get(key)) }
        }.toString()
        val previous = connection.baseline
        val inputItems = (0 until input.length()).map { input.get(it).toString() }
        val wireRequest = fullRequest.apply {
            put("type", "response.create")
            if (warmup) put("generate", false)
            if (!warmup && previous != null && options != previous.options) {
                AppLogger.d("CodexWebSocket", "Full input: request options changed")
            }
            if (!warmup && previous != null && options == previous.options) {
                val additionalInput = incrementalInput(input, inputItems, previous)
                if (additionalInput != null) {
                    put("previous_response_id", previous.responseId)
                    put("input", additionalInput)
                }
            }
        }
        val wireText = wireRequest.toString()
        val sentAtNanos = System.nanoTime()
        val requestLabel = requestId?.let { " req=$it" }.orEmpty()
        if (!connection.socket.send(wireText)) {
            throw IOException("Codex WebSocket closed before sending")
        }
        if (!warmup) {
            AppLogger.d(
                "CodexWebSocket",
                "Turn sent: incremental=${wireRequest.has("previous_response_id")}, items=${wireRequest.getJSONArray("input").length()}$requestLabel"
            )
        }

        var terminal = false
        var sawFirstFrame = false
        var sawResponseCreated = false
        var sawFirstOutput = false
        val seenPhases = mutableSetOf<String>()
        var completedResponse: JSONObject? = null
        val streamedOutput = sortedMapOf<Int, JSONObject>()
        consume {
            if (terminal) {
                null
            } else {
                val frame = withTimeoutOrNull(connection.readTimeoutMs) { connection.events.receive() }
                    ?: throw SocketTimeoutException("Codex WebSocket response timed out")
                val event = JSONObject(frame.text)
                val type = event.optString("type")
                if (!warmup) {
                    val elapsedMs = (frame.receivedAtNanos - sentAtNanos) / 1_000_000
                    if (!sawFirstFrame) {
                        sawFirstFrame = true
                        AppLogger.d("CodexWebSocket", "First frame: ${elapsedMs}ms$requestLabel")
                        onResponseStarted()
                    }
                    if (!sawResponseCreated && type == "response.created") {
                        sawResponseCreated = true
                        AppLogger.d("CodexWebSocket", "Response created: ${elapsedMs}ms$requestLabel")
                    }
                    if (!sawFirstOutput && isOutputDelta(type) && event.optString("delta").isNotEmpty()) {
                        sawFirstOutput = true
                        AppLogger.d("CodexWebSocket", "First output delta: ${elapsedMs}ms$requestLabel")
                    }
                    val phase = responsePhase(type, event)
                    if (phase != null && seenPhases.add(phase)) {
                        AppLogger.d("CodexWebSocket", "$phase: ${elapsedMs}ms$requestLabel")
                    }
                }
                when (type) {
                    "response.output_item.added", "response.output_item.done" -> {
                        val index = event.optInt("output_index", -1)
                        val item = event.optJSONObject("item")
                        if (!warmup && index >= 0 && item != null &&
                            (type == "response.output_item.done" || index !in streamedOutput)
                        ) {
                            streamedOutput[index] = item
                        }
                    }
                    "response.function_call_arguments.done" -> {
                        val item = streamedOutput[event.optInt("output_index", -1)]
                        val args = event.optString("arguments")
                        if (item != null && args.isNotEmpty()) item.put("arguments", args)
                    }
                    "response.completed" -> {
                        terminal = true
                        completedResponse = event.optJSONObject("response")
                    }
                    "response.incomplete", "response.failed", "response.error", "error" -> {
                        terminal = true
                        if (warmup) throw IOException("Codex context warmup was rejected")
                    }
                }
                frame.text
            }
        }
        val response = completedResponse
        if (!warmup) {
            val reasoningTokens = response?.optJSONObject("usage")
                ?.optJSONObject("output_tokens_details")?.optLong("reasoning_tokens", -1L)
            if (reasoningTokens != null && reasoningTokens >= 0) {
                AppLogger.d("CodexWebSocket", "Reasoning tokens: $reasoningTokens$requestLabel")
            }
        }
        val responseId = response?.optString("id").orEmpty()
        val output = response?.optJSONArray("output")
        val completedOutput = if (output == null) {
            emptyList()
        } else {
            (0 until output.length()).mapNotNull { output.optJSONObject(it) }
        }
        if (warmup && completedOutput.isNotEmpty()) {
            throw IOException("Codex context warmup produced output")
        }
        connection.baseline = if (responseId.isNotBlank()) {
            Baseline(
                responseId = responseId,
                options = options,
                inputItems = inputItems,
                outputItems = if (completedOutput.size >= streamedOutput.size) {
                    completedOutput
                } else {
                    streamedOutput.values.toList()
                },
                pendingCallIds = (completedOutput + streamedOutput.values)
                    .filter { it.optString("type") == "function_call" }
                    .map { it.optString("call_id") }
                    .toSet(),
            )
        } else {
            null
        }
    }

    private fun incrementalInput(input: JSONArray, inputItems: List<String>, previous: Baseline): JSONArray? {
        val prefixSize = previous.inputItems.size + previous.outputItems.size
        fun mismatch(reason: String): JSONArray? {
            AppLogger.d("CodexWebSocket", "Full input: $reason")
            return null
        }
        if (input.length() <= prefixSize) return mismatch("history replaced or shortened")
        for (index in previous.inputItems.indices) {
            if (inputItems[index] != previous.inputItems[index]) {
                return mismatch("prefix changed at item $index")
            }
        }
        for ((index, item) in previous.outputItems.withIndex()) {
            val replayed = input.optJSONObject(previous.inputItems.size + index) ?: return mismatch("invalid replay")
            if (!matchesOutputItem(item, replayed)) {
                val expected = item.optString("type")
                val actual = replayed.optString("type")
                return mismatch("output changed at item $index ($expected -> $actual)")
            }
        }

        val remaining = previous.pendingCallIds.toMutableSet()
        val additional = JSONArray()
        for (index in prefixSize until input.length()) {
            val item = input.optJSONObject(index) ?: return null
            when (item.optString("type")) {
                // The server already has its own call. Never reintroduce a locally rebuilt call
                // in a delta that references the earlier response.
                "function_call" -> return mismatch("extra tool call")
                "function_call_output" -> {
                    val id = item.optString("call_id")
                    if (id.isBlank() || !remaining.remove(id)) return mismatch("tool result ID changed")
                }
                else -> if (remaining.isNotEmpty()) return mismatch("missing tool result")
            }
            additional.put(item)
        }
        return if (remaining.isEmpty()) additional else mismatch("incomplete tool batch")
    }

    // Responses returns output_text parts with server metadata. Operit rebuilds the same
    // assistant turn as a string or input_text. Require exact text and never drop media.
    private fun assistantText(message: JSONObject): String? {
        if (message.optString("type") != "message" || message.optString("role") != "assistant") return null
        val content = message.opt("content")
        if (content is String) return content.takeIf { it.isNotEmpty() }
        if (content !is JSONArray || content.length() != 1) return null
        val part = content.optJSONObject(0) ?: return null
        if (part.optString("type") !in setOf("output_text", "input_text", "text")) return null
        if ((part.optJSONArray("annotations")?.length() ?: 0) > 0) return null
        return (part.opt("text") as? String)?.takeIf { it.isNotEmpty() }
    }

    // The Responses adapter rebuilds encrypted reasoning in a fixed field order and
    // omits server status. Compare the replay fields without logging their values.
    private fun matchesReasoning(original: JSONObject, replayed: JSONObject): Boolean {
        if (replayed.opt("type") != "reasoning") return false
        val id = original.opt("id") as? String ?: return false
        val encrypted = original.opt("encrypted_content") as? String ?: return false
        if (id.isBlank() || id != replayed.opt("id") ||
            encrypted.isBlank() || encrypted != replayed.opt("encrypted_content")
        ) return false
        for (item in listOf(original, replayed)) {
            if (!item.isNull("status") && item.opt("status") != "completed") return false
            if (item.has("summary") && item.optJSONArray("summary") == null) return false
            if (item.keys().asSequence().any {
                    it !in setOf("type", "id", "encrypted_content", "summary", "status") && !item.isNull(it)
                }) return false
        }
        val summary = replayed.optJSONArray("summary") ?: return false
        return (original.optJSONArray("summary")?.toString() ?: "[]") == summary.toString()
    }

    internal fun matchesOutputItem(original: JSONObject, replayed: JSONObject): Boolean {
        if (original.toString() == replayed.toString()) return true
        if (original.opt("type") == "reasoning") return matchesReasoning(original, replayed)
        if (original.optString("type") == "message") {
            if (original.optString("status", "completed") != "completed") return false
            val text = assistantText(original) ?: return false
            return text == assistantText(replayed)
        }
        if (original.optString("type") != "function_call" ||
            replayed.optString("type") != "function_call" ||
            original.optString("call_id").isBlank() ||
            original.optString("call_id") != replayed.optString("call_id") ||
            original.optString("name") != replayed.optString("name")
        ) return false

        // The chat markup stores parameter values as text. Compare those values while retaining
        // the server's original typed call in the response chain.
        return runCatching {
            val originalArgs = JSONObject(original.optString("arguments", "{}"))
            val replayedArgs = JSONObject(replayed.optString("arguments", "{}"))
            originalArgs.length() == replayedArgs.length() &&
                originalArgs.keys().asSequence().all { key ->
                    replayedArgs.has(key) && originalArgs.optString(key) == replayedArgs.optString(key)
                }
        }.getOrDefault(false)
    }

    private fun websocketPayload(request: Request): JSONObject {
        val buffer = Buffer()
        requireNotNull(request.body).writeTo(buffer)
        return JSONObject(buffer.readUtf8()).apply {
            remove("stream")
            remove("stream_options")
            remove("background")
            remove("previous_response_id")
        }
    }

    private fun closeConnection() {
        val current = connection
        connection = null
        current?.socket?.cancel()
    }

    private fun isOutputDelta(type: String): Boolean = when (type) {
        "response.output_text.delta",
        "response.reasoning_text.delta",
        "response.reasoning_summary_text.delta",
        "response.function_call_arguments.delta" -> true
        else -> false
    }

    private fun responsePhase(type: String, event: JSONObject): String? = when (type) {
        "response.in_progress" -> "In progress"
        "response.output_item.added" -> when (event.optJSONObject("item")?.optString("type")) {
            "reasoning" -> "Reasoning item added"
            "message" -> "Message item added"
            "function_call", "web_search_call" -> "Tool item added"
            else -> null
        }
        "response.reasoning_summary_part.added" -> "Reasoning summary started"
        "response.reasoning_text.delta", "response.reasoning_summary_text.delta" ->
            "First reasoning delta".takeIf { event.optString("delta").isNotEmpty() }
        "response.output_text.delta" ->
            "First text delta".takeIf { event.optString("delta").isNotEmpty() }
        else -> null
    }

    private data class Frame(val text: String, val receivedAtNanos: Long)

    private data class Baseline(
        val responseId: String,
        val options: String,
        val inputItems: List<String>,
        val outputItems: List<JSONObject>,
        val pendingCallIds: Set<String>,
    )

    private class Connection(
        val handshake: Request,
        val readTimeoutMs: Long,
    ) : WebSocketListener() {
        lateinit var socket: WebSocket
        val opened = CompletableDeferred<Unit>()
        val events = Channel<Frame>(Channel.UNLIMITED)
        @Volatile var closed = false
        var baseline: Baseline? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            opened.complete(Unit)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            events.trySend(Frame(text, System.nanoTime()))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            finish(IOException("Codex WebSocket closed ($code)"))
            webSocket.close(1000, null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            val error = if (response != null && response.code in 400..499) {
                OpenAIProvider.HttpStatusException("Codex WebSocket handshake failed with HTTP ${response.code}", response.code)
            } else {
                IOException("Codex WebSocket connection failed", t)
            }
            finish(error)
            response?.body?.close()
        }

        private fun finish(error: IOException) {
            closed = true
            opened.completeExceptionally(error)
            events.close(error)
        }
    }
}
