package com.ai.assistance.operit.ui.features.chat.components.style.input.agent

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.tools.ToolProgressBus
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.MemorySpace
import com.ai.assistance.operit.data.model.getModelByIndex
import com.ai.assistance.operit.data.model.getValidModelIndex
import com.ai.assistance.operit.data.preferences.CharacterCardManager
import com.ai.assistance.operit.data.preferences.ActivePromptManager
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.data.preferences.UserPreferencesManager
import com.ai.assistance.operit.ui.common.animations.SimpleAnimatedVisibility
import com.ai.assistance.operit.ui.features.chat.components.AttachmentChip
import com.ai.assistance.operit.ui.features.chat.components.AttachmentSelectorPopupPanel
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.CharacterCardMemoryBindingSwitchConfirmDialog
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.CharacterCardModelBindingSwitchConfirmDialog
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.PendingMessageQueuePanel
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.PendingQueueMessageItem
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.rememberMentionVisualTransformation
import com.ai.assistance.operit.ui.features.chat.viewmodel.ChatViewModel
import com.ai.assistance.operit.ui.floating.FloatingMode
import com.ai.assistance.operit.ui.permissions.PermissionLevel
import com.ai.assistance.operit.ui.theme.isLiquidGlassSupported
import com.ai.assistance.operit.ui.theme.isWaterGlassSupported
import com.ai.assistance.operit.ui.theme.liquidGlass
import com.ai.assistance.operit.ui.theme.waterGlass
import com.ai.assistance.operit.util.ChatUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun AgentChatInputSection(
    actualViewModel: ChatViewModel,
    userMessage: TextFieldValue,
    onUserMessageChange: (TextFieldValue) -> Unit,
    enableEnterToSend: Boolean = false,
    onSendMessage: () -> Unit,
    onQueueMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    isLoading: Boolean,
    inputState: InputProcessingState = InputProcessingState.Idle,
    allowTextInputWhileProcessing: Boolean = false,
    onAttachmentRequest: (String) -> Unit = {},
    attachments: List<AttachmentInfo> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    onInsertAttachment: (AttachmentInfo) -> Unit = {},
    onAttachScreenContent: () -> Unit = {},
    onAttachNotifications: () -> Unit = {},
    onAttachLocation: () -> Unit = {},
    onAttachMemory: () -> Unit = {},
    onAttachPackage: (String) -> Unit = {},
    onTakePhoto: (Uri) -> Unit,
    hasBackgroundImage: Boolean = false,
    chatInputTransparent: Boolean = false,
    chatInputFloating: Boolean = false,
    chatInputLiquidGlass: Boolean = false,
    chatInputWaterGlass: Boolean = false,
    modifier: Modifier = Modifier,
    externalAttachmentPanelState: Boolean? = null,
    onAttachmentPanelStateChange: ((Boolean) -> Unit)? = null,
    showInputProcessingStatus: Boolean = true,
    enableTools: Boolean = true,
    replyToMessage: ChatMessage? = null,
    onClearReply: (() -> Unit)? = null,
    isWorkspaceOpen: Boolean = false,
    enableThinkingMode: Boolean = false,
    onToggleThinkingMode: () -> Unit = {},
    thinkingOptionId: String = "",
    onThinkingOptionIdChange: (String) -> Unit = {},
    enableMaxContextMode: Boolean = false,
    onToggleEnableMaxContextMode: () -> Unit = {},
    currentChatId: String?,
    featureStates: Map<String, Boolean> = emptyMap(),
    onToggleFeature: (String) -> Unit = {},
    inputMenuRuntime: String = "main",
    permissionLevel: PermissionLevel = PermissionLevel.ASK,
    onSetPermissionLevel: (PermissionLevel) -> Unit = {},
    enableMemoryAutoUpdate: Boolean = false,
    onToggleMemoryAutoUpdate: () -> Unit = {},
    isAutoReadEnabled: Boolean = false,
    onToggleAutoRead: () -> Unit = {},
    onToggleTools: () -> Unit = {},
    disableStreamOutput: Boolean = false,
    onToggleDisableStreamOutput: () -> Unit = {},
    disableUserPreferenceDescription: Boolean = false,
    onToggleDisableUserPreferenceDescription: () -> Unit = {},
    onNavigateToMemoryBase: () -> Unit = {},
    onNavigateToPackageManager: () -> Unit = {},
    toolPromptVisibility: Map<String, Boolean> = emptyMap(),
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit = {},
    toolOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    onManualMemoryUpdate: () -> Unit = {},
    onNavigateToModelConfig: () -> Unit = {},
    characterCardBoundChatModelConfigId: String? = null,
    characterCardBoundChatModelIndex: Int = 0,
    characterCardBoundMemoryProfileId: String? = null,
    pendingQueueMessages: List<PendingQueueMessageItem> = emptyList(),
    isPendingQueueExpanded: Boolean = true,
    onPendingQueueExpandedChange: (Boolean) -> Unit = {},
    onDeletePendingQueueMessage: (Long) -> Unit = {},
    onEditPendingQueueMessage: (Long) -> Unit = {},
    onSendPendingQueueMessage: (Long) -> Unit = {},
) {
    val showTokenLimitDialog = remember { mutableStateOf(false) }
    val showModelSelectorPopup = remember { mutableStateOf(false) }
    val showExtraSettingsPopup = remember { mutableStateOf(false) }
    var showCharacterCardBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardModelSelection by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var showCharacterCardMemoryBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardMemorySelection by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val richInputState = remember {
        TextFieldState(initialText = userMessage.text, initialSelection = userMessage.selection)
    }
    // Keep the legacy message state (used by @ mentions) and the state-based
    // text field in sync, including the cursor/selection.
    LaunchedEffect(userMessage.text, userMessage.selection) {
        if (richInputState.text.toString() != userMessage.text) {
            richInputState.edit {
                replace(0, length, userMessage.text)
                selection = userMessage.selection
            }
        } else if (richInputState.selection != userMessage.selection) {
            richInputState.edit { selection = userMessage.selection }
        }
    }
    LaunchedEffect(richInputState, onUserMessageChange) {
        snapshotFlow {
            TextFieldValue(richInputState.text.toString(), richInputState.selection)
        }.collectLatest { value ->
            onUserMessageChange(value)
        }
    }

    val imagePasteReceiver = remember(onAttachmentRequest) {
        object : ReceiveContentListener {
            override fun onReceive(transferableContent: TransferableContent): TransferableContent? {
                val clip = transferableContent.clipEntry.clipData
                val imageUris = (0 until clip.itemCount).mapNotNull { index ->
                    clip.getItemAt(index).uri?.takeIf { uri ->
                        uri.scheme == "content" &&
                            (clip.description.hasMimeType("image/*") ||
                                context.contentResolver.getType(uri)?.startsWith("image/") == true)
                    }
                }
                if (imageUris.isEmpty()) return transferableContent
                imageUris.forEach { onAttachmentRequest(it.toString()) }
                return null
            }
        }
    }

    val scope = rememberCoroutineScope()
    val characterCardManager = remember(context) { CharacterCardManager.getInstance(context) }
    val activePromptManager = remember(context) { ActivePromptManager.getInstance(context) }
    val functionalConfigManager = remember(context) { FunctionalConfigManager(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context) }
    val userPreferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val isProcessing =
        isLoading ||
            inputState is InputProcessingState.Connecting ||
            inputState is InputProcessingState.ExecutingTool ||
            inputState is InputProcessingState.ToolProgress ||
            inputState is InputProcessingState.Processing ||
            inputState is InputProcessingState.ProcessingToolResult ||
            inputState is InputProcessingState.Summarizing ||
            inputState is InputProcessingState.Receiving
    if (showTokenLimitDialog.value) {
        AlertDialog(
            onDismissRequest = {
                showTokenLimitDialog.value = false
            },
            title = { Text(context.getString(R.string.token_limit_warning)) },
            text = { Text(context.getString(R.string.token_limit_warning_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                        onSendMessage()
                    },
                ) { Text(context.getString(R.string.continue_send)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                    },
                ) {
                    Text(context.getString(R.string.cancel))
                }
            },
        )
    }

    CharacterCardModelBindingSwitchConfirmDialog(
        visible = showCharacterCardBindingSwitchConfirm,
        onConfirm = {
            val selection = pendingCharacterCardModelSelection
            if (selection == null) {
                showCharacterCardBindingSwitchConfirm = false
                return@CharacterCardModelBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            chatModelBindingMode = CharacterCardChatModelBindingMode.FIXED_CONFIG,
                            chatModelConfigId = selection.first,
                            chatModelIndex = selection.second.coerceAtLeast(0),
                        ),
                    )
                }
                showModelSelectorPopup.value = false
                showCharacterCardBindingSwitchConfirm = false
                pendingCharacterCardModelSelection = null
            }
        },
        onDismiss = {
            showCharacterCardBindingSwitchConfirm = false
            pendingCharacterCardModelSelection = null
        },
    )

    CharacterCardMemoryBindingSwitchConfirmDialog(
        visible = showCharacterCardMemoryBindingSwitchConfirm,
        onConfirm = {
            val profileId = pendingCharacterCardMemorySelection
            if (profileId.isNullOrBlank()) {
                showCharacterCardMemoryBindingSwitchConfirm = false
                return@CharacterCardMemoryBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            memoryProfileBindingMode = CharacterCardMemoryProfileBindingMode.FIXED_PROFILE,
                            memoryProfileId = profileId,
                        ),
                    )
                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                }
                showCharacterCardMemoryBindingSwitchConfirm = false
                pendingCharacterCardMemorySelection = null
            }
        },
        onDismiss = {
            showCharacterCardMemoryBindingSwitchConfirm = false
            pendingCharacterCardMemorySelection = null
        },
    )

    val inputTextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val mentionVisualTransformation = rememberMentionVisualTransformation(inputTextStyle)
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    val toolProgressEvent by ToolProgressBus.progress.collectAsState()
    val currentModelName by actualViewModel.modelName.collectAsState()
    val configMappingWithIndex by
        functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val configSummaries by
            modelConfigManager.configSummariesFlow.collectAsState(initial = emptyList())
    val activeProfileId by userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")
    var preferenceProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    val currentConfigMapping =
        configMappingWithIndex[FunctionType.CHAT]
            ?: FunctionConfigMapping(FunctionalConfigManager.DEFAULT_CONFIG_ID, 0)
    val isModelSelectionLockedByCharacterCard = !characterCardBoundChatModelConfigId.isNullOrBlank()
    val isMemorySelectionLockedByCharacterCard = !characterCardBoundMemoryProfileId.isNullOrBlank()
    val effectiveConfigMapping =
        if (isModelSelectionLockedByCharacterCard) {
            FunctionConfigMapping(
                characterCardBoundChatModelConfigId ?: FunctionalConfigManager.DEFAULT_CONFIG_ID,
                characterCardBoundChatModelIndex.coerceAtLeast(0),
            )
        } else {
            currentConfigMapping
        }
    val effectiveProfileId =
        if (isMemorySelectionLockedByCharacterCard) {
            characterCardBoundMemoryProfileId ?: activeProfileId
        } else {
            activeProfileId
        }

    LaunchedEffect(Unit) {
        val profileIds = userPreferencesManager.memorySpaceListFlow.first()
        preferenceProfiles =
            profileIds.map { profileId -> userPreferencesManager.getMemorySpaceFlow(profileId).first() }
    }

    val mappedModelName =
        configSummaries.find { it.id == effectiveConfigMapping.configId }?.let { config ->
            val validIndex = getValidModelIndex(config.modelName, effectiveConfigMapping.modelIndex)
            getModelByIndex(config.modelName, validIndex)
        }
    val displayModelName =
        if (isModelSelectionLockedByCharacterCard) {
            mappedModelName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.not_selected)
        } else {
            mappedModelName?.takeIf { it.isNotBlank() } ?: currentModelName
        }

    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val baseContextLengthInK by actualViewModel.baseContextLengthInK.collectAsState()
    val maxContextLengthInK by actualViewModel.maxContextLengthInK.collectAsState()
    val maxTokens = (maxWindowSizeInK * 1024).toLong().coerceAtLeast(0L)
    val userMessageTokens = remember(userMessage.text) { ChatUtils.estimateTokenCount(userMessage.text) }
    val projectedTokens = userMessageTokens.toLong() + currentWindowSize

    val isOverTokenLimit =
        if (maxTokens > 0) {
            projectedTokens > maxTokens
        } else {
            false
        }

    val hasDraftText = userMessage.text.isNotBlank()
    val canSendMessage = hasDraftText || attachments.isNotEmpty()
    val showQueueAction = isProcessing && hasDraftText
    val showCancelAction = isProcessing && !showQueueAction
    val sendButtonEnabled = true
    val tokenLimitWarning: @Composable () -> Unit = {
        if (isOverTokenLimit && canSendMessage && !showQueueAction) {
            Text(
                text =
                    context.getString(
                        R.string.token_limit_exceeded_message,
                        projectedTokens,
                        maxTokens,
                    ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp),
            )
        }
    }

    val voicePermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            if (isGranted) {
                actualViewModel.launchFloatingModeIn(FloatingMode.FULLSCREEN, colorScheme, typography)
            } else {
                actualViewModel.showToast(context.getString(R.string.microphone_permission_denied_toast))
            }
        }

    val (showAttachmentPanel, setShowAttachmentPanel) =
        remember { mutableStateOf(externalAttachmentPanelState ?: false) }

    LaunchedEffect(externalAttachmentPanelState) {
        externalAttachmentPanelState?.let { setShowAttachmentPanel(it) }
    }

    LaunchedEffect(showAttachmentPanel) {
        onAttachmentPanelStateChange?.invoke(showAttachmentPanel)
    }

    fun handleEnterSendAction() {
        if (!canSendMessage) return
        if (showQueueAction) {
            onQueueMessage()
            setShowAttachmentPanel(false)
            return
        }
        if (isOverTokenLimit) {
            showTokenLimitDialog.value = true
            return
        }
        onSendMessage()
        setShowAttachmentPanel(false)
    }
    val onEnterToSendKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { keyEvent ->
        if (!enableEnterToSend) {
            false
        } else if (
            keyEvent.type == KeyEventType.KeyDown &&
            keyEvent.key == Key.Enter &&
            !keyEvent.isShiftPressed
        ) {
            handleEnterSendAction()
            true
        } else {
            false
        }
    }

    val isDarkTheme = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val darkModeInputColor =
        lerp(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.onSurface,
            0.08f,
        )

    val inputContainerColor =
        when {
            chatInputTransparent -> Color.Transparent
            !hasBackgroundImage -> MaterialTheme.colorScheme.surfaceContainer
            isDarkTheme -> darkModeInputColor.copy(alpha = 0.82f)
            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
        }
    val popupContainerColor =
        when {
            isDarkTheme && chatInputTransparent -> darkModeInputColor
            isDarkTheme -> inputContainerColor
            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
        }
    val queueContainerColor =
        when {
            chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            else -> inputContainerColor
        }
    val queueItemColor =
        when {
            chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
            isDarkTheme -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
            else -> MaterialTheme.colorScheme.surface
        }
    val modelLabel =
        if (displayModelName.isBlank()) {
            context.getString(R.string.model_config)
        } else {
            if (displayModelName.length > 26) {
                displayModelName.take(26) + "..."
            } else {
                displayModelName
            }
        }

    val onSelectModel: (String, Int) -> Unit = { selectedId, modelIndex ->
        if (isModelSelectionLockedByCharacterCard) {
            val currentModelIndex = configSummaries.find { it.id == effectiveConfigMapping.configId }?.let { config ->
                getValidModelIndex(config.modelName, effectiveConfigMapping.modelIndex)
            } ?: effectiveConfigMapping.modelIndex.coerceAtLeast(0)
            val isSameSelection =
                selectedId == effectiveConfigMapping.configId && modelIndex == currentModelIndex
            if (isSameSelection) {
                showModelSelectorPopup.value = false
            } else {
                pendingCharacterCardModelSelection = selectedId to modelIndex
                showModelSelectorPopup.value = false
                showCharacterCardBindingSwitchConfirm = true
            }
        } else {
            scope.launch {
                functionalConfigManager.setConfigForFunction(
                    FunctionType.CHAT,
                    selectedId,
                    modelIndex,
                )
                EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                showModelSelectorPopup.value = false
            }
        }
    }

    val onModelSelectorClick = {
        showExtraSettingsPopup.value = false
        showModelSelectorPopup.value = !showModelSelectorPopup.value
    }

    val onSelectMemory: (String) -> Unit = { selectedId ->
        if (isMemorySelectionLockedByCharacterCard) {
            val isSameSelection = selectedId == effectiveProfileId
            if (!isSameSelection) {
                pendingCharacterCardMemorySelection = selectedId
                showCharacterCardMemoryBindingSwitchConfirm = true
            }
        } else {
            scope.launch {
                userPreferencesManager.setActiveMemorySpace(selectedId)
                EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                showExtraSettingsPopup.value = false
            }
        }
    }

    val showProcessingStatus =
        showInputProcessingStatus &&
            inputState !is InputProcessingState.Idle &&
            inputState !is InputProcessingState.Completed &&
            inputState !is InputProcessingState.Error

    val (processingProgressColor, processingMessage, processingProgressValue) =
        if (showProcessingStatus) {
            val (progressColor, baseMessage) =
                when (inputState) {
                    is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.ExecutingTool ->
                        MaterialTheme.colorScheme.secondary to
                            context.getString(R.string.executing_tool, inputState.toolName)
                    is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                    is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                    is InputProcessingState.ProcessingToolResult ->
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f) to
                            context.getString(R.string.processing_tool_result, inputState.toolName)
                    is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                    else -> MaterialTheme.colorScheme.primary to ""
                }

            var message = baseMessage
            var progressValue =
                when (inputState) {
                    is InputProcessingState.Processing -> 0.3f
                    is InputProcessingState.Connecting -> 0.6f
                    is InputProcessingState.Summarizing -> 0.05f
                    is InputProcessingState.ToolProgress -> inputState.progress
                    else -> 1f
                }

            if (inputState is InputProcessingState.ExecutingTool) {
                val event = toolProgressEvent
                if (event != null && inputState.toolName.contains(event.toolName)) {
                    progressValue = event.progress
                    if (event.message.isNotBlank()) {
                        message = event.message
                    }
                }
            }

            if (inputState is InputProcessingState.Summarizing) {
                val event = toolProgressEvent
                if (event != null && event.toolName == ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME) {
                    progressValue = event.progress
                    if (event.message.isNotBlank()) {
                        message = event.message
                    }
                }
            }

            Triple(progressColor, message, progressValue.coerceIn(0f, 1f))
        } else {
            Triple(MaterialTheme.colorScheme.primary, "", 0f)
        }

    val floatingContainerModifier =
        if (chatInputFloating) {
            modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        } else {
            modifier
        }

    Surface(color = Color.Transparent, modifier = floatingContainerModifier) {
        Column {
            replyToMessage?.let { message ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(8.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = context.getString(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        val previewText =
                            message.content
                                .replace(Regex("<[^>]*>"), "")
                                .trim()
                                .let { if (it.length > 50) it.take(50) + "..." else it }
                        Text(
                            text = "${stringResource(R.string.reply_message)}: $previewText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(onClick = { onClearReply?.invoke() }, modifier = Modifier.size(24.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = context.getString(R.string.cancel_reply),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            PendingMessageQueuePanel(
                queuedMessages = pendingQueueMessages,
                expanded = isPendingQueueExpanded,
                onExpandedChange = onPendingQueueExpandedChange,
                onDeleteMessage = onDeletePendingQueueMessage,
                onEditMessage = onEditPendingQueueMessage,
                onSendMessage = onSendPendingQueueMessage,
                containerColor = queueContainerColor,
                itemColor = queueItemColor,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )

            SimpleAnimatedVisibility(
                visible = showProcessingStatus,
            ) {
                if (processingMessage.isNotBlank()) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.ai.assistance.operit.ui.theme.ToolWaitBadge(inputState)
                        Text(
                            text = processingMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (attachments.isNotEmpty()) {
                LazyRow(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    items(attachments) { attachment ->
                        AttachmentChip(
                            attachmentInfo = attachment,
                            onRemove = { onRemoveAttachment(attachment.filePath) },
                            onInsert = { onInsertAttachment(attachment) },
                        )
                    }
                }
            }

            val inputCardShape =
                if (chatInputFloating) {
                    RoundedCornerShape(26.dp)
                } else {
                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                }
            val inputLiquidGlassEnabled =
                chatInputTransparent && chatInputLiquidGlass && !chatInputWaterGlass && isLiquidGlassSupported()
            val inputWaterGlassEnabled =
                chatInputTransparent && chatInputWaterGlass && isWaterGlassSupported()
            val inputLiquidGlassTint =
                if (isDarkTheme) {
                    darkModeInputColor
                } else {
                    MaterialTheme.colorScheme.surface
                }
            val inputContainerEffectModifier =
                if (isDarkTheme) {
                    Modifier.topEdgeHighlight(
                        shape = inputCardShape,
                        lineColor =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (chatInputFloating) 0.03f else 0.05f,
                            ),
                        glowColor =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (chatInputFloating) 0.008f else 0.015f,
                            ),
                        glowHeight = if (chatInputFloating) 1.dp else 2.dp,
                    )
                } else {
                    Modifier.outerDiffuseShadow(
                        shape = inputCardShape,
                        spread = if (chatInputFloating) 3.dp else 6.dp,
                    )
                }

            if (chatInputTransparent) {
                // 透明模式：暗色顶部高光，亮色保持原阴影
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (chatInputFloating) 2.dp else 4.dp)
                            .then(inputContainerEffectModifier)
                            .waterGlass(
                                enabled = inputWaterGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.7.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.04f else 0.08f,
                            )
                            .liquidGlass(
                                enabled = inputLiquidGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.42.dp,
                                blurRadius = if (chatInputFloating) 16.dp else 20.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.06f else 0.10f,
                            )
                            .clip(inputCardShape)
                            .background(
                                if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                                    Color.Transparent
                                } else {
                                    inputContainerColor
                                }
                            ),
                ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    OutlinedTextField(
                        state = richInputState,
                        placeholder = {
                            Text(
                                if (isWorkspaceOpen) {
                                    context.getString(R.string.input_question_with_workspace)
                                } else {
                                    context.getString(R.string.input_question_hint)
                                },
                                style = inputTextStyle,
                            )
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).contentReceiver(imagePasteReceiver).onPreviewKeyEvent(onEnterToSendKeyEvent),
                        textStyle = inputTextStyle,
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = if (enableEnterToSend) ImeAction.Send else ImeAction.Default
                            ),
                        onKeyboardAction = { if (enableEnterToSend) handleEnterSendAction() },
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                disabledBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                            ),
                        shape = RoundedCornerShape(14.dp),
                        enabled = !isProcessing || allowTextInputWhileProcessing,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Transparent,
                                modifier =
                                    Modifier
                                        .widthIn(min = 0.dp, max = 220.dp)
                                        .border(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(onClick = onModelSelectorClick),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = modelLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 160.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector =
                                            if (showModelSelectorPopup.value) {
                                                Icons.Default.KeyboardArrowUp
                                            } else {
                                                Icons.Default.KeyboardArrowDown
                                            },
                                        contentDescription = context.getString(R.string.select_model_config),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }

                        Box(
                            modifier =
                                Modifier
                                    .padding(start = 6.dp)
                                    .size(34.dp)
                                    .clickable(
                                        enabled = true,
                                        onClick = {
                                            showModelSelectorPopup.value = false
                                            showExtraSettingsPopup.value = !showExtraSettingsPopup.value
                                        },
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = context.getString(R.string.settings_options),
                                tint =
                                    if (showExtraSettingsPopup.value) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        Box(
                            modifier =
                                Modifier
                                    .padding(start = 8.dp)
                                    .size(36.dp)
                                    .clickable(
                                        enabled = true,
                                        onClick = {
                                            showModelSelectorPopup.value = false
                                            showExtraSettingsPopup.value = false
                                            setShowAttachmentPanel(!showAttachmentPanel)
                                        },
                                    ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = context.getString(R.string.add_attachment),
                                tint =
                                    if (showAttachmentPanel) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
                                    },
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        val actionButtonBackground =
                            when {
                                showCancelAction -> lerp(colorScheme.surfaceVariant, colorScheme.primary, 0.16f)
                                showQueueAction -> MaterialTheme.colorScheme.tertiary
                                canSendMessage ->
                                    if (isOverTokenLimit) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            }

                        val actionButtonIconTint =
                            when {
                                showCancelAction -> lerp(colorScheme.onSurface, colorScheme.primary, 0.25f)
                                showQueueAction -> MaterialTheme.colorScheme.onTertiary
                                canSendMessage ->
                                    if (isOverTokenLimit) {
                                        MaterialTheme.colorScheme.onSecondary
                                    } else {
                                        MaterialTheme.colorScheme.onPrimary
                                    }
                                else -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                            }

                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (showProcessingStatus) {
                                CircularProgressIndicator(
                                    progress = { processingProgressValue },
                                    modifier = Modifier.fillMaxSize(),
                                    color = if (showCancelAction) colorScheme.primary.copy(alpha = 0.72f) else processingProgressColor,
                                    trackColor = if (showCancelAction) colorScheme.primary.copy(alpha = 0.14f) else processingProgressColor.copy(alpha = 0.2f),
                                    strokeWidth = if (showCancelAction) 1.5.dp else 2.dp,
                                )
                            }

                            Box(
                                modifier =
                                    Modifier
                                        .size(if (showCancelAction) 34.dp else 36.dp)
                                        .clip(CircleShape)
                                        .background(actionButtonBackground)
                                        .clickable(
                                            enabled = sendButtonEnabled,
                                            onClick = {
                                                when {
                                                    showCancelAction -> onCancelMessage()
                                                    showQueueAction -> {
                                                        onQueueMessage()
                                                        setShowAttachmentPanel(false)
                                                    }
                                                    canSendMessage -> {
                                                        if (isOverTokenLimit) {
                                                            showTokenLimitDialog.value = true
                                                        } else {
                                                            onSendMessage()
                                                            setShowAttachmentPanel(false)
                                                        }
                                                    }
                                                    else -> {
                                                        actualViewModel.onFloatingButtonClick(
                                                            FloatingMode.FULLSCREEN,
                                                            voicePermissionLauncher,
                                                            colorScheme,
                                                            typography,
                                                        )
                                                    }
                                                }
                                            },
                                        ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector =
                                        when {
                                            showCancelAction -> Icons.Rounded.Stop
                                            showQueueAction -> Icons.Default.Add
                                            canSendMessage -> Icons.AutoMirrored.Filled.Send
                                            else -> Icons.Default.Mic
                                        },
                                    contentDescription =
                                        when {
                                            showCancelAction -> context.getString(R.string.cancel)
                                            showQueueAction -> context.getString(R.string.chat_queue_add_message)
                                            canSendMessage -> context.getString(R.string.send)
                                            else -> context.getString(R.string.voice_input)
                                        },
                                    tint = actionButtonIconTint,
                                    modifier = Modifier.size(if (showCancelAction) 26.dp else 18.dp),
                                )
                            }
                        }
                    }

                    tokenLimitWarning()
                }
            }
            } else {
                // 非透明模式：暗色顶部高光，亮色保持原阴影
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (chatInputFloating) 2.dp else 4.dp)
                            .then(inputContainerEffectModifier)
                            .waterGlass(
                                enabled = inputWaterGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.7.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.04f else 0.08f,
                            )
                            .liquidGlass(
                                enabled = inputLiquidGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.42.dp,
                                blurRadius = if (chatInputFloating) 16.dp else 20.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.06f else 0.10f,
                            )
                            .clip(inputCardShape)
                            .background(
                                if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                                    Color.Transparent
                                } else {
                                    inputContainerColor
                                }
                            ),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        OutlinedTextField(
                            state = richInputState,
                            placeholder = {
                                Text(
                                    if (isWorkspaceOpen) {
                                        context.getString(R.string.input_question_with_workspace)
                                    } else {
                                        context.getString(R.string.input_question_hint)
                                    },
                                    style = inputTextStyle,
                                )
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).contentReceiver(imagePasteReceiver).onPreviewKeyEvent(onEnterToSendKeyEvent),
                            textStyle = inputTextStyle,
                            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                            keyboardOptions =
                                KeyboardOptions(
                                    imeAction = if (enableEnterToSend) ImeAction.Send else ImeAction.Default
                                ),
                            onKeyboardAction = { if (enableEnterToSend) handleEnterSendAction() },
                            colors =
                                OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    disabledBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,
                                ),
                            shape = RoundedCornerShape(14.dp),
                            enabled = !isProcessing || allowTextInputWhileProcessing,
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Transparent,
                                    modifier =
                                        Modifier
                                            .widthIn(min = 0.dp, max = 220.dp)
                                            .border(
                                                width = 1.dp,
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                                shape = RoundedCornerShape(12.dp),
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable(onClick = onModelSelectorClick),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = modelLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 160.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector =
                                                if (showModelSelectorPopup.value) {
                                                    Icons.Default.KeyboardArrowUp
                                                } else {
                                                    Icons.Default.KeyboardArrowDown
                                                },
                                            contentDescription = context.getString(R.string.select_model_config),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }

                                Box(
                                    modifier =
                                        Modifier
                                            .padding(start = 6.dp)
                                            .size(34.dp)
                                            .clickable(
                                                enabled = true,
                                                onClick = {
                                                    showModelSelectorPopup.value = false
                                                    showExtraSettingsPopup.value = !showExtraSettingsPopup.value
                                                },
                                            ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = context.getString(R.string.settings_options),
                                    tint =
                                        if (showExtraSettingsPopup.value) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    modifier = Modifier.size(20.dp),
                                )
                            }

                                Box(
                                    modifier =
                                        Modifier
                                            .padding(start = 8.dp)
                                            .size(36.dp)
                                            .clickable(
                                                enabled = true,
                                                onClick = {
                                                    showModelSelectorPopup.value = false
                                                    showExtraSettingsPopup.value = false
                                                    setShowAttachmentPanel(!showAttachmentPanel)
                                                },
                                            ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = context.getString(R.string.add_attachment),
                                    tint =
                                        if (showAttachmentPanel) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
                                        },
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Spacer(modifier = Modifier.width(6.dp))

                            val actionButtonBackground =
                                when {
                                    showCancelAction -> lerp(colorScheme.surfaceVariant, colorScheme.primary, 0.16f)
                                    showQueueAction -> MaterialTheme.colorScheme.tertiary
                                    canSendMessage ->
                                        if (isOverTokenLimit) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    else -> MaterialTheme.colorScheme.primary
                                }

                            val actionButtonIconTint =
                                when {
                                    showCancelAction -> lerp(colorScheme.onSurface, colorScheme.primary, 0.25f)
                                    showQueueAction -> MaterialTheme.colorScheme.onTertiary
                                    canSendMessage ->
                                        if (isOverTokenLimit) {
                                            MaterialTheme.colorScheme.onSecondary
                                        } else {
                                            MaterialTheme.colorScheme.onPrimary
                                        }
                                    else -> MaterialTheme.colorScheme.onPrimary
                                }

                            Box(
                                modifier = Modifier.size(40.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (showProcessingStatus) {
                                    CircularProgressIndicator(
                                        progress = { processingProgressValue },
                                        modifier = Modifier.fillMaxSize(),
                                        color = if (showCancelAction) colorScheme.primary.copy(alpha = 0.72f) else processingProgressColor,
                                        trackColor = if (showCancelAction) colorScheme.primary.copy(alpha = 0.14f) else processingProgressColor.copy(alpha = 0.2f),
                                        strokeWidth = if (showCancelAction) 1.5.dp else 2.dp,
                                    )
                                }

                                Box(
                                    modifier =
                                        Modifier
                                            .size(if (showCancelAction) 34.dp else 36.dp)
                                            .clip(CircleShape)
                                            .background(actionButtonBackground)
                                            .clickable(
                                                enabled = sendButtonEnabled,
                                                onClick = {
                                                    when {
                                                        showCancelAction -> onCancelMessage()
                                                        showQueueAction -> {
                                                            onQueueMessage()
                                                            setShowAttachmentPanel(false)
                                                        }
                                                        canSendMessage -> {
                                                            if (isOverTokenLimit) {
                                                                showTokenLimitDialog.value = true
                                                            } else {
                                                                onSendMessage()
                                                                setShowAttachmentPanel(false)
                                                            }
                                                        }
                                                        else -> {
                                                            actualViewModel.onFloatingButtonClick(
                                                                FloatingMode.FULLSCREEN,
                                                                voicePermissionLauncher,
                                                                colorScheme,
                                                                typography,
                                                            )
                                                        }
                                                    }
                                                },
                                            ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector =
                                            when {
                                                showCancelAction -> Icons.Rounded.Stop
                                                showQueueAction -> Icons.Default.Add
                                                canSendMessage -> Icons.AutoMirrored.Filled.Send
                                                else -> Icons.Default.Mic
                                            },
                                        contentDescription =
                                            when {
                                                showCancelAction -> context.getString(R.string.cancel)
                                                showQueueAction -> context.getString(R.string.chat_queue_add_message)
                                                canSendMessage -> context.getString(R.string.send)
                                                else -> context.getString(R.string.voice_input)
                                            },
                                        tint = actionButtonIconTint,
                                        modifier = Modifier.size(if (showCancelAction) 26.dp else 18.dp),
                                    )
                                }
                            }
                        }

                        tokenLimitWarning()
                    }
                }
            }

            AgentModelSelectorPopup(
                visible = showModelSelectorPopup.value,
                popupContainerColor = popupContainerColor,
                configSummaries = configSummaries,
                currentConfigMapping = effectiveConfigMapping,
                enableThinkingMode = enableThinkingMode,
                onToggleThinkingMode = onToggleThinkingMode,
                thinkingOptionId = thinkingOptionId,
                onThinkingOptionIdChange = onThinkingOptionIdChange,
                enableMaxContextMode = enableMaxContextMode,
                onToggleEnableMaxContextMode = onToggleEnableMaxContextMode,
                baseContextLengthInK = baseContextLengthInK,
                maxContextLengthInK = maxContextLengthInK,
                currentChatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                inputMenuRuntime = inputMenuRuntime,
                onSelectModel = onSelectModel,
                onManageModels = {
                    showModelSelectorPopup.value = false
                    onNavigateToModelConfig()
                },
                onDismiss = { showModelSelectorPopup.value = false },
            )

            AgentExtraSettingsPopup(
                visible = showExtraSettingsPopup.value,
                popupContainerColor = popupContainerColor,
                preferenceProfiles = preferenceProfiles,
                currentProfileId = effectiveProfileId,
                onSelectMemory = onSelectMemory,
                onManageMemory = {
                    showExtraSettingsPopup.value = false
                    onNavigateToMemoryBase()
                },
                enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                onToggleMemoryAutoUpdate = onToggleMemoryAutoUpdate,
                currentChatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                inputMenuRuntime = inputMenuRuntime,
                isAutoReadEnabled = isAutoReadEnabled,
                onToggleAutoRead = onToggleAutoRead,
                permissionLevel = permissionLevel,
                onSetPermissionLevel = onSetPermissionLevel,
                enableTools = enableTools,
                onToggleTools = onToggleTools,
                disableStreamOutput = disableStreamOutput,
                onToggleDisableStreamOutput = onToggleDisableStreamOutput,
                disableUserPreferenceDescription = disableUserPreferenceDescription,
                onToggleDisableUserPreferenceDescription = onToggleDisableUserPreferenceDescription,
                toolPromptVisibility = toolPromptVisibility,
                onSaveToolPromptVisibilityMap = onSaveToolPromptVisibilityMap,
                toolOrder = toolOrder,
                onSaveToolOrder = onSaveToolOrder,
                onNavigateToPackageManager = onNavigateToPackageManager,
                onManualMemoryUpdate = onManualMemoryUpdate,
                onDismiss = { showExtraSettingsPopup.value = false },
            )

            AttachmentSelectorPopupPanel(
                visible = showAttachmentPanel,
                containerColor = popupContainerColor,
                onAttachImage = { filePath -> onAttachmentRequest(filePath) },
                onAttachFile = { filePath -> onAttachmentRequest(filePath) },
                onAttachScreenContent = onAttachScreenContent,
                onAttachNotifications = onAttachNotifications,
                onAttachLocation = onAttachLocation,
                onAttachMemory = onAttachMemory,
                onAttachPackage = onAttachPackage,
                onTakePhoto = onTakePhoto,
                onDismiss = { setShowAttachmentPanel(false) },
            )
        }
    }
}
