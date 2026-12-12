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

    fun retire() {
        retired = true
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
            if (retired) closeIdleConnection()
        }
    }

    suspend fun stream(
        client: OkHttpClient,
        request: Request,
        consume: suspend (suspend () -> String?) -> Unit,
    ): Boolean {
        // Sending immediately after opening a chat need not wait for speculative warmup.
        if (!ready) return false
        try {
            return mutex.withLock {
                // A turn that has left the foreground uses the normal HTTP entry point.
                if (retired) return@withLock false
                try {
                    val payload = websocketPayload(request)
                    val socket = connect(client, request)
                    exchange(socket, payload, warmup = false, consume = consume)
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
        consume: suspend (suspend () -> String?) -> Unit,
    ) {
        val input = fullRequest.getJSONArray("input")
        val options = JSONObject(fullRequest.toString()).apply { remove("input") }.toString()
        val previous = connection.baseline
        val wireRequest = JSONObject(fullRequest.toString()).apply {
            put("type", "response.create")
            if (warmup) put("generate", false)
            if (!warmup && previous != null && options == previous.options &&
                input.length() > previous.items.size &&
                previous.items.indices.all { index -> input.get(index).toString() == previous.items[index] }
            ) {
                put("previous_response_id", previous.responseId)
                put("input", JSONArray().apply {
                    for (index in previous.items.size until input.length()) put(input.get(index))
                })
            }
        }
        if (!connection.socket.send(wireRequest.toString())) {
            throw IOException("Codex WebSocket closed before sending")
        }
        if (!warmup) {
            AppLogger.d(
                "CodexWebSocket",
                "Turn sent: incremental=${wireRequest.has("previous_response_id")}, items=${wireRequest.getJSONArray("input").length()}"
            )
        }

        var terminal = false
        var completedResponse: JSONObject? = null
        consume {
            if (terminal) {
                null
            } else {
                val data = withTimeoutOrNull(connection.readTimeoutMs) { connection.events.receive() }
                    ?: throw SocketTimeoutException("Codex WebSocket response timed out")
                val event = JSONObject(data)
                when (event.optString("type")) {
                    "response.completed" -> {
                        terminal = true
                        completedResponse = event.optJSONObject("response")
                    }
                    "response.incomplete", "response.failed", "response.error", "error" -> {
                        terminal = true
                        if (warmup) throw IOException("Codex context warmup was rejected")
                    }
                }
                data
            }
        }
        val response = completedResponse
        val responseId = response?.optString("id").orEmpty()
        val output = response?.optJSONArray("output")
        if (warmup && (output?.length() ?: 0) > 0) {
            throw IOException("Codex context warmup produced output")
        }
        connection.baseline = if (responseId.isNotBlank()) {
            Baseline(
                responseId = responseId,
                options = options,
                items = buildList {
                    for (index in 0 until input.length()) add(input.get(index).toString())
                    if (output != null) {
                        for (index in 0 until output.length()) add(output.get(index).toString())
                    }
                },
            )
        } else {
            null
        }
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

    private data class Baseline(val responseId: String, val options: String, val items: List<String>)

    private class Connection(
        val handshake: Request,
        val readTimeoutMs: Long,
    ) : WebSocketListener() {
        lateinit var socket: WebSocket
        val opened = CompletableDeferred<Unit>()
        val events = Channel<String>(Channel.UNLIMITED)
        @Volatile var closed = false
        var baseline: Baseline? = null

        override fun onOpen(webSocket: WebSocket, response: Response) {
            opened.complete(Unit)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            events.trySend(text)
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
