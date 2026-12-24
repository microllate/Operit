package com.ai.assistance.operit.api.chat.llmprovider

import android.util.AtomicFile
import com.ai.assistance.operit.util.AppLogger
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Only the opaque response ID and fingerprints are persisted, never chat or tool contents. */
internal data class CodexContinuation(
    val responseId: String,
    val scope: String,
    val inputCount: Int,
    val inputHash: String,
    val outputs: List<String>,
    val pendingCalls: Set<String>
) {
    fun encode(): String = JSONObject().apply {
        put("id", responseId)
        put("scope", scope)
        put("count", inputCount)
        put("input", inputHash)
        put("outputs", JSONArray(outputs))
        put("calls", JSONArray(pendingCalls))
    }.toString()

    companion object {
        fun decode(text: String): CodexContinuation {
            val obj = JSONObject(text)
            fun strings(key: String): List<String> {
                val array = obj.getJSONArray(key)
                return List(array.length()) { array.getString(it) }
            }
            return CodexContinuation(
                obj.getString("id"), obj.getString("scope"), obj.getInt("count"),
                obj.getString("input"), strings("outputs"), strings("calls").toSet()
            ).also { require(it.responseId.isNotBlank() && it.inputCount >= 0) }
        }

        fun fingerprint(parts: Iterable<String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in parts) {
                val bytes = part.toByteArray(Charsets.UTF_8)
                digest.update(bytes.size.toString().toByteArray(Charsets.US_ASCII))
                digest.update(':'.code.toByte())
                digest.update(bytes)
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest())
        }
    }
}

internal object CodexContinuationStore {
    private fun file(root: File, chatId: String) =
        AtomicFile(File(root, "codex-turn-v1-" + CodexContinuation.fingerprint(listOf(chatId))))

    @Synchronized
    fun read(root: File, chatId: String): CodexContinuation? {
        val file = file(root, chatId)
        return try {
            CodexContinuation.decode(file.readFully().toString(Charsets.UTF_8))
        } catch (_: java.io.FileNotFoundException) {
            null
        } catch (e: Exception) {
            if (e !is JSONException && e !is IllegalArgumentException && e !is IOException) throw e
            AppLogger.w("CodexWebSocket", "Cannot read saved continuation: " + e.javaClass.simpleName)
            null
        }
    }

    @Synchronized
    fun save(root: File, chatId: String, state: CodexContinuation) {
        val file = file(root, chatId)
        try {
            val bytes = state.encode().toByteArray(Charsets.UTF_8)
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            AppLogger.w("CodexWebSocket", "Cannot persist continuation: " + e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun clear(root: File, chatId: String, rejectedId: String? = null) {
        if (rejectedId == null || read(root, chatId)?.responseId == rejectedId) file(root, chatId).delete()
    }
}
