package com.ai.assistance.operit.data.api

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.api.chat.llmprovider.CodexModelVariant
import com.ai.assistance.operit.util.AppLogger
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private fun nowSeconds() = System.currentTimeMillis() / 1000L

object CodexActivation {
    private const val TAG = "codex-activation"
    internal fun prefs(context: Context) = context.getSharedPreferences(TAG, Context.MODE_PRIVATE)

    fun enabled(context: Context, account: String) = prefs(context).getString("account", null) == account

    @Synchronized
    fun disable(context: Context) {
        if (!prefs(context).contains("generation")) return
        prefs(context).edit().remove("generation").remove("account").remove("model").remove("scheduledDue").apply()
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }

    @Synchronized
    fun enable(context: Context, account: String, model: String) {
        disable(context)
        val generation = UUID.randomUUID().toString()
        prefs(context).edit().putString("generation", generation).putString("account", account)
            .putString("model", CodexModelVariant.apiModelId(model)).apply()
        schedule(context, generation, 0L)
    }

    @Synchronized
    internal fun calibrate(context: Context, account: String, usage: CodexUsageSnapshot) {
        val state = prefs(context)
        if (!enabled(context, account)) return
        val generation = state.getString("generation", null) ?: return
        val weekly = usage.sevenDayWindow
        val due = if (weekly != null && weekly.remainingPercent == 0) {
            weekly.resetsAtEpochSeconds
        } else {
            usage.fiveHourWindow?.resetsAtEpochSeconds
        } ?: return
        val previous = state.getLong("scheduledDue", -1L)
        if (due <= nowSeconds() || due == previous) return
        // Install the replacement before retiring the previous pending alarm.
        schedule(context, generation, due)
        if (previous >= 0L) {
            WorkManager.getInstance(context).cancelUniqueWork("$TAG:$generation:$previous")
        }
    }

    @Synchronized
    internal fun schedule(context: Context, generation: String, due: Long, fromDue: Long? = null) {
        if (prefs(context).getString("generation", null) != generation) return
        if (fromDue != null && prefs(context).getLong("scheduledDue", fromDue) != fromDue) return
        val work = OneTimeWorkRequestBuilder<CodexActivationWorker>()
            .addTag(TAG)
            .setInputData(workDataOf("generation" to generation, "due" to due))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay((due + 5 - nowSeconds()).coerceAtLeast(0L), TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
            .build()
        val operation = WorkManager.getInstance(context).enqueueUniqueWork("$TAG:$generation:$due", ExistingWorkPolicy.KEEP, work)
        if (due != 0L) operation.result.get()
        prefs(context).edit().putLong("scheduledDue", due).apply()
    }
}

class CodexActivationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val prefs = CodexActivation.prefs(context)
    private val auth = CodexAuthManager.getInstance(context)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val generation = inputData.getString("generation") ?: return@withContext Result.success()
        val due = inputData.getLong("due", 0L)
        val account = prefs.getString("account", null) ?: return@withContext Result.success()
        val model = prefs.getString("model", null) ?: return@withContext Result.success()
        fun active() = !isStopped && prefs.getString("generation", null) == generation &&
            prefs.getLong("scheduledDue", due) == due && auth.currentAccountId() == account
        if (!active()) return@withContext Result.success()
        try {
            val usage = auth.fetchUsageForActivation().getOrThrow()
            val window = usage.fiveHourWindow ?: return@withContext Result.retry()
            val reset = window.resetsAtEpochSeconds ?: return@withContext Result.retry()
            val now = nowSeconds()
            val weekly = usage.sevenDayWindow
            val deadline = if (due == 0L) reset else due
            val next = when {
                weekly != null && weekly.remainingPercent == 0 -> weekly.resetsAtEpochSeconds
                due == 0L && reset > now -> reset
                due > now -> null
                window.usedPercent > 0 -> reset
                prefs.getLong("sent:$account", -1L) == deadline -> reset
                else -> {
                    val token = auth.getValidAccessToken()
                    ensureActive()
                    if (!active()) return@withContext Result.success()
                    // Persist before POST: a killed process or ambiguous timeout must not replay it.
                    if (!prefs.edit().putLong("sent:$account", deadline).commit()) return@withContext Result.retry()
                    if (!activate(account, model, token)) AppLogger.w("CodexActivation", "Request not completed")
                    ensureActive()
                    if (!active()) return@withContext Result.success()
                    auth.fetchUsageForActivation().getOrThrow().fiveHourWindow?.resetsAtEpochSeconds
                }
            }
            if (next == null || next <= nowSeconds() || next <= due) return@withContext Result.retry()
            if (active()) CodexActivation.schedule(applicationContext, generation, next, fromDue = due)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("CodexActivation", "Quota scheduling failed: ${e.javaClass.simpleName}")
            Result.retry()
        }
    }

    private fun activate(account: String, model: String, token: String): Boolean {
        val input = JSONObject().put("role", "user").put("content", "Reply only OK.")
        val body = JSONObject().put("model", model).put("instructions", "Be concise.")
            .put("input", JSONArray().put(input)).put("stream", true).put("store", false)
        val request = Request.Builder().url(CodexOAuthProtocol.CODEX_RESPONSES_ENDPOINT)
            .header("Authorization", "Bearer $token").header("ChatGPT-Account-ID", account)
            .header("originator", "operit").header("User-Agent", "Operit/${BuildConfig.VERSION_NAME}")
            .header("Accept", "text/event-stream")
            .apply { auth.currentResidency()?.let { header("x-openai-internal-codex-residency", it) } }
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return false
            val source = response.body?.source() ?: throw IOException("Empty activation response")
            while (!isStopped) {
                val line = source.readUtf8Line() ?: break
                if (line.startsWith("event:") && line.substringAfter(':').trim() == "response.completed") return true
            }
            return false
        }
    }

    private companion object {
        val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
            .callTimeout(60, TimeUnit.SECONDS).build()
    }
}
