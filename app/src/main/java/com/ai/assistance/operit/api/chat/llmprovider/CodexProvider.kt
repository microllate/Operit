package com.ai.assistance.operit.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.data.api.CodexAuthManager
import com.ai.assistance.operit.data.api.CodexOAuthProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelOption
import java.util.UUID
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal class CodexRequestSession(
    val chatId: String?,
    val webSocket: CodexWebSocketTransport? = null,
    val onResponseStarted: () -> Unit = {},
    val onToolPreview: (String) -> Unit = {},
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<CodexRequestSession>

    // Imported chat IDs can contain characters that are invalid in an HTTP header.
    val id: String = if (chatId.isNullOrBlank()) {
        UUID.randomUUID().toString()
    } else {
        UUID.nameUUIDFromBytes("operit-codex-chat:$chatId".toByteArray(Charsets.UTF_8)).toString()
    }
}

private class CodexAccessTokenProvider(
    private val authManager: CodexAuthManager,
) : ApiKeyProvider {
    override suspend fun getApiKey(): String = authManager.getValidAccessToken()

    override suspend fun getCandidateKeyCount(): Int =
        if (authManager.authState.value == null) 0 else 1
}

class CodexProvider(
    private val authManager: CodexAuthManager,
    modelName: String,
    private val httpClient: OkHttpClient,
    customHeaders: Map<String, String> = emptyMap(),
    supportsVision: Boolean = false,
    supportsAudio: Boolean = false,
    supportsVideo: Boolean = false,
    supportsFiles: Boolean = false,
    enableToolCall: Boolean = false,
    private val enableWebSearch: Boolean = false,
    thinkingConfigurations: String = "",
    thinkingOptionId: String = "",
) : OpenAIResponsesProvider(
    responsesApiEndpoint = CodexOAuthProtocol.CODEX_RESPONSES_ENDPOINT,
    apiKeyProvider = CodexAccessTokenProvider(authManager),
    modelName = modelName,
    client = httpClient,
    customHeaders = customHeaders,
    responsesProviderType = ApiProviderType.OPENAI_CODEX,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsVideo = supportsVideo,
    supportsFiles = supportsFiles,
    enableToolCall = enableToolCall,
    thinkingConfigurations = thinkingConfigurations,
    thinkingOptionId = thinkingOptionId,
) {
    override suspend fun preconnectCodex() {
        CodexCatalog.refreshIfDue(authManager)
        val session = currentCoroutineContext()[CodexRequestSession] ?: return
        session.webSocket?.preconnect(httpClient, createPreconnectRequest(session.id))
    }

    override fun applyAuthenticationHeaders(builder: Request.Builder, currentApiKey: String) {
        super.applyAuthenticationHeaders(builder, currentApiKey)
        val accountId = authManager.currentAccountId()
            ?: throw IllegalStateException("Codex account ID is unavailable")
        builder.header("ChatGPT-Account-ID", accountId)
        builder.header("originator", "operit")
        builder.header("User-Agent", "Operit/${BuildConfig.VERSION_NAME}")
        authManager.currentResidency()?.let { residency ->
            builder.header("x-openai-internal-codex-residency", residency)
        }
    }

    override fun customizeFinalRequestObject(
        requestObject: JSONObject,
        messagesArray: JSONArray,
        toolsJson: String?,
    ) {
        super.customizeFinalRequestObject(requestObject, messagesArray, toolsJson)
        if (enableWebSearch) {
            appendWebSearchTool(requestObject)
        }
        CodexReplayTools.normalize(requestObject)
        CodexModelVariant.applyRequestParameters(requestObject, modelName)
        requestObject.put("store", false)
        if ((requestObject.optJSONArray("tools")?.length() ?: 0) > 0) {
            requestObject.put("parallel_tool_calls", true)
        } else {
            requestObject.remove("parallel_tool_calls")
        }
        val include = requestObject.optJSONArray("include") ?: JSONArray().also {
            requestObject.put("include", it)
        }
        if (!containsString(include, "reasoning.encrypted_content")) {
            include.put("reasoning.encrypted_content")
        }
        if (enableWebSearch && !containsString(include, "web_search_call.action.sources")) {
            include.put("web_search_call.action.sources")
        }
    }

    override fun formatResponsesWebSearchDisplayXml(
        context: Context,
        item: JSONObject,
        response: JSONObject?
    ): String? {
        if (item.optString("type", "") != "web_search_call") {
            return null
        }

        val action = item.optJSONObject("action")
        val actionType = action?.optString("type", "")?.trim().orEmpty()
        val queries = collectResponsesWebSearchQueries(action, actionType)
        val status = item.optString("status", "").trim()
        val sources = mergeResponsesWebSearchSources(
            primary = collectResponsesWebSearchActionSources(action, actionType) +
                collectResponsesWebSearchSourceArray(action?.optJSONArray("sources")),
            additional = collectResponsesWebSearchSources(response)
        )
        if (queries.isEmpty() && sources.isEmpty()) {
            return null
        }

        return buildCodexSearchXml(
            actionType = actionType,
            queries = queries,
            status = status,
            sources = sources,
        )
    }

    override suspend fun getModelsList(_context: Context): Result<List<ModelOption>> {
        return CodexCatalog.load(authManager, force = true)
    }

    private fun appendWebSearchTool(requestObject: JSONObject) {
        val tools = requestObject.optJSONArray("tools") ?: JSONArray().also {
            requestObject.put("tools", it)
        }
        for (index in 0 until tools.length()) {
            val tool = tools.optJSONObject(index) ?: continue
            if (tool.optString("type") == "web_search") {
                requestObject.put("tool_choice", "auto")
                return
            }
        }
        tools.put(JSONObject().put("type", "web_search"))
        requestObject.put("tool_choice", "auto")
    }

    private fun containsString(array: JSONArray, value: String): Boolean {
        for (index in 0 until array.length()) {
            if (array.optString(index) == value) return true
        }
        return false
    }

    private fun buildCodexSearchXml(
        actionType: String,
        queries: List<String>,
        status: String,
        sources: List<ResponsesWebSearchSource>
    ): String {
        return buildString {
            append("<search")
            appendXmlAttribute("provider", "codex")
            appendXmlAttribute("action", actionType)
            appendXmlAttribute("status", status)
            append(">")
            queries.forEach { query ->
                append("\n  <query>")
                append(escapeXmlText(query))
                append("</query>")
            }
            sources.forEach { source ->
                append("\n  <source")
                appendResponsesWebSearchSourceAttributes(this, source)
                append(" />")
            }
            append("\n</search>")
        }
    }

    private fun StringBuilder.appendXmlAttribute(name: String, value: String) {
        if (value.isEmpty()) {
            return
        }
        append(" ")
        append(name)
        append("=\"")
        append(escapeXmlAttribute(value))
        append("\"")
    }

    private fun escapeXmlAttribute(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun escapeXmlText(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

}

internal object CodexModelVariant {
    private const val FAST_SUFFIX = "-fast"

    fun applyRequestParameters(requestObject: JSONObject, modelName: String) {
        val apiModelId = apiModelId(modelName)
        if (apiModelId == modelName) return

        requestObject.put("model", apiModelId)
        requestObject.put("service_tier", "priority")
    }

    fun apiModelId(modelName: String): String = modelName.removeSuffix(FAST_SUFFIX)
}

// A new socket sends the whole history. Keep the tool prefix deterministic and restore
// scalar types lost when native tool arguments were saved as XML text.
internal object CodexReplayTools {
    private fun priority(name: String): Int = when (name) {
        "list_files", "file_exists", "read_file_part", "read_file" -> 0
        "find_files", "grep_code", "grep_context" -> 1
        "execute_shell" -> 3
        "execute_hidden_terminal_command", "wait_hidden_terminal" -> 4
        "use_package", "package_proxy", "package_wait" -> 5
        else -> 2
    }

    fun normalize(request: JSONObject) {
        val tools = request.optJSONArray("tools") ?: return
        val ordered = List(tools.length()) { tools.getJSONObject(it) }
            .sortedWith(compareBy<JSONObject>(
                { it.optString("type") },
                { priority(it.optString("name")) },
                { it.optString("name") }
            ))
        request.put("tools", JSONArray(ordered))
        val schemas = ordered.filter { it.optString("type") == "function" }
            .associate { it.optString("name") to it.optJSONObject("parameters")?.optJSONObject("properties") }
        val input = request.optJSONArray("input") ?: return
        for (index in 0 until input.length()) {
            val item = input.optJSONObject(index) ?: continue
            if (item.optString("type") != "function_call") continue
            val schema = schemas[item.optString("name")] ?: continue
            val raw = item.opt("arguments") as? String ?: continue
            val args = try {
                JSONObject(raw)
            } catch (_: org.json.JSONException) {
                continue
            }
            var changed = false
            for (key in args.keys().asSequence().toList()) {
                val text = args.opt(key) as? String ?: continue
                val value: Any = when (schema.optJSONObject(key)?.optString("type")) {
                    "integer" -> text.toLongOrNull()?.takeIf { it.toString() == text } ?: continue
                    "boolean" -> text.toBooleanStrictOrNull() ?: continue
                    else -> continue
                }
                args.put(key, value)
                changed = true
            }
            if (changed) item.put("arguments", args.toString())
        }
    }
}
