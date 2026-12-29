package com.ai.assistance.operit.ui.features.settings.sections

import android.annotation.SuppressLint
import androidx.annotation.StringRes
import com.ai.assistance.operit.util.AppLogger
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.llmprovider.FirstRequestCapture
import com.ai.assistance.operit.api.chat.llmprovider.EndpointCompleter
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.CodexChoice
import com.ai.assistance.operit.api.chat.llmprovider.CodexEffort
import com.ai.assistance.operit.api.chat.llmprovider.CodexCatalog
import com.ai.assistance.operit.api.chat.llmprovider.ModelListFetcher
import com.ai.assistance.operit.data.api.CodexActivation
import com.ai.assistance.operit.data.api.CodexAuthManager
import com.ai.assistance.operit.data.api.CodexUsageSnapshot
import com.ai.assistance.operit.data.api.CodexUsageWindow
import com.ai.assistance.operit.data.collects.ApiProviderConfigs
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ModelOption
import com.ai.assistance.operit.data.preferences.CodexAuthState
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.ui.common.input.bringIntoViewOnImeFocus
import com.ai.assistance.operit.ui.features.settings.DebouncedModelConfigAutoSaveEffect
import com.ai.assistance.operit.ui.features.settings.ModelConfigSaveCoordinator
import com.ai.assistance.operit.ui.common.icons.providerLogoColorFilter
import com.ai.assistance.operit.ui.common.icons.rememberProviderLogoPainter
import com.ai.assistance.operit.ui.features.settings.RegisterModelConfigSaveAction
import com.ai.assistance.operit.ui.features.codex.CodexLoginDialog
import com.ai.assistance.operit.util.LocationUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

val TAG = "ModelApiSettings"

private val modelApiSettingsSaveMutex = Mutex()

internal enum class ProviderRegionWarningType {
    OVERSEAS,
    INTERNATIONAL_PROXY
}

internal fun providerRegionWarningType(providerType: ApiProviderType?): ProviderRegionWarningType? =
    when (providerType) {
        ApiProviderType.OPENROUTER,
        ApiProviderType.FOUR_ROUTER -> ProviderRegionWarningType.INTERNATIONAL_PROXY
        ApiProviderType.OPENAI,
        ApiProviderType.XAI,
        ApiProviderType.GOOGLE,
        ApiProviderType.ANTHROPIC,
        ApiProviderType.MISTRAL,
        ApiProviderType.NVIDIA,
        ApiProviderType.NOUS_PORTAL -> ProviderRegionWarningType.OVERSEAS
        else -> null
    }

@StringRes
private fun ProviderRegionWarningType.messageResource(): Int =
    when (this) {
        ProviderRegionWarningType.OVERSEAS -> R.string.overseas_provider_warning
        ProviderRegionWarningType.INTERNATIONAL_PROXY -> R.string.international_proxy_provider_warning
    }

private data class ProviderSelectionOption(
    val id: String,
    val displayName: String
)

private data class ProviderSelectionGroup(
    @StringRes val titleResId: Int,
    val providers: List<ProviderSelectionOption>
)

@Composable
@SuppressLint("MissingPermission")
fun ModelApiSettingsSection(
        config: ModelConfigData,
        configManager: ModelConfigManager,
        saveCoordinator: ModelConfigSaveCoordinator,
        showNotification: (String) -> Unit,
) {
    val context = LocalContext.current
    var captureNextRequest by remember { mutableStateOf(FirstRequestCapture.isArmed(context)) }
    val scope = rememberCoroutineScope()
    val codexAuthManager = remember { CodexAuthManager.getInstance(context) }
    val codexAuthState by codexAuthManager.authState.collectAsState()
    val persistedCodexUsage by codexAuthManager.usageSnapshotFlow.collectAsState(initial = null)
    var accountExpanded by rememberSaveable(config.id) { mutableStateOf(false) }
    var toolsExpanded by rememberSaveable(config.id) { mutableStateOf(false) }
    var showCodexLoginDialog by remember(config.id) { mutableStateOf(false) }
    var codexUsageLoading by remember(config.id) { mutableStateOf(false) }
    var codexUsageError by remember(config.id) { mutableStateOf(false) }
    var codexUsageNow by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

    // 区域告警类型；null 表示当前无需显示。
    var regionWarningType by remember(config.id) { mutableStateOf<ProviderRegionWarningType?>(null) }

    fun getDefaultModelName(providerTypeId: String): String {
        val providerType = ApiProviderType.fromProviderTypeId(providerTypeId) ?: return ""
        return ApiProviderConfigs.getDefaultModelName(providerType)
    }

    fun getEndpointOptions(providerTypeId: String): List<Pair<String, String>>? {
        val providerType = ApiProviderType.fromProviderTypeId(providerTypeId) ?: return null
        return ApiProviderConfigs.getEndpointOptions(providerType)
            ?.map { it.endpoint to it.label }
    }

    // API编辑状态
    var apiEndpointInput by remember(config.id) { mutableStateOf(config.apiEndpoint) }
    var apiKeyInput by remember(config.id) { mutableStateOf(config.apiKey) }
    var modelNameInput by remember(config.id) { mutableStateOf(config.modelName) }
    var codexEffort by remember(config.id, config.thinkingOptionId) {
        mutableStateOf(config.thinkingOptionId.ifBlank { CodexEffort.DEFAULT })
    }
    var editCustomModel by remember(config.id) { mutableStateOf(false) }
    var selectedProviderTypeId by remember(config.id) { mutableStateOf(config.apiProviderTypeId) }
    var hasInitializedProviderEndpointSync by remember(config.id) { mutableStateOf(false) }
    var previousProviderTypeId by remember(config.id) { mutableStateOf(config.apiProviderTypeId) }
    val selectedApiProvider = ApiProviderType.fromProviderTypeId(selectedProviderTypeId)
    val isCodexProvider = selectedApiProvider == ApiProviderType.OPENAI_CODEX
    val catalog by CodexCatalog.models.collectAsState()
    var refreshingCatalog by remember { mutableStateOf(false) }
    suspend fun refreshCatalog(force: Boolean) {
        refreshingCatalog = true
        try {
            CodexCatalog.load(codexAuthManager, force).onFailure {
                showNotification(context.getString(R.string.get_models_list_failed, it.message.orEmpty()))
            }
        } finally {
            refreshingCatalog = false
        }
    }
    LaunchedEffect(isCodexProvider, codexAuthState?.accountId) {
        if (isCodexProvider && codexAuthState != null) refreshCatalog(false)
    }
    val codexUsage = persistedCodexUsage
        ?.takeIf { it.accountId == codexAuthState?.accountId }
        ?.usage

    LaunchedEffect(codexAuthState?.accountId) {
        codexUsageError = false
    }

    LaunchedEffect(codexUsage, accountExpanded) {
        while (isActive && accountExpanded && codexUsage != null) {
            codexUsageNow = System.currentTimeMillis() / 1000L
            delay(60_000L)
        }
    }

    fun refreshCodexUsage() {
        if (!isCodexProvider || codexAuthState == null || codexUsageLoading) return
        scope.launch {
            codexUsageLoading = true
            codexUsageError = false
            val result = codexAuthManager.fetchUsage()
            result.exceptionOrNull()?.let { error ->
                AppLogger.e(TAG, "获取 Codex 额度失败", error)
            }
            codexUsageError = result.isFailure
            codexUsageLoading = false
        }
    }

    // 图片处理配置状态
    var enableDirectImageProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectImageProcessing) }

    var enableDirectAudioProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectAudioProcessing) }

    var enableDirectVideoProcessingInput by remember(config.id) { mutableStateOf(config.enableDirectVideoProcessing) }
    
    // Google Search Grounding 配置状态 (仅Gemini)
    var enableGoogleSearchInput by remember(config.id) { mutableStateOf(config.enableGoogleSearch) }

    var enableCodexWebSearchInput by remember(config.id) {
        mutableStateOf(config.enableCodexWebSearch)
    }

    // Tool Call配置状态
    var enableToolCallInput by remember(config.id) { mutableStateOf(config.enableToolCall) }

    LaunchedEffect(selectedProviderTypeId) {
        if (isCodexProvider) {
            enableDirectImageProcessingInput = true
            enableDirectAudioProcessingInput = false
            enableDirectVideoProcessingInput = false
            enableToolCallInput = true
        }
    }

    data class ApiAutoSaveState(
        val apiEndpoint: String,
        val apiKey: String,
        val modelName: String,
        val codexEffort: String?,
        val providerTypeId: String,
        val provider: ApiProviderType,
        val enableDirectImageProcessing: Boolean,
        val enableDirectAudioProcessing: Boolean,
        val enableDirectVideoProcessing: Boolean,
        val enableGoogleSearch: Boolean,
        val enableCodexWebSearch: Boolean,
        val enableToolCall: Boolean,
    )

    // 保存设置的通用函数
    suspend fun persist(state: ApiAutoSaveState) {
        modelApiSettingsSaveMutex.withLock {
            withContext(Dispatchers.IO) {
                configManager.updateApiSettingsFull(
                    configId = config.id,
                    apiKey = state.apiKey,
                    apiEndpoint = state.apiEndpoint,
                    modelName = state.modelName,
                    codexEffort = state.codexEffort,
                    apiProviderType = state.provider,
                    apiProviderTypeId = state.providerTypeId,
                    enableDirectImageProcessing = state.enableDirectImageProcessing,
                    enableDirectAudioProcessing = state.enableDirectAudioProcessing,
                    enableDirectVideoProcessing = state.enableDirectVideoProcessing,
                    enableGoogleSearch = state.enableGoogleSearch,
                    enableCodexWebSearch = state.enableCodexWebSearch,
                    enableToolCall = state.enableToolCall,
                )

                EnhancedAIService.refreshAllServices(
                    configManager.appContext
                )
            }
        }
    }

    fun buildAutoSaveState(): ApiAutoSaveState {
        return ApiAutoSaveState(
            apiEndpoint = apiEndpointInput,
            apiKey = apiKeyInput,
            modelName = modelNameInput,
            codexEffort = if (isCodexProvider) codexEffort else null,
            providerTypeId = selectedProviderTypeId,
            provider = requireNotNull(selectedApiProvider),
            enableDirectImageProcessing = enableDirectImageProcessingInput,
            enableDirectAudioProcessing = enableDirectAudioProcessingInput,
            enableDirectVideoProcessing = enableDirectVideoProcessingInput,
            enableGoogleSearch = enableGoogleSearchInput,
            enableCodexWebSearch = enableCodexWebSearchInput,
            enableToolCall = enableToolCallInput,
        )
    }

    suspend fun flushSettings(showSuccess: Boolean) {
        val state = buildAutoSaveState()
        try {
            AppLogger.d(
                TAG,
                "保存API设置: apiKey=${state.apiKey.take(5)}..., endpoint=${state.apiEndpoint}, model=${state.modelName}, providerType=${state.provider.name}"
            )
            persist(state)
            AppLogger.d(TAG, "API设置保存完成并刷新服务")
            if (showSuccess) {
                showNotification(context.getString(R.string.api_settings_saved))
            }
        } catch (e: Exception) {
            if (showSuccess) {
                showNotification((e.message ?: context.getString(R.string.save_failed)))
            } else {
                AppLogger.e(TAG, "API设置自动保存失败: ${e.message}", e)
            }
            throw e
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "api:${config.id}",
        action = { showSuccess -> flushSettings(showSuccess) }
    )

    DebouncedModelConfigAutoSaveEffect(
        effectKey = config.id,
        valueProvider = { buildAutoSaveState() },
        persist = { state -> persist(state) },
        onError = { e ->
            showNotification((e.message ?: context.getString(R.string.auto_save_failed)))
        }
    )

    // 根据API提供商获取默认的API端点URL
    fun getDefaultApiEndpoint(providerType: ApiProviderType): String {
        return ApiProviderConfigs.getDefaultApiEndpoint(providerType)
    }

    // 添加一个函数检查当前API端点是否为某个提供商的默认端点
    fun isDefaultApiEndpoint(endpoint: String): Boolean {
        return ApiProviderConfigs.isDefaultApiEndpoint(endpoint)
    }

    // 当API提供商改变时更新端点
    LaunchedEffect(selectedProviderTypeId) {
        AppLogger.d("ModelApiSettingsSection", "API提供商改变")
        // 仅对明确归类的海外官方服务或国际中转服务进行地域提醒。
        val warningType = providerRegionWarningType(selectedApiProvider)
        if (warningType != null) {
            val inChina = LocationUtils.isDeviceInMainlandChina(context)
            regionWarningType = warningType.takeIf { inChina }
            if (inChina) {
                AppLogger.d(
                    "ModelApiSettingsSection",
                    "检测到位于中国大陆，显示 ${warningType.name} 提醒"
                )
                showNotification(context.getString(warningType.messageResource()))
            } else {
                AppLogger.d("ModelApiSettingsSection", "检测到位于海外")
            }
        } else {
            regionWarningType = null
        }

        val shouldSyncEndpointByProviderChange = hasInitializedProviderEndpointSync
        hasInitializedProviderEndpointSync = true
        if (!shouldSyncEndpointByProviderChange) {
            // 首次进入页面时保留持久化配置，避免把用户已选择的端点覆盖成默认值。
            if (selectedApiProvider == ApiProviderType.OPENAI_CODEX) {
                apiEndpointInput = getDefaultApiEndpoint(selectedApiProvider)
            }
            return@LaunchedEffect
        }

        if (selectedApiProvider == null) {
            previousProviderTypeId = selectedProviderTypeId
            return@LaunchedEffect
        }

        val previousProvider = ApiProviderType.fromProviderTypeId(previousProviderTypeId)
        val previousDefaultEndpoint =
            previousProvider?.let { getDefaultApiEndpoint(it) }.orEmpty()
        val shouldApplyNewProviderDefault =
            selectedApiProvider == ApiProviderType.OPENAI_CODEX ||
            apiEndpointInput.isEmpty() ||
                isDefaultApiEndpoint(apiEndpointInput) ||
                (previousDefaultEndpoint.isNotEmpty() && apiEndpointInput == previousDefaultEndpoint)

        if (shouldApplyNewProviderDefault) {
            apiEndpointInput = getDefaultApiEndpoint(selectedApiProvider)
        }
        previousProviderTypeId = selectedProviderTypeId
    }

    // 模型列表状态
    var isLoadingModels by remember { mutableStateOf(false) }
    var showModelsDialog by remember { mutableStateOf(false) }
    var modelsList by remember { mutableStateOf<List<ModelOption>>(emptyList()) }
    var modelLoadError by remember { mutableStateOf<String?>(null) }
    var showEndpointDialog by remember(config.id) { mutableStateOf(false) }

    // 检查是否未填写API密钥（仅用于UI显示）
    val isUsingDefaultApiKey = apiKeyInput.isBlank()
    val providerRequiresApiKey =
        ApiProviderConfigs.requiresApiKey(selectedProviderTypeId, apiEndpointInput)
    val canUseKeylessModelUi = !providerRequiresApiKey
    val canEditModelName = canUseKeylessModelUi || !isUsingDefaultApiKey
    val canRequestModelList = when {
        isCodexProvider -> codexAuthState != null && apiEndpointInput.isNotBlank()
        else ->
            apiEndpointInput.isNotBlank() &&
                (!providerRequiresApiKey || (!isUsingDefaultApiKey && apiKeyInput.isNotBlank()))
    }
    val endpointOptions = getEndpointOptions(selectedProviderTypeId)
    val selectableEndpointOptions =
        when {
            endpointOptions != null -> endpointOptions
            selectedApiProvider != null -> {
                val defaultEndpoint = getDefaultApiEndpoint(selectedApiProvider)
                if (defaultEndpoint.isNotBlank()) {
                    listOf(defaultEndpoint to defaultEndpoint)
                } else {
                    emptyList()
                }
            }
            else -> emptyList()
        }

    suspend fun fetchAvailableModels(): Result<List<ModelOption>> {
        return when {
            isCodexProvider -> CodexCatalog.load(codexAuthManager, force = true)
            else ->
                ModelListFetcher.getModelsList(
                    context,
                    apiKeyInput,
                    apiEndpointInput,
                    requireNotNull(selectedApiProvider)
                )
        }
    }
    // 移除了强制锁定模型名称的逻辑，允许用户自由修改

    Card(
            modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            var showApiProviderDialog by remember { mutableStateOf(false) }
            SettingsSelectorRow(
                title = stringResource(R.string.api_provider),
                value = getProviderDisplayName(selectedProviderTypeId, context),
                onClick = { showApiProviderDialog = true }
            )

            if (showApiProviderDialog) {
                ApiProviderDialog(
                        onDismissRequest = { showApiProviderDialog = false },
                        onProviderSelected = { provider ->
                            if (provider.id != selectedProviderTypeId) {
                                selectedProviderTypeId = provider.id
                                modelNameInput = getDefaultModelName(provider.id)
                                codexEffort = CodexEffort.DEFAULT
                                apiKeyInput = ""
                            }
                            showApiProviderDialog = false
                        }
                )
            }

            regionWarningType?.let { warningType ->
                SettingsInfoBanner(text = stringResource(warningType.messageResource()))
            }

            if (!isCodexProvider) {
                SettingsTextField(
                        title = stringResource(R.string.api_endpoint),
                        subtitle = stringResource(R.string.api_endpoint_placeholder),
                        value = apiEndpointInput,
                        onValueChange = {
                            apiEndpointInput = it.replace("\n", "").replace("\r", "").replace(" ", "")
                        },
                        enabled = true,
                        keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next
                        ),
                        trailingContent =
                                if (selectableEndpointOptions.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { showEndpointDialog = true }) {
                                            Icon(
                                                imageVector = Icons.Default.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                } else {
                                    null
                                }
                )

                if (showEndpointDialog && selectableEndpointOptions.isNotEmpty()) {
                    Dialog(onDismissRequest = { showEndpointDialog = false }) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = stringResource(R.string.api_endpoint),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                selectableEndpointOptions.forEach { (endpoint, label) ->
                                    val isSelected = apiEndpointInput == endpoint
                                    Column(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable {
                                                    apiEndpointInput = endpoint
                                                    showEndpointDialog = false
                                                }
                                                .background(
                                                    if (isSelected) {
                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                                    } else {
                                                        MaterialTheme.colorScheme.surface
                                                    }
                                                )
                                                .padding(vertical = 10.dp, horizontal = 12.dp)
                                    ) {
                                        Text(
                                            text = endpoint,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (label.isNotBlank() && label != endpoint) {
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                        }
                    }
                }

            val completedEndpoint =
                selectedApiProvider?.let {
                    EndpointCompleter.completeEndpoint(apiEndpointInput, it)
                } ?: apiEndpointInput
            if (completedEndpoint != apiEndpointInput) {
                Text(
                    text = stringResource(R.string.actual_request_url, completedEndpoint),
                    style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.endpoint_completion_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val apiKeyInteractionSource = remember { MutableInteractionSource() }
                val isApiKeyFocused by apiKeyInteractionSource.collectIsFocusedAsState()

                SettingsTextField(
                        title = stringResource(R.string.api_key),
                        subtitle =
                                if (isUsingDefaultApiKey)
                                        stringResource(R.string.api_key_placeholder_default)
                                else
                                        stringResource(R.string.api_key_placeholder_custom),
                        value = if (isUsingDefaultApiKey) "" else apiKeyInput,
                        onValueChange = {
                            val filteredInput = it.replace("\n", "").replace("\r", "").replace(" ", "")
                            apiKeyInput = filteredInput
                        },
                        keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next
                        ),
                        visualTransformation = if (isApiKeyFocused || apiKeyInput.isEmpty()) VisualTransformation.None else ApiKeyVisualTransformation(),
                         interactionSource = apiKeyInteractionSource
                 )
            }
            if (isCodexProvider) {
                val choices = CodexEffort.choices(catalog).map { it.id }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        CodexChoice(
                            label = stringResource(R.string.codex_model_picker),
                            value = modelNameInput,
                            options = choices,
                            onSelect = { model ->
                                modelNameInput = model
                                codexEffort = CodexEffort.selected(model, codexEffort, catalog)
                                editCustomModel = false
                            },
                            footer = stringResource(R.string.codex_other_models),
                            onFooter = { editCustomModel = !editCustomModel }
                        )
                    }
                    IconButton(enabled = codexAuthState != null && !refreshingCatalog,
                        onClick = { scope.launch { refreshCatalog(true) } }) {
                        if (refreshingCatalog) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Refresh, stringResource(R.string.get_models_list))
                    }
                }
                CodexChoice(
                    label = stringResource(R.string.thinking_quality),
                    value = CodexEffort.selected(modelNameInput, codexEffort, catalog),
                    options = CodexEffort.levels(modelNameInput, catalog),
                    labels = CodexEffort.mapping(modelNameInput, catalog).options.associate { it.id to it.displayLabel },
                    onSelect = { codexEffort = it }
                )
            }
            if (!isCodexProvider || editCustomModel) {
                SettingsTextField(
                        title = stringResource(R.string.model_name),
                        subtitle = stringResource(R.string.model_name_placeholder) + stringResource(R.string.model_name_multiple_hint),
                            value = modelNameInput,
                            onValueChange = {
                            if (canEditModelName) {
                                    modelNameInput = it.replace("\n", "").replace("\r", "")
                                }
                            },
                        enabled = canEditModelName,
                        trailingContent = {
                    IconButton(
                            onClick = {
                                AppLogger.d(
                                        TAG,
                                        "模型列表按钮被点击 - API端点: $apiEndpointInput, API类型: $selectedProviderTypeId"
                                )
                                val gettingModelsText = context.getString(R.string.getting_models_list)
                                val unknownErrorText = context.getString(R.string.unknown_error)
                                val getModelsFailedText = context.getString(R.string.get_models_list_failed)
                                val defaultConfigNoModelsText = context.getString(R.string.default_config_no_models_list)
                                val fillEndpointKeyText = context.getString(R.string.fill_endpoint_and_key)
                                val modelsListSuccessText = context.getString(R.string.models_list_success)

                                showNotification(gettingModelsText)

                                scope.launch {
                                    if (canRequestModelList) {
                                        isLoadingModels = true
                                        modelLoadError = null
                                        AppLogger.d(
                                                TAG,
                                                "开始获取模型列表: 端点=$apiEndpointInput, API类型=$selectedProviderTypeId"
                                        )

                                        try {
                                            val result = fetchAvailableModels()
                                            if (result.isSuccess) {
                                                val models = result.getOrThrow()
                                                AppLogger.d(TAG, "模型列表获取成功，共 ${models.size} 个模型")
                                                modelsList = models
                                                showModelsDialog = true
                                                showNotification(modelsListSuccessText.format(models.size))
                                            } else {
                                                val errorMsg =
                                                        result.exceptionOrNull()?.message ?: unknownErrorText
                                                AppLogger.e(TAG, "模型列表获取失败: $errorMsg")
                                                modelLoadError = getModelsFailedText.format(errorMsg)
                                                showNotification(modelLoadError ?: getModelsFailedText.format(""))
                                            }
                                        } catch (e: Exception) {
                                            AppLogger.e(TAG, "获取模型列表发生异常", e)
                                            modelLoadError = getModelsFailedText.format(e.message ?: "")
                                            showNotification(modelLoadError ?: getModelsFailedText.format(""))
                                        } finally {
                                            isLoadingModels = false
                                            AppLogger.d(TAG, "模型列表获取流程完成")
                                        }
                                    } else if (isUsingDefaultApiKey && providerRequiresApiKey) {
                                        AppLogger.d(TAG, "使用默认配置，不获取模型列表")
                                        showNotification(defaultConfigNoModelsText)
                                    } else {
                                        AppLogger.d(TAG, "API端点或密钥为空")
                                        showNotification(fillEndpointKeyText)
                                    }
                                }
                            },
                            modifier = Modifier.size(48.dp),
                            colors =
                                    IconButtonDefaults.iconButtonColors(
                                            contentColor = MaterialTheme.colorScheme.primary
                                    ),
                                    enabled = canRequestModelList
                    ) {
                        if (isLoadingModels) {
                            CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                    imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    contentDescription = stringResource(R.string.get_models_list),
                                    tint =
                                                    if (!canRequestModelList)
                                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                                    else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                )
            }

            if (isCodexProvider) {
                SettingsSwitchRow(
                    title = stringResource(R.string.enable_codex_web_search),
                    subtitle = stringResource(R.string.enable_codex_web_search_desc),
                    checked = enableCodexWebSearchInput,
                    onCheckedChange = { enableCodexWebSearchInput = it }
                )
                if (codexAuthState != null) {
                    SettingsSelectorRow(
                        title = stringResource(R.string.codex_account_and_limits),
                        value = formatCodexPlanType(codexUsage?.planType),
                        expanded = accountExpanded,
                        onClick = { accountExpanded = !accountExpanded }
                    )
                }
                if (codexAuthState == null || accountExpanded) {
                    codexAuthState?.accountId?.let { account ->
                        var autoActivate by remember(account) {
                            mutableStateOf(CodexActivation.enabled(context, account))
                        }
                        val model = modelNameInput.substringBefore(",").trim()
                        SettingsSwitchRow(
                            title = stringResource(R.string.codex_auto_activate),
                            subtitle = stringResource(R.string.codex_auto_activate_desc),
                            checked = autoActivate,
                            enabled = autoActivate || model.isNotEmpty(),
                            onCheckedChange = { checked ->
                                if (checked) CodexActivation.enable(context, account, model)
                                else CodexActivation.disable(context)
                                autoActivate = checked
                            },
                        )
                    }
                    CodexAuthSettingsBlock(
                         authState = codexAuthState,
                         usage = codexUsage,
                         usageLoading = codexUsageLoading,
                         usageError = codexUsageError,
                         usageNowEpochSeconds = codexUsageNow,
                         onLogin = { showCodexLoginDialog = true },
                         onRefreshUsage = ::refreshCodexUsage,
                         onLogout = {
                             scope.launch {
                                 codexAuthManager.logout()
                                 codexUsageError = false
                                 EnhancedAIService.refreshAllServices(configManager.appContext)
                                 showNotification(context.getString(R.string.codex_logout_success))
                             }
                        },
                    )
                }
                SettingsSelectorRow(
                    title = stringResource(R.string.codex_tool_options),
                    value = stringResource(if (toolsExpanded) R.string.model_config_collapse else R.string.model_config_expand),
                    expanded = toolsExpanded,
                    onClick = { toolsExpanded = !toolsExpanded }
                )
            }
            if (!isCodexProvider || toolsExpanded) {
                if (isCodexProvider) {
                     SettingsSwitchRow(
                         title = stringResource(R.string.codex_direct_media_processing),
                         subtitle = stringResource(R.string.codex_direct_media_processing_desc),
                         checked = enableDirectImageProcessingInput,
                         onCheckedChange = { enableDirectImageProcessingInput = it }
                     )
                 } else {
                     SettingsSwitchRow(
                         title = stringResource(R.string.enable_direct_image_processing),
                         subtitle = stringResource(R.string.enable_direct_image_processing_desc),
                         checked = enableDirectImageProcessingInput,
                         onCheckedChange = { enableDirectImageProcessingInput = it }
                     )

                     SettingsSwitchRow(
                         title = stringResource(R.string.enable_direct_audio_processing),
                         subtitle = stringResource(R.string.enable_direct_audio_processing_desc),
                         checked = enableDirectAudioProcessingInput,
                         onCheckedChange = { enableDirectAudioProcessingInput = it }
                     )
                     SettingsSwitchRow(
                         title = stringResource(R.string.enable_direct_video_processing),
                         subtitle = stringResource(R.string.enable_direct_video_processing_desc),
                         checked = enableDirectVideoProcessingInput,
                         onCheckedChange = { enableDirectVideoProcessingInput = it }
                     )
                 }

                // Google Search Grounding 开关 (仅Gemini支持)
                if (selectedApiProvider == ApiProviderType.GOOGLE) {
                    SettingsSwitchRow(
                            title = stringResource(R.string.enable_google_search),
                            subtitle = stringResource(R.string.enable_google_search_desc),
                                checked = enableGoogleSearchInput,
                                onCheckedChange = { enableGoogleSearchInput = it }
                        )
                }

                SettingsSwitchRow(
                    title = "抓取下一次请求 JSON（一次性）",
                    subtitle = "开启后保存下一次 Codex 请求到 Download/Operit/post_summary_request.json；保存成功后自动关闭。文件可能包含完整对话内容。",
                    checked = captureNextRequest,
                    onCheckedChange = {
                        FirstRequestCapture.setArmed(context, it)
                        captureNextRequest = FirstRequestCapture.isArmed(context)
                    }
                )

                // Tool Call 开关
                SettingsSwitchRow(
                    title = stringResource(R.string.enable_tool_call),
                    subtitle = stringResource(R.string.enable_tool_call_desc),
                    checked = enableToolCallInput,
                    onCheckedChange = { enableToolCallInput = it }
                )
            }
            if (isCodexProvider) {
                RequestQueueSettings(config, configManager, showNotification, visible = toolsExpanded)
            }

        }
    }

    if (showCodexLoginDialog) {
        CodexLoginDialog(
            onDismissRequest = { showCodexLoginDialog = false },
            onLoginSuccess = {
                showCodexLoginDialog = false
                scope.launch {
                    EnhancedAIService.refreshAllServices(configManager.appContext)
                    showNotification(context.getString(R.string.codex_login_success))
                }
            },
        )
    }

    // 模型列表对话框
    if (showModelsDialog) {
        var searchQuery by remember { mutableStateOf("") }
        // 维护已选中的模型集合
        val selectedModels = remember {
            mutableStateOf(
                modelNameInput.split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            )
        }
        val filteredModelsList =
                remember(searchQuery, modelsList) {
                    if (searchQuery.isEmpty()) modelsList
                    else modelsList.filter { it.id.contains(searchQuery, ignoreCase = true) }
                }

        Dialog(onDismissRequest = { showModelsDialog = false }) {
            Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // 标题栏
                    Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                                stringResource(R.string.available_models_list),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                        )

                        FilledIconButton(
                                onClick = {
                                    scope.launch {
                                        if (canRequestModelList) {
                                            isLoadingModels = true
                                            try {
                                                val result = fetchAvailableModels()
                                                if (result.isSuccess) {
                                                    modelsList = result.getOrThrow()
                                                } else {
                                                    val errorMsg = result.exceptionOrNull()?.message ?: context.getString(R.string.unknown_error)
                                                    modelLoadError = context.getString(R.string.refresh_models_list_failed, errorMsg)
                                                    showNotification(modelLoadError ?: context.getString(R.string.refresh_models_failed))
                                                }
                                            } catch (e: Exception) {
                                                val errorMsg = e.message ?: context.getString(R.string.unknown_error)
                                                modelLoadError = context.getString(R.string.refresh_models_list_failed, errorMsg)
                                                showNotification(modelLoadError ?: context.getString(R.string.refresh_models_failed))
                                            } finally {
                                                isLoadingModels = false
                                            }
                                        }
                                    }
                                },
                                colors =
                                        IconButtonDefaults.filledIconButtonColors(
                                                containerColor =
                                                        MaterialTheme.colorScheme.primaryContainer,
                                                contentColor =
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                        ),
                                modifier = Modifier.size(36.dp)
                        ) {
                            if (isLoadingModels) {
                                CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            } else {
                                Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = stringResource(R.string.refresh_models_list),
                                        modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // 搜索框 - 用普通的OutlinedTextField替代实验性的SearchBar
                    OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(stringResource(R.string.search_models), fontSize = 14.sp) },
                            leadingIcon = {
                                Icon(
                                        Icons.Default.Search,
                                        contentDescription = stringResource(R.string.search),
                                        modifier = Modifier.size(18.dp)
                                )
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                                Icons.Default.Clear,
                                                contentDescription = stringResource(R.string.clear),
                                                modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            },
                            singleLine = true,
                            modifier =
                                    Modifier.fillMaxWidth().padding(bottom = 12.dp).height(48.dp),
                            colors =
                                    OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                                            unfocusedBorderColor =
                                                    MaterialTheme.colorScheme.outline,
                                            focusedLeadingIconColor =
                                                    MaterialTheme.colorScheme.primary,
                                            unfocusedLeadingIconColor =
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp)
                    )

                    // 模型列表
                    if (modelsList.isEmpty()) {
                        Box(
                                modifier = Modifier.fillMaxWidth().height(200.dp),
                                contentAlignment = Alignment.Center
                        ) {
                            Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                        imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                        contentDescription = null,
                                        modifier = Modifier.size(48.dp),
                                        tint =
                                                MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                        alpha = 0.6f
                                                )
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                        text = modelLoadError ?: stringResource(R.string.no_models_found),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        androidx.compose.foundation.lazy.LazyColumn(
                                modifier = Modifier.fillMaxWidth().weight(1f)
                        ) {
                            items(filteredModelsList.size) { index ->
                                val model = filteredModelsList[index]
                                val isSelected = selectedModels.value.contains(model.id)
                                
                                // 使用带Checkbox的Row实现多选
                                Row(
                                        modifier =
                                                Modifier.fillMaxWidth()
                                                        .clickable {
                                                            // 切换选中状态
                                                            val newSelection = selectedModels.value.toMutableSet()
                                                            if (isSelected) {
                                                                newSelection.remove(model.id)
                                                            } else {
                                                                newSelection.add(model.id)
                                                            }
                                                            selectedModels.value = newSelection
                                                        }
                                                        .padding(
                                                                horizontal = 12.dp,
                                                                vertical = 6.dp
                                                        ),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                val newSelection = selectedModels.value.toMutableSet()
                                                if (checked) {
                                                    newSelection.add(model.id)
                                                } else {
                                                    newSelection.remove(model.id)
                                                }
                                                selectedModels.value = newSelection
                                            },
                                            colors = CheckboxDefaults.colors(
                                                    checkedColor = MaterialTheme.colorScheme.primary
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                            text = model.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isSelected) 
                                                    MaterialTheme.colorScheme.primary 
                                                else 
                                                    MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                if (index < filteredModelsList.size - 1) {
                                    HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color =
                                                    MaterialTheme.colorScheme.outlineVariant.copy(
                                                            alpha = 0.5f
                                                    ),
                                            modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 底部信息
                    if (filteredModelsList.isNotEmpty()) {
                        Text(
                                text =
                                        stringResource(R.string.models_displayed, filteredModelsList.size) +
                                                (if (searchQuery.isNotEmpty()) stringResource(R.string.models_displayed_filtered) else "") +
                                                (if (selectedModels.value.isNotEmpty()) " • ${selectedModels.value.size}" + stringResource(R.string.models_selected_suffix) else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                                fontSize = 12.sp
                        )
                    }

                    // 底部按钮
                    Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        FilledTonalButton(
                                onClick = { showModelsDialog = false },
                                modifier = Modifier.height(36.dp)
                        ) { Text(stringResource(R.string.close), fontSize = 14.sp) }
                        
                        Button(
                                onClick = {
                                    // 将选中的模型用逗号连接
                                    val orderedSelection = modelsList.map { it.id }
                                        .filter { selectedModels.value.contains(it) }
                                    modelNameInput = orderedSelection.joinToString(",")
                                    showModelsDialog = false
                                },
                                modifier = Modifier.height(36.dp),
                                enabled = selectedModels.value.isNotEmpty()
                        ) { 
                            Text(
                                stringResource(R.string.confirm_action) + 
                                    if (selectedModels.value.isNotEmpty()) " (${selectedModels.value.size})" else "",
                                fontSize = 14.sp
                            ) 
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodexAuthSettingsBlock(
    authState: CodexAuthState?,
    usage: CodexUsageSnapshot?,
    usageLoading: Boolean,
    usageError: Boolean,
    usageNowEpochSeconds: Long,
    onLogin: () -> Unit,
    onRefreshUsage: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (authState == null) {
            Text(
                text = stringResource(R.string.codex_auth_not_logged_in),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Login, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.codex_login_action))
            }
        } else {
            Text(
                text = authState.email?.let { email ->
                    stringResource(R.string.codex_auth_account, email)
                } ?: stringResource(R.string.codex_auth_account, authState.accountId),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.codex_plan,
                        formatCodexPlanType(usage?.planType),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onRefreshUsage,
                    enabled = !usageLoading,
                ) {
                    if (usageLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.codex_usage_refresh),
                        )
                    }
                }
            }

            CodexQuotaCapsule(
                usage = usage,
                usageError = usageError,
                nowEpochSeconds = usageNowEpochSeconds,
            )

            OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.codex_logout_action))
            }
        }
    }
}

@Composable
private fun CodexQuotaCapsule(
    usage: CodexUsageSnapshot?,
    usageError: Boolean,
    nowEpochSeconds: Long,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CodexQuotaWindowRow(
                label = stringResource(R.string.codex_quota_five_hour),
                window = usage?.fiveHourWindow,
                nowEpochSeconds = nowEpochSeconds,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            CodexQuotaWindowRow(
                label = stringResource(R.string.codex_quota_seven_day),
                window = usage?.sevenDayWindow,
                nowEpochSeconds = nowEpochSeconds,
            )
            if (usageError) {
                Text(
                    text = stringResource(R.string.codex_usage_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun CodexQuotaWindowRow(
    label: String,
    window: CodexUsageWindow?,
    nowEpochSeconds: Long,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = window?.let {
                    stringResource(R.string.codex_quota_remaining, it.remainingPercent)
                }
                    ?: stringResource(R.string.codex_quota_no_data),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (window != null) {
            LinearProgressIndicator(
                progress = { window.remainingPercent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        }

        val resetAt = window?.resetsAtEpochSeconds
        if (resetAt != null) {
            Text(
                text = formatCodexResetCountdown(resetAt, nowEpochSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatCodexPlanType(planType: String?): String {
    val normalized = planType?.trim()?.takeIf { it.isNotEmpty() } ?: return "-"
    return normalized
        .lowercase()
        .split('_', '-')
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }
}

@Composable
private fun formatCodexResetCountdown(resetAtEpochSeconds: Long, nowEpochSeconds: Long): String {
    val seconds = (resetAtEpochSeconds - nowEpochSeconds).coerceAtLeast(0L)
    val days = seconds / 86_400L
    if (days > 0L) {
        return stringResource(R.string.codex_reset_after_days, days)
    }

    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    return stringResource(R.string.codex_reset_after_clock, hours, minutes)
}

private fun getBuiltInProviderDisplayName(provider: ApiProviderType, context: android.content.Context): String {
    return when (provider) {
        ApiProviderType.OPENAI_CODEX -> context.getString(R.string.provider_openai_codex)
        ApiProviderType.GOOGLE -> context.getString(R.string.provider_google)
        else -> provider.name
    }
}

private fun getProviderDisplayName(providerTypeId: String, context: android.content.Context): String {
    val builtInProvider = ApiProviderType.fromProviderTypeId(providerTypeId)
    if (builtInProvider != null) {
        return getBuiltInProviderDisplayName(builtInProvider, context)
    }
    return providerTypeId
}

private fun getProviderSelectionGroups(context: android.content.Context): List<ProviderSelectionGroup> {

    return listOf(
        ProviderSelectionGroup(
            titleResId = R.string.provider_section_proprietary,
            providers = ApiProviderType.chatProviders.map { provider ->
                ProviderSelectionOption(provider.name, getBuiltInProviderDisplayName(provider, context))
            }
        )
    )
}

private fun ProviderSelectionOption.matches(query: String): Boolean {
    return displayName.contains(query, ignoreCase = true) ||
        id.contains(query, ignoreCase = true)
}


@Composable
internal fun SettingsSectionHeader(
        icon: ImageVector,
        title: String,
        subtitle: String? = null
) {
    Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun SettingsInfoBanner(text: String) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer
    ) {
        Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
            )
        }
    }
}

@Composable
internal fun SettingsTextField(
    title: String,
    subtitle: String? = null,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    interactionSource: MutableInteractionSource? = null,
    valueFilter: ((String) -> String)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    unitText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val backgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val resolvedInteractionSource = interactionSource ?: remember { MutableInteractionSource() }
    val inputEnabled = enabled && !readOnly

    Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable { onClick() }
                    } else {
                        Modifier
                    }
                ),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(6.dp),
                        color = backgroundColor,
                        tonalElevation = 0.dp
                ) {
                    BasicTextField(
                            value = value,
                            onValueChange = { newValue ->
                                if (!inputEnabled) return@BasicTextField
                                val filtered = valueFilter?.invoke(newValue) ?: newValue
                                onValueChange(filtered)
                            },
                            singleLine = singleLine,
                            enabled = inputEnabled,
                            keyboardOptions = keyboardOptions,
                            keyboardActions = keyboardActions,
                            visualTransformation = visualTransformation,
                            interactionSource = resolvedInteractionSource,
                            modifier = Modifier.fillMaxWidth().bringIntoViewOnImeFocus(),
                            textStyle =
                                    TextStyle(
                                            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                    ),
                            decorationBox = { innerTextField ->
                                Row(
                                        modifier =
                                                Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (value.isEmpty()) {
                                            Text(
                                                    text = placeholder,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        innerTextField()
                                    }
                                    unitText?.let {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                    )
                }
                trailingContent?.invoke()
            }
        }
    }
}

@Composable
private fun SettingsSelectorRow(
        title: String,
        value: String,
        expanded: Boolean = false,
        onClick: () -> Unit
) {
    Surface(
            modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onClick() },
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Row(
                modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                            .padding(end = 8.dp)
                            .weight(0.5f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
            )
            Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
        title: String,
        subtitle: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        enabled: Boolean = true
) {
    Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
                modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}

@Composable
private fun ApiProviderDialog(
        onDismissRequest: () -> Unit,
        onProviderSelected: (ProviderSelectionOption) -> Unit
) {
    val context = LocalContext.current
    val providerGroups = remember { getProviderSelectionGroups(context) }
    var searchQuery by remember { mutableStateOf("") }
    
    val filteredProviderGroups = remember(searchQuery, providerGroups) {
        val normalizedQuery = searchQuery.trim()
        if (normalizedQuery.isEmpty()) {
            providerGroups
        } else {
            providerGroups
                .map { group ->
                    group.copy(
                        providers = group.providers.filter { provider ->
                            provider.matches(normalizedQuery)
                        }
                    )
                }
                .filter { group -> group.providers.isNotEmpty() }
        }
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // 标题和搜索框
                Text(
                        stringResource(R.string.select_api_provider_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 12.dp)
                )
                
                // 搜索框
                OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(stringResource(R.string.search_providers), fontSize = 14.sp) },
                        leadingIcon = {
                            Icon(
                                    Icons.Default.Search,
                                    contentDescription = stringResource(R.string.search),
                                    modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                            Icons.Default.Clear,
                                            contentDescription = stringResource(R.string.clear),
                                            modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        shape = RoundedCornerShape(8.dp)
                )

                // 提供商列表
                androidx.compose.foundation.lazy.LazyColumn(
                        modifier = Modifier.weight(1f)
                ) {
                    filteredProviderGroups.forEachIndexed { groupIndex, group ->
                        item(key = "provider-section-${group.titleResId}") {
                            Text(
                                text = stringResource(group.titleResId),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier =
                                    Modifier.padding(
                                        start = 4.dp,
                                        top = if (groupIndex == 0) 0.dp else 12.dp,
                                        bottom = 4.dp
                                    )
                            )
                        }

                        items(
                            count = group.providers.size,
                            key = { index -> group.providers[index].id }
                        ) { index ->
                            val provider = group.providers[index]
                            // 美化的提供商选项
                            Surface(
                                    modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                            .clickable { onProviderSelected(provider) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            ) {
                                Row(
                                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 提供商图标（优先显示品牌 Logo，缺失时回退到首字母色块）
                                    val providerLogo =
                                            rememberProviderLogoPainter(provider.id, 32.dp)
                                    if (providerLogo != null) {
                                        Box(
                                                modifier = Modifier
                                                        .size(32.dp)
                                                        .background(
                                                                getProviderColor(provider.id).copy(alpha = 0.14f),
                                                                CircleShape
                                                        ),
                                                contentAlignment = Alignment.Center
                                        ) {
                                            Image(
                                                    painter = providerLogo,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(24.dp),
                                                    colorFilter = providerLogoColorFilter()
                                            )
                                        }
                                    } else {
                                        Box(
                                                modifier = Modifier
                                                        .size(32.dp)
                                                        .background(
                                                                getProviderColor(provider.id),
                                                                CircleShape
                                                        ),
                                                contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                    text = provider.displayName.firstOrNull()?.toString() ?: "?",
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(16.dp))

                                    Text(
                                            text = provider.displayName,
                                            style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        }
                    }
                }
                
                // 底部按钮
                Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismissRequest) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        }
    }
}

// 为不同提供商生成不同的颜色
@Composable
private fun getProviderColor(providerTypeId: String): androidx.compose.ui.graphics.Color {
    val provider = ApiProviderType.fromProviderTypeId(providerTypeId)
    if (provider == null) {
        val palette = listOf(
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.secondaryContainer
        )
        val paletteIndex = kotlin.math.abs(providerTypeId.lowercase().hashCode()) % palette.size
        return palette[paletteIndex]
    }
    return when (provider) {
        ApiProviderType.OPENAI_CODEX -> MaterialTheme.colorScheme.primary.copy(alpha = 0.98f)
        ApiProviderType.GOOGLE -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
}
