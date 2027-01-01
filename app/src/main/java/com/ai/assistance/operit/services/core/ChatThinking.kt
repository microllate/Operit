package com.ai.assistance.operit.services.core

import android.content.Context
import com.ai.assistance.operit.api.chat.llmprovider.CodexEffort
import com.ai.assistance.operit.api.chat.llmprovider.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

// SharedPreferences.apply updates the process immediately, including other chat windows.
internal object ChatThinking {
    val changes = MutableStateFlow(0L)
    private fun prefs(context: Context) = context.getSharedPreferences("chat_thinking", Context.MODE_PRIVATE)
    private fun prefix(chat: String) = "${chat.length}:$chat:"
    internal fun key(chat: String, config: String, model: String) = prefix(chat) + "${config.length}:$config:$model"
    private fun key(chat: String, config: ModelConfigData) = key(chat, config.id, config.modelName)

    fun read(context: Context, chat: String?, config: ModelConfigData): String? =
        chat?.takeIf { it.isNotBlank() }?.let { prefs(context).getString(key(it, config), null) }

    fun save(context: Context, chat: String, config: ModelConfigData, option: String) {
        if (chat.isBlank() || option.isBlank()) return
        prefs(context).edit().putString(key(chat, config), option.trim()).apply()
        changes.update { it + 1 }
    }

    fun enabled(context: Context, chat: String?, config: ModelConfigData): Boolean? {
        if (chat.isNullOrBlank()) return null
        val id = "enabled:" + key(chat, config)
        val store = prefs(context)
        return if (store.contains(id)) store.getBoolean(id, false) else null
    }

    fun toggle(context: Context, chat: String, config: ModelConfigData, default: Boolean) {
        val next = !(enabled(context, chat, config) ?: default)
        prefs(context).edit().putBoolean("enabled:" + key(chat, config), next).apply()
        changes.update { it + 1 }
    }

    fun remove(context: Context, chat: String) {
        val store = prefs(context)
        val editor = store.edit()
        store.all.keys.filter { it.startsWith(prefix(chat)) || it.startsWith("enabled:" + prefix(chat)) }.forEach { editor.remove(it) }
        editor.apply()
        changes.update { it + 1 }
    }

    data class Selection(val overrideId: String?, val label: String)

    fun snapshot(context: Context, chat: String?, config: ModelConfigData, model: String, enabled: Boolean): Selection {
        val saved = read(context, chat, config)
        val mapping = ThinkingQualityMappingRegistry.resolve(
            config.apiProviderTypeId, model, config.apiEndpoint, config.thinkingConfigurations
        )
        val option = saved?.takeIf { mapping.optionFor(it) != null ||
            (config.apiProviderType == ApiProviderType.OPENAI_CODEX && CodexEffort.capability(model) == null) }
        val selected = option ?: config.thinkingOptionId
        val label = when {
            !enabled && !mapping.reasoningRequired -> ""
            mapping.directEffort -> CodexEffort.capability(model)?.wireEffort(selected)
                ?: selected.ifBlank { CodexEffort.DEFAULT }
            else -> mapping.optionFor(selected)?.displayLabel.orEmpty()
        }
        return Selection(option, label)
    }
}
