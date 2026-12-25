package com.ai.assistance.operit.api.chat.llmprovider

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Call

internal class FirstOutputTimeout(message: String) : IOException(message)

/** One deadline per network attempt. Headers, SSE heartbeats and usage do not discharge it. */
internal class FirstOutputDeadline {
    private val waiting = AtomicBoolean(true)

    fun output(text: String) {
        if (text.isNotBlank()) waiting.set(false)
    }

    suspend fun runAttempt(call: Call, message: String, request: suspend () -> Unit) = withContext(Dispatchers.IO) {
        val timer = launch(Dispatchers.Default) {
            delay(120_000L)
            if (waiting.compareAndSet(true, false)) {
                // Cancel synchronous OkHttp reads. Coroutine cancellation releases socket awaits.
                call.cancel()
                throw FirstOutputTimeout(message)
            }
        }
        try {
            request()
        } finally {
            waiting.set(false)
            timer.cancel()
        }
    }
}
