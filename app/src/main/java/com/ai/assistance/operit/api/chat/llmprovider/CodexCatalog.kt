package com.ai.assistance.operit.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.data.api.CodexAuthManager
import com.ai.assistance.operit.data.api.CodexOAuthProtocol
import com.ai.assistance.operit.data.model.ModelOption
import com.ai.assistance.operit.util.AppLogger
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** Account-scoped metadata only. Never persist authorization headers or catalog instructions. */
internal object CodexCatalog {
    private const val TTL = 300_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val client = OkHttpClient.Builder().followRedirects(false).callTimeout(10, TimeUnit.SECONDS).build()
    private val current = MutableStateFlow<List<CodexCapability>>(emptyList())
    val models = current.asStateFlow()
    @Volatile private var owner: String? = null
    @Volatile private var updated = 0L
    @Volatile private var lastAttempt = 0L
    private lateinit var cache: android.content.SharedPreferences

    @Synchronized
    fun bind(context: Context, account: String?) {
        cache = context.getSharedPreferences("codex_model_capabilities_v1", Context.MODE_PRIVATE)
        owner = account
        updated = 0L
        lastAttempt = 0L
        current.value = emptyList()
        if (account == null || cache.getString("account", null) != account) {
            cache.edit().clear().apply()
            return
        }
        try {
            current.value = Json.decodeFromString<List<CodexCapability>>(cache.getString("models", null) ?: return)
            updated = cache.getLong("updated", 0L)
        } catch (e: IllegalArgumentException) {
            AppLogger.w("CodexCatalog", "Invalid cached model metadata", e)
            cache.edit().clear().apply()
        }
    }

    private fun fresh() = current.value.isNotEmpty() && System.currentTimeMillis() - updated in 0L until TTL

    fun refreshIfDue(auth: CodexAuthManager) {
        if (owner == null || fresh() || System.currentTimeMillis() - lastAttempt in 0L until 30_000L) return
        scope.launch { load(auth) }
    }

    suspend fun load(auth: CodexAuthManager, force: Boolean = false): Result<List<ModelOption>> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val account = auth.currentAccountId() ?: throw IOException("Codex is not logged in")
                    if (!force && fresh() && owner == account) return@withLock Result.success(CodexEffort.choices(current.value))
                    if (!force && System.currentTimeMillis() - lastAttempt in 0L until 30_000L) {
                        return@withLock Result.failure(IOException("Codex model refresh temporarily unavailable"))
                    }
                    lastAttempt = System.currentTimeMillis()
                    val token = auth.getValidAccessToken()
                    check(account == auth.currentAccountId() && owner == account)
                    val request = Request.Builder().url(CodexOAuthProtocol.MODEL_CATALOG_ENDPOINT)
                        .header("Authorization", "Bearer $token")
                        .header("ChatGPT-Account-ID", account)
                        .header("originator", "operit")
                        .header("User-Agent", "Operit/${BuildConfig.VERSION_NAME}")
                        .header("Accept", "application/json")
                        .apply { auth.currentResidency()?.let { header("x-openai-internal-codex-residency", it) } }
                        .build()
                    val result = client.newCall(request).execute().use {
                        if (!it.isSuccessful) throw IOException("Codex models HTTP ${it.code}")
                        CodexEffort.parse(it.body?.string().orEmpty())
                    }
                    currentCoroutineContext().ensureActive()
                    synchronized(this@CodexCatalog) {
                        check(owner == account && account == auth.currentAccountId())
                        updated = System.currentTimeMillis()
                        cache.edit().putString("account", account).putLong("updated", updated)
                            .putString("models", Json.encodeToString(result)).apply()
                        current.value = result
                    }
                    Result.success(CodexEffort.choices(result))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastAttempt = System.currentTimeMillis()
                    AppLogger.w("CodexCatalog", "Model refresh failed: ${e.javaClass.simpleName}")
                    Result.failure(e)
                }
            }
        }
}
