package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.util.AppLogger
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.ArrayDeque
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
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

/** A screen update becomes authoritative only when selected over the original response. */
internal class CodexScreenUpdate(val imageUrl: String, val onSent: () -> Unit)

/** Screen steering is opt-in and owned by one virtual agent, never a foreground chat. */
internal class CodexWebSocketTransport(
    private val ownerChatId: String,
    private val screenUpdate: (suspend () -> CodexScreenUpdate)? = null,
) {
    private val mutex = Mutex()
    @Volatile private var connection: Connection? = null
    @Volatile private var retired = false

    private var detached = false
    private var activeTurns = 0

    // A foreground change can occur between a tool call and its result.
    @Synchronized
    fun acquireTurn(chatId: String): CodexWebSocketTransport? {
        if (detached || chatId != ownerChatId) return null
        activeTurns++
        return this
    }

    @Synchronized
    fun releaseTurn() {
        check(activeTurns > 0)
        activeTurns--
        if (detached && activeTurns == 0) retire()
    }

    @Synchronized
    fun retire() {
        detached = true
        if (activeTurns == 0) {
            retired = true
            closeIdleConnection()
        }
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

    suspend fun preconnect(client: OkHttpClient, request: Request) {
        require(request.method == "GET" && request.body == null)
        mutex.withLock {
            if (retired || connection != null) return
            try {
                // Only the authenticated upgrade. A model request requires an explicit send.
                connect(client, request)
                AppLogger.d("CodexWebSocket", "Handshake ready, no input sent")
            } catch (e: Exception) {
                closeConnection()
                throw e
            } finally {
                if (retired) closeConnection()
            }
        }
    }

    suspend fun stream(
        client: OkHttpClient,
        request: Request,
        onResponseStarted: () -> Unit = {},
        consume: suspend (suspend () -> String?) -> Unit,
    ): Boolean {
        if (retired) return false
        try {
            return mutex.withLock {
                if (retired) return@withLock false
                try {
                    val payload = websocketPayload(request)
                    val socket = connect(client, request)
                    exchange(
                        socket, payload,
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
        val reason = when {
            current == null -> "new"
            current.closed -> "closed"
            current.handshake.url != handshake.url -> "endpoint changed"
            else -> "headers changed"
        }
        AppLogger.d("CodexWebSocket", "Connecting: $reason")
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
        onResponseStarted: () -> Unit = {},
        consume: suspend (suspend () -> String?) -> Unit,
        requestId: String? = null,
    ) {
        val input = fullRequest.getJSONArray("input")
        // The payload is private to this exchange. Keep the full input for the next baseline.
        val options = JSONObject().apply {
            fullRequest.keys().forEach { key -> if (key != "input") put(key, fullRequest.get(key)) }
        }.toString()
        val requestLabel = requestId?.let { " req=$it" }.orEmpty()
        val previous = connection.baseline
        if (previous == null) AppLogger.d("CodexWebSocket", "Full input: no baseline$requestLabel")
        val inputItems = (0 until input.length()).map { input.get(it).toString() }
        val wireRequest = fullRequest.apply {
            put("type", "response.create")
            if (previous != null && options != previous.options) {
                AppLogger.d("CodexWebSocket", "Full input: request options changed")
            }
            if (previous != null && options == previous.options) {
                val additionalInput = incrementalInput(input, inputItems, previous)
                if (additionalInput != null) {
                    put("previous_response_id", previous.responseId)
                    put("input", additionalInput)
                }
            }
        }
        val wireText = wireRequest.toString()
        val sentAtNanos = System.nanoTime()
        if (!connection.socket.send(wireText)) {
            throw IOException("Codex WebSocket closed before sending")
        }
        AppLogger.d(
            "CodexWebSocket",
            "Turn sent: incremental=${wireRequest.has("previous_response_id")}, items=${wireRequest.getJSONArray("input").length()}$requestLabel"
        )

        val update = screenUpdate
        val pending = if (update != null && wireRequest.optString("model").startsWith("gpt-6")) ArrayDeque<Frame>() else null
        val steered = update != null && pending != null && selectScreenResponse(connection, update, pending)
        if (update != null) {
            val status = when {
                pending == null -> "model not eligible"
                steered -> "successor selected"
                else -> "original response retained"
            }
            AppLogger.d("CodexWebSocket", "Screen steer: $status$requestLabel")
        }
        var terminal = false
        var sawFirstFrame = false
        var sawResponseCreated = false
        var sawFirstOutput = false
        val seenPhases = mutableSetOf<String>()
        var completedResponse: JSONObject? = null
        val streamedOutput = sortedMapOf<Int, JSONObject>()
        val reasoningDone = mutableMapOf<Int, JSONObject>()
        consume {
            if (terminal) {
                null
            } else {
                val frame = pending?.pollFirst() ?: readFrame(connection)
                val event = JSONObject(frame.text)
                val type = event.optString("type")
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
                when (type) {
                    "response.output_item.added", "response.output_item.done" -> {
                        val index = event.optInt("output_index", -1)
                        val item = event.optJSONObject("item")
                        if (index >= 0 && item != null &&
                            (type == "response.output_item.done" || index !in streamedOutput)
                        ) {
                            streamedOutput[index] = item
                            if (type == "response.output_item.done" && item.optString("type") == "reasoning") {
                                reasoningDone[index] = item
                            }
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
                    }
                }
                frame.text
            }
        }
        val response = completedResponse

        val reasoningTokens = response?.optJSONObject("usage")
            ?.optJSONObject("output_tokens_details")?.optLong("reasoning_tokens", -1L)
        if (reasoningTokens != null && reasoningTokens >= 0) {
            AppLogger.d("CodexWebSocket", "Reasoning tokens: $reasoningTokens$requestLabel")
        }
        val responseId = response?.optString("id").orEmpty()
        val output = response?.optJSONArray("output")
        val completedOutput = if (output == null) {
            emptyList()
        } else {
            (0 until output.length()).mapNotNull { output.optJSONObject(it) }
        }
        response?.optJSONObject("usage")?.let { usage ->
            val total = usage.optLong("input_tokens", -1L)
            val cached = usage.optJSONObject("input_tokens_details")?.optLong("cached_tokens", -1L)
            val search = (completedOutput.asSequence() + streamedOutput.values.asSequence()).any { it.optString("type") == "web_search_call" }
            AppLogger.d("CodexWebSocket", "Usage: input=$total cached=$cached search=$search$requestLabel")
        }
        // The injected image is not in the agent's replay history. Never reuse that prefix.
        connection.baseline = if (!steered && responseId.isNotBlank()) {
            Baseline(
                responseId = responseId,
                options = options,
                inputItems = inputItems,
                outputItems = (if (completedOutput.size >= streamedOutput.size) {
                    completedOutput
                } else {
                    streamedOutput.values.toList()
                }).mapIndexed { index, item -> replayBaseline(item, reasoningDone[index]) },
                pendingCallIds = (completedOutput + streamedOutput.values)
                    .filter { it.optString("type") == "function_call" }
                    .map { it.optString("call_id") }
                    .toSet(),
            )
        } else {
            null
        }
    }

    private suspend fun readFrame(connection: Connection): Frame =
        withTimeoutOrNull(connection.readTimeoutMs) { connection.events.receive() }
            ?: throw SocketTimeoutException("Codex WebSocket response timed out")

    // A single receiver owns the socket. Hold the preamble until first text or a new
    // screen wins, so the ordinary Responses parser never sees two generations mixed.
    private suspend fun selectScreenResponse(
        connection: Connection,
        update: suspend () -> CodexScreenUpdate,
        pending: ArrayDeque<Frame>,
    ): Boolean = coroutineScope {
        val first = readFrame(connection)
        pending.add(first)
        val created = JSONObject(first.text)
        if (created.optString("type") != "response.created") return@coroutineScope false
        val original = created.optJSONObject("response")?.optString("id").orEmpty()
        if (original.isBlank()) throw IOException("Missing Codex response ID")
        val watch = async { update() }
        try {
            while (pending.size < 128) {
                // Already queued output takes precedence over a late screen capture.
                val winner = withTimeoutOrNull(connection.readTimeoutMs) {
                    select<Pair<Frame?, CodexScreenUpdate?>> {
                        connection.events.onReceive { it to null }
                        watch.onAwait { null to it }
                    }
                } ?: throw SocketTimeoutException("Codex screen response timed out")
                val (frame, snapshot) = winner
                if (snapshot != null) {
                    val steer = ScreenSteer(original)
                    if (!connection.socket.send(steer.message(snapshot.imageUrl))) {
                        throw IOException("Codex screen update could not be sent")
                    }
                    snapshot.onSent()
                    pending.clear()
                    // Accepted is not a new response. The old completion may arrive first.
                    while (true) {
                        val next = readFrame(connection)
                        if (steer.isSuccessor(JSONObject(next.text))) {
                            pending.add(next)
                            return@coroutineScope true
                        }
                    }
                }
                requireNotNull(frame)
                pending.add(frame)
                when (JSONObject(frame.text).optString("type")) {
                    "response.output_text.delta", "response.output_text.done", "response.function_call_arguments.delta",
                    "response.completed", "response.incomplete", "response.failed", "response.cancelled",
                    "response.error", "error" -> break
                }
            }
            false
        } finally {
            watch.cancel()
        }
    }

    // The adapter persists output_item.done, not the later response.completed snapshot.
    // Match only the projection actually stored by the adapter, bound to the same server item.
    internal fun replayBaseline(item: JSONObject, done: JSONObject?): JSONObject {
        if (done == null || item.opt("type") != "reasoning" || done.opt("type") != "reasoning" ||
            item.optString("id", "").isBlank() || item.opt("id") != done.opt("id")
        ) return item
        for (snapshot in listOf(item, done)) {
            if (!snapshot.isNull("status") && snapshot.opt("status") != "completed") return item
        }
        val encrypted = done.opt("encrypted_content") as? String ?: return item
        if (encrypted.isBlank()) return item
        return JSONObject().apply {
            put("type", "reasoning")
            put("id", done.getString("id"))
            put("encrypted_content", encrypted)
            put("summary", done.optJSONArray("summary") ?: JSONArray())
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
                // Inspect only the mismatching serialized item. Never log image data or prompt text.
                val marker = "\"type\":\"input_image\""
                val hadImage = previous.inputItems[index].contains(marker)
                val hasImage = inputItems[index].contains(marker)
                return mismatch("prefix changed at item $index (input_image=$hadImage->$hasImage)")
            }
        }
        for ((index, item) in previous.outputItems.withIndex()) {
            val replayed = input.optJSONObject(previous.inputItems.size + index) ?: return mismatch("invalid replay")
            if (!matchesOutputItem(item, replayed)) {
                val expected = item.optString("type")
                val actual = replayed.optString("type")
                val detail = if (expected == "reasoning" && actual == expected) {
                    when {
                        item.opt("id") != replayed.opt("id") -> " id"
                        item.opt("encrypted_content") != replayed.opt("encrypted_content") -> " encrypted_content"
                        else -> " summary or shape"
                    }
                } else ""
                return mismatch("output changed at item $index ($expected -> $actual)$detail")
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
    private fun assistantText(message: JSONObject, serverOutput: Boolean = false): String? {
        if (message.optString("type") != "message" || message.optString("role") != "assistant") return null
        val content = message.opt("content")
        if (content is String) return content.takeIf { it.isNotEmpty() }
        if (content !is JSONArray || content.length() != 1) return null
        val part = content.optJSONObject(0) ?: return null
        if (part.optString("type") !in setOf("output_text", "input_text", "text")) return null
        // Only the server side may carry citations omitted by the plain-text projection.
        // previous_response_id retains the actual annotated output; never rewrite its text.
        if (part.has("annotations")) {
            val annotations = part.optJSONArray("annotations") ?: return null
            for (index in 0 until annotations.length()) {
                if (!serverOutput || part.optString("type") != "output_text") return null
                val citation = annotations.optJSONObject(index) ?: return null
                if (citation.optString("type") != "url_citation" || citation.optString("url").isBlank()) return null
            }
        }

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
            if (replayed.has("id") && replayed.opt("id") != original.opt("id")) return false
            val text = assistantText(original, serverOutput = true) ?: return false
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
            AppLogger.d("CodexWebSocket", "Closing: code=$code")
            finish(IOException("Codex WebSocket closed ($code)"))
            webSocket.close(1000, null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            AppLogger.d("CodexWebSocket", "Connection failure: ${t.javaClass.simpleName} http=${response?.code}")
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
