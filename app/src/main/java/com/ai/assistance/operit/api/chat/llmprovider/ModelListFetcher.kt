package com.ai.assistance.operit.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelOption
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject

/** 模型列表获取工具，用于从不同API提供商获取可用模型列表 */
object ModelListFetcher {
    private const val TAG = "ModelListFetcher"
    private const val API_KEY_LOG_MASK = "API_KEY_HIDDEN"
    private val SENSITIVE_QUERY_PARAMETER_NAMES =
            setOf(
                    "key",
                    "api_key",
                    "apikey",
                    "access_token",
                    "token",
                    "authorization",
                    "auth",
                    "password",
                    "secret",
                    "client_secret"
            )
    private val KIMI_CODING_MODELS =
            listOf("kimi-for-coding")

    // 使用更长的超时时间
    private val client =
            UnsafeModelSsl.apply(
                    OkHttpClient.Builder()
                            .connectTimeout(30, TimeUnit.SECONDS)
                            .readTimeout(30, TimeUnit.SECONDS)
                            .writeTimeout(30, TimeUnit.SECONDS)
            ).build()

    /**
     * 从API端点URL派生出模型列表URL
     *
     * @param apiEndpoint 完整的API端点URL (如 https://api.openai.com/v1/chat/completions)
     * @param apiProviderType API提供商类型
     * @return 用于获取模型列表的URL
     */
    fun getModelsListUrl(apiEndpoint: String, apiProviderType: ApiProviderType): String {
        AppLogger.d(TAG, "生成模型列表URL，API端点: ${sanitizeUrlForLog(apiEndpoint)}, 提供商类型: $apiProviderType")

        val modelsUrl =
                when (apiProviderType) {
                    ApiProviderType.GOOGLE,
                    ApiProviderType.GEMINI_GENERIC -> {
                        // 对于Gemini API，直接使用提供的端点或默认端点
                        if (apiEndpoint.contains("generativelanguage.googleapis.com")) {
                            // 如果端点已经是模型列表URL，直接使用
                            if (apiEndpoint.endsWith("/models")) {
                                apiEndpoint
                            } else {
                                // 否则构造标准模型列表URL
                                val version = if (apiEndpoint.contains("/v1/")) "v1" else "v1beta"
                                "https://generativelanguage.googleapis.com/$version/models"
                            }
                        } else if (apiEndpoint.contains("aiplatform.googleapis.com") ||
                                        apiEndpoint.contains("vertex")
                        ) {
                            // Vertex AI格式
                            val projectMatch = Regex("projects/([^/]+)").find(apiEndpoint)
                            val locationMatch = Regex("locations/([^/]+)").find(apiEndpoint)

                            if (projectMatch != null && locationMatch != null) {
                                val project = projectMatch.groupValues[1]
                                val location = locationMatch.groupValues[1]
                                "https://$location-aiplatform.googleapis.com/v1/projects/$project/locations/$location/publishers/google/models"
                            } else {
                                "https://generativelanguage.googleapis.com/v1beta/models"
                            }
                        } else {
                            // 默认使用直接API
                            "https://generativelanguage.googleapis.com/v1beta/models"
                        }
                    }
                    else -> "${extractBaseUrl(apiEndpoint)}/v1/models" // 默认尝试OpenAI兼容格式
                }

        AppLogger.d(TAG, "生成的模型列表URL: ${sanitizeUrlForLog(modelsUrl)}")
        return modelsUrl
    }

    private fun sanitizeUrlForLog(rawUrl: String, apiKey: String = ""): String {
        var sanitizedUrl = rawUrl
        if (apiKey.isNotBlank()) {
            sanitizedUrl = sanitizedUrl.replace(apiKey, API_KEY_LOG_MASK)
        }
        SENSITIVE_QUERY_PARAMETER_NAMES.forEach { parameterName ->
            sanitizedUrl =
                    Regex("([?&]${Regex.escape(parameterName)}=)([^&#]*)", RegexOption.IGNORE_CASE)
                            .replace(sanitizedUrl) { matchResult ->
                                "${matchResult.groupValues[1]}$API_KEY_LOG_MASK"
                            }
        }
        return sanitizedUrl
    }

    private fun extractBaseUrl(fullUrl: String): String {
        return try {
            val url = URL(fullUrl)
            val path = url.path

            // 查找版本路径，例如 /v1, /v2
            val versionPathRegex = Regex("/v\\d+")
            val match = versionPathRegex.find(path)

            if (match != null) {
                // 截取到版本路径之前的部分
                val pathBeforeVersion = path.substring(0, match.range.first)
                val finalUrl = "${url.protocol}://${url.authority}$pathBeforeVersion"
                AppLogger.d(TAG, "从 ${sanitizeUrlForLog(fullUrl)} 提取基本URL: ${sanitizeUrlForLog(finalUrl)} (找到版本路径 ${match.value})")
                finalUrl
            } else {
                // 如果找不到版本路径，则返回原始URL的主机部分，这通常是安全的备选方案
                val finalUrl = "${url.protocol}://${url.authority}"
                AppLogger.d(TAG, "从 ${sanitizeUrlForLog(fullUrl)} 提取基本URL: ${sanitizeUrlForLog(finalUrl)} (未找到版本路径)")
                finalUrl
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "URL解析错误: $e")
            fullUrl
        }
    }

    /**
     * 获取模型列表
     *
     * @param context Android Context
     * @param apiKey API密钥
     * @param apiEndpoint 完整的API端点URL
     * @param apiProviderType API提供商类型
     * @return 模型列表结果
     */
    suspend fun getModelsList(
            context: Context,
            apiKey: String,
            apiEndpoint: String,
            apiProviderType: ApiProviderType = ApiProviderType.OPENAI_GENERIC
    ): Result<List<ModelOption>> {
        AppLogger.d(TAG, "开始获取模型列表: 端点=${sanitizeUrlForLog(apiEndpoint, apiKey)}, 提供商=${apiProviderType.name}")

        if (apiProviderType == ApiProviderType.OPENAI_CODEX) return CodexCatalog.load(com.ai.assistance.operit.data.api.CodexAuthManager.getInstance(context), force = true)
        return withContext(Dispatchers.IO) {
            val maxRetries = 2
            var retryCount = 0
            var lastException: Exception? = null

            while (retryCount <= maxRetries) {
                try {
                    val completedEndpoint =
                            EndpointCompleter.completeEndpoint(apiEndpoint, apiProviderType)

                    // 根据提供商类型获取模型列表URL
                    val modelsUrl = getModelsListUrl(completedEndpoint, apiProviderType)
                    val providerRequiresApiKey =
                            ApiProviderConfigs.requiresApiKey(apiProviderType, completedEndpoint)
                    AppLogger.d(TAG, "准备发送请求到: ${sanitizeUrlForLog(modelsUrl, apiKey)}, 尝试次数: ${retryCount + 1}/${maxRetries + 1}")

                    val requestBuilder =
                            Request.Builder()
                                    .url(modelsUrl)
                                    .addHeader("Content-Type", "application/json")

                    // 根据不同供应商添加不同的认证头
                    when (apiProviderType) {
                        ApiProviderType.GOOGLE,
                        ApiProviderType.GEMINI_GENERIC -> {
                            // Google Gemini API 使用 API 密钥作为查询参数
                            val urlWithKey =
                                    modelsUrl
                                            .toHttpUrl()
                                            .newBuilder()
                                            .setQueryParameter("key", apiKey)
                                            .build()
                            AppLogger.d(
                                    TAG,
                                    "添加Google API密钥，完整URL: ${sanitizeUrlForLog(urlWithKey.toString(), apiKey)}"
                            )
                            requestBuilder.url(urlWithKey)
                        }
                        else -> {
                            if (apiKey.isNotBlank()) {
                                AppLogger.d(TAG, "使用Bearer认证方式")
                                requestBuilder.addHeader("Authorization", "Bearer $apiKey")
                            } else if (providerRequiresApiKey) {
                                AppLogger.d(TAG, "当前提供商需要API Key，但当前请求未提供认证头")
                            } else {
                                AppLogger.d(TAG, "当前提供商允许无API Key访问，跳过认证头")
                            }
                        }
                    }

                    val request = requestBuilder.get().build()

                    AppLogger.d(TAG, "发送HTTP请求: ${sanitizeUrlForLog(request.url.toString(), apiKey)}")
                    val response = client.newCall(request).execute()

                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string() ?: context.getString(R.string.model_fetch_no_error_details)
                        val responseCode = response.code
                        response.close()
                        AppLogger.e(TAG, "API请求失败: 状态码=$responseCode, 错误=$errorBody")
                        return@withContext Result.failure(IOException(context.getString(R.string.model_fetch_api_failed, responseCode, errorBody)))
                    }

                    val responseBody = response.body?.string()
                    response.close()
                    if (responseBody == null) {
                        AppLogger.e(TAG, "响应体为空")
                        return@withContext Result.failure(IOException(context.getString(R.string.model_fetch_response_empty)))
                    }

                    AppLogger.d(
                            TAG,
                            "收到响应: ${responseBody.take(200)}${if (responseBody.length > 200) "..." else ""}"
                    )

                    // 根据提供商类型解析响应
                    val modelOptions =
                            try {
                                when (apiProviderType) {
                                    ApiProviderType.GOOGLE,
                                    ApiProviderType.GEMINI_GENERIC -> parseGoogleModelResponse(context, responseBody)
                                    else -> parseOpenAIModelResponse(context, responseBody) // 默认尝试OpenAI格式
                                }
                            } catch (e: Exception) {
                                AppLogger.e(TAG, "解析响应失败: ${e.message}")
                                return@withContext Result.failure(e)
                            }

                    AppLogger.d(TAG, "成功解析模型列表，共获取 ${modelOptions.size} 个模型")
                    return@withContext Result.success(modelOptions)
                } catch (e: SocketTimeoutException) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "连接超时: ${e.message}", e)
                    AppLogger.d(TAG, "网络超时，尝试重试 $retryCount/$maxRetries")

                    if (retryCount <= maxRetries) {
                        // 指数退避重试
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, "延迟 ${delayTime}ms 后重试")
                        delay(delayTime)
                    }
                } catch (e: IOException) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "IO异常: ${e.message}", e)
                    AppLogger.d(TAG, "IO异常，尝试重试 $retryCount/$maxRetries")

                    if (retryCount <= maxRetries) {
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, "延迟 ${delayTime}ms 后重试")
                        delay(delayTime)
                    }
                } catch (e: UnknownHostException) {
                    AppLogger.e(TAG, "无法连接到服务器，域名解析失败", e)
                    return@withContext Result.failure(IOException(context.getString(R.string.modellist_error_cannot_connect), e))
                } catch (e: Exception) {
                    lastException = e
                    retryCount++
                    AppLogger.e(TAG, "获取模型列表失败: ${e.message}", e)

                    if (retryCount <= maxRetries) {
                        // 指数退避重试
                        val delayTime = 1000L * retryCount
                        AppLogger.d(TAG, "延迟 ${delayTime}ms 后重试")
                        delay(delayTime)
                    }
                }
            }

            // 所有重试都失败
            AppLogger.e(TAG, "超过最大重试次数，获取模型列表失败")
            Result.failure(lastException ?: IOException(context.getString(R.string.modellist_error_fetch_failed)))
        }
    }

    /** 解析OpenAI格式的模型响应 格式: {"data": [{"id": "model-id", "object": "model", ...}, ...]} */
    private fun parseOpenAIModelResponse(context: Context, jsonResponse: String): List<ModelOption> {
        val modelList = mutableListOf<ModelOption>()

        try {
            val jsonObject = JSONObject(jsonResponse)
            if (!jsonObject.has("data")) {
                AppLogger.e(TAG, "OpenAI响应格式错误: 缺少'data'字段")
                throw JSONException(context.getString(R.string.modellist_error_missing_data))
            }

            val dataArray = jsonObject.getJSONArray("data")
            AppLogger.d(TAG, "解析OpenAI格式响应: 发现 ${dataArray.length()} 个模型")

            for (i in 0 until dataArray.length()) {
                val modelObj = dataArray.getJSONObject(i)
                val id = modelObj.getString("id")
                modelList.add(ModelOption(id = id, name = id))
            }
        } catch (e: JSONException) {
            AppLogger.e(TAG, "解析OpenAI格式JSON失败: ${e.message}", e)
            throw e
        }

        // 按照模型名称排序
        return modelList.sortedBy { it.id }
    }

    private fun parseGoogleModelResponse(context: Context, jsonResponse: String): List<ModelOption> {
        val modelList = mutableListOf<ModelOption>()

        try {
            val jsonObject = JSONObject(jsonResponse)

            // 检查是否包含"models"字段（Gemini API格式）
            if (jsonObject.has("models")) {
                val modelsArray = jsonObject.getJSONArray("models")
                AppLogger.d(TAG, "解析Google Gemini API格式响应: 发现 ${modelsArray.length()} 个模型")

                for (i in 0 until modelsArray.length()) {
                    val modelObj = modelsArray.getJSONObject(i)
                    val id = modelObj.getString("name").split("/").last()
                    val displayName = modelObj.optString("displayName", id)
                    val baseModelId = modelObj.optString("baseModelId", "")

                    // 只添加支持generateContent的模型，通过检查supportedGenerationMethods字段
                    val supportedMethods =
                            try {
                                if (modelObj.has("supportedGenerationMethods")) {
                                    val methods =
                                            modelObj.getJSONArray("supportedGenerationMethods")
                                    val methodsList = mutableListOf<String>()
                                    for (j in 0 until methods.length()) {
                                        methodsList.add(methods.getString(j))
                                    }
                                    methodsList
                                } else {
                                    listOf("generateContent") // 假设支持
                                }
                            } catch (e: Exception) {
                                listOf("generateContent") // 出错时默认支持
                            }

                    if (supportedMethods.contains("generateContent")) {
                        // 使用基本模型ID作为下拉列表中的选项
                        val finalId = if (baseModelId.isNotEmpty()) baseModelId else id
                        modelList.add(ModelOption(id = finalId, name = displayName))
                    }
                }
            }
            // 检查Vertex AI格式
            else if (jsonObject.has("models") || jsonObject.has("publisher_models")) {
                val modelsArray =
                        if (jsonObject.has("models")) {
                            jsonObject.getJSONArray("models")
                        } else {
                            jsonObject.getJSONArray("publisher_models")
                        }

                AppLogger.d(TAG, "解析Vertex AI格式响应: 发现 ${modelsArray.length()} 个模型")

                for (i in 0 until modelsArray.length()) {
                    val modelObj = modelsArray.getJSONObject(i)
                    val fullName = modelObj.getString("name")
                    val id = fullName.split("/").last()
                    val displayName = modelObj.optString("displayName", id)

                    // 过滤只添加Gemini模型
                    if (id.contains("gemini")) {
                        modelList.add(ModelOption(id = id, name = displayName))
                    }
                }
            } else {
                AppLogger.e(TAG, "Google响应格式错误: 未找到'models'字段")
                throw JSONException(context.getString(R.string.modellist_error_missing_models))
            }
        } catch (e: JSONException) {
            AppLogger.e(TAG, "解析Google模型JSON失败: ${e.message}", e)
            throw e
        }

        return modelList.sortedBy { it.id }
    }
}
