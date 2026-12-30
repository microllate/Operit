package com.ai.assistance.operit.ui.features.chat.components.style.input.agent

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.library.MemoryAutoSaveScheduler
import com.ai.assistance.operit.data.model.MemorySpace
import com.ai.assistance.operit.data.preferences.MemorySearchSettingsPreferences
import com.ai.assistance.operit.data.repository.MemoryAutoSaveCandidateRepository
import com.ai.assistance.operit.ui.common.icons.MaterialIconNameResolver
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleHookParams
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleDefinition
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuTogglePluginRegistry
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleSlots
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.ToolPromptManagerDialog
import com.ai.assistance.operit.ui.permissions.PermissionLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun AgentExtraSettingsPopup(
    visible: Boolean,
    popupContainerColor: Color,
    preferenceProfiles: List<MemorySpace>,
    currentProfileId: String,
    onSelectMemory: (String) -> Unit,
    onManageMemory: () -> Unit,
    enableMemoryAutoUpdate: Boolean,
    onToggleMemoryAutoUpdate: () -> Unit,
    currentChatId: String?,
    featureStates: Map<String, Boolean>,
    onToggleFeature: (String) -> Unit,
    inputMenuRuntime: String,
    isAutoReadEnabled: Boolean,
    onToggleAutoRead: () -> Unit,
    permissionLevel: PermissionLevel,
    onSetPermissionLevel: (PermissionLevel) -> Unit,
    enableTools: Boolean,
    onToggleTools: () -> Unit,
    disableStreamOutput: Boolean,
    onToggleDisableStreamOutput: () -> Unit,
    disableUserPreferenceDescription: Boolean,
    onToggleDisableUserPreferenceDescription: () -> Unit,
    toolPromptVisibility: Map<String, Boolean>,
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit,
    toolOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    onNavigateToPackageManager: () -> Unit,
    onManualMemoryUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    var showMemoryDropdown by remember { mutableStateOf(false) }
    var showToolPermissionDropdown by remember { mutableStateOf(false) }
    var showBehaviorDropdown by remember { mutableStateOf(false) }
    var showPluginDropdown by remember { mutableStateOf(false) }
    var showToolPromptManagerDialog by remember { mutableStateOf(false) }
    var infoPopupContent by remember { mutableStateOf<Pair<String, String>?>(null) }
    val context = LocalContext.current
    val inputMenuToggles = InputMenuTogglePluginRegistry.changeVersion.collectAsState().value.let {
        InputMenuTogglePluginRegistry.createToggles(
            params = InputMenuToggleHookParams(
                context = context,
                chatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                runtime = inputMenuRuntime
            )
        )
    }
    val inputMenuTogglesBySlot = inputMenuToggles.groupBy { toggle -> InputMenuToggleSlots.normalize(toggle.slot) }
    val defaultInputMenuToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.DEFAULT].orEmpty()
    val pluginInputMenuToggles =
        inputMenuTogglesBySlot[InputMenuToggleSlots.GENERAL].orEmpty() + defaultInputMenuToggles
    val scope = rememberCoroutineScope()

    val buildMemoryAutoSaveDetail: suspend () -> String = {
        val pendingCandidateCount =
            MemoryAutoSaveCandidateRepository(context, currentProfileId).countPendingAndFailedCandidates()
        val minutesUntilNextSave =
            MemoryAutoSaveScheduler.getInstance()?.getMinutesUntilNextRun(currentProfileId)
                ?: MemorySearchSettingsPreferences(context, currentProfileId).loadAutoSaveIntervalMinutes().toLong()
        context.getString(
            R.string.memory_auto_update_runtime_status,
            pendingCandidateCount,
            minutesUntilNextSave
        )
    }

    Popup(
        alignment = Alignment.TopStart,
        onDismissRequest = onDismiss,
        properties =
            PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Card(
                modifier =
                    Modifier
                        .padding(bottom = 44.dp, end = 12.dp)
                        .width(300.dp)
                        .heightIn(max = 420.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                shape = RoundedCornerShape(8.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = popupContainerColor,
                    ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .verticalScroll(rememberScrollState()),
                ) {
                    AgentMemorySelectorItem(
                        preferenceProfiles = preferenceProfiles,
                        currentProfileId = currentProfileId,
                        onSelectMemory = onSelectMemory,
                        expanded = showMemoryDropdown,
                        onExpandedChange = { showMemoryDropdown = it },
                        onManageClick = onManageMemory,
                        enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                        onToggleMemoryAutoUpdate = onToggleMemoryAutoUpdate,
                        disableUserPreferenceDescription = disableUserPreferenceDescription,
                        onToggleDisableUserPreferenceDescription = onToggleDisableUserPreferenceDescription,
                        onManualMemoryUpdate = {
                            onManualMemoryUpdate()
                            onDismiss()
                        },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.memory) to
                                    context.getString(R.string.memory_desc)
                        },
                        onMemoryAutoUpdateInfoClick = {
                            scope.launch {
                                infoPopupContent =
                                    context.getString(R.string.memory_auto_update) to
                                        buildMemoryAutoSaveDetail()
                            }
                        },
                        onDisableUserPreferenceDescriptionInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.disable_user_preference_description) to
                                    context.getString(R.string.disable_user_preference_description_desc)
                        },
                        onManualMemoryUpdateInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.manual_memory_update) to
                                    context.getString(R.string.manual_memory_update_desc)
                        },
                    )

                    inputMenuTogglesBySlot[InputMenuToggleSlots.MEMORY].orEmpty().forEach { toggle ->
                        AgentInputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description -> infoPopupContent = title to description },
                        )
                    }

                    AgentToolsPermissionGroupItem(
                        enableTools = enableTools,
                        permissionLevel = permissionLevel,
                        expanded = showToolPermissionDropdown,
                        onExpandedChange = { showToolPermissionDropdown = it },
                        onSelectPermissionLevel = { level ->
                            if (!enableTools && level != PermissionLevel.FORBID) {
                                onToggleTools()
                            }
                            if (enableTools && level == PermissionLevel.FORBID) {
                                onToggleTools()
                            }
                            if (permissionLevel != level) {
                                onSetPermissionLevel(level)
                            }
                        },
                        toolSlotToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.TOOLS].orEmpty(),
                        onToggleInfoClick = { title, description -> infoPopupContent = title to description },
                        onManageTools = { showToolPromptManagerDialog = true },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.agent_menu_tools) to
                                    context.getString(R.string.auto_approve_desc)
                        },
                    )

                    AgentBehaviorSettingsGroupItem(
                        disableStreamOutput = disableStreamOutput,
                        onToggleDisableStreamOutput = onToggleDisableStreamOutput,
                        isAutoReadEnabled = isAutoReadEnabled,
                        onToggleAutoRead = onToggleAutoRead,
                        expanded = showBehaviorDropdown,
                        onExpandedChange = { showBehaviorDropdown = it },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.agent_menu_behavior) to
                                    context.getString(R.string.disable_stream_output_desc)
                        },
                        onDisableStreamOutputInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.disable_stream_output) to
                                    context.getString(R.string.disable_stream_output_desc)
                        },
                        onAutoReadInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.auto_read_message) to
                                    context.getString(R.string.auto_read_desc)
                        },
                    )

                    AgentPluginSettingsGroupItem(
                        toggles = pluginInputMenuToggles,
                        expanded = showPluginDropdown,
                        onExpandedChange = { showPluginDropdown = it },
                        onToggleInfoClick = { title, description -> infoPopupContent = title to description },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.agent_menu_plugins) to
                                    context.getString(R.string.manage_packages)
                        },
                    )
                }
            }
            ToolPromptManagerDialog(
                visible = showToolPromptManagerDialog,
                toolPromptVisibility = toolPromptVisibility,
                toolOrder = toolOrder,
                onSaveToolPromptVisibilityMap = onSaveToolPromptVisibilityMap,
                onSaveToolOrder = onSaveToolOrder,
                onDismissRequest = { showToolPromptManagerDialog = false },
                onManagePackagesClick = {
                    showToolPromptManagerDialog = false
                    onDismiss()
                    onNavigateToPackageManager()
                },
            )
            infoPopupContent?.let { content ->
                AgentInfoPopup(
                    popupContainerColor = popupContainerColor,
                    infoPopupContent = content,
                    onDismiss = { infoPopupContent = null },
                )
            }
        }
    }
}

@Composable
private fun AgentMemorySelectorItem(
    preferenceProfiles: List<MemorySpace>,
    currentProfileId: String,
    onSelectMemory: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onManageClick: () -> Unit,
    enableMemoryAutoUpdate: Boolean,
    onToggleMemoryAutoUpdate: () -> Unit,
    disableUserPreferenceDescription: Boolean,
    onToggleDisableUserPreferenceDescription: () -> Unit,
    onManualMemoryUpdate: () -> Unit,
    onInfoClick: () -> Unit,
    onMemoryAutoUpdateInfoClick: () -> Unit,
    onDisableUserPreferenceDescriptionInfoClick: () -> Unit,
    onManualMemoryUpdateInfoClick: () -> Unit,
) {
    val currentProfileName =
        preferenceProfiles.find { it.id == currentProfileId }?.name ?: stringResource(R.string.not_selected)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clickable { onExpandedChange(!expanded) }
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.DataObject,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp),
        )
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.memory) + ":",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = currentProfileName,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }

    if (expanded) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            preferenceProfiles.forEach { profile ->
                val isSelected = profile.id == currentProfileId
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                } else {
                                    Color.Transparent
                                },
                            )
                            .clickable { onSelectMemory(profile.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = profile.name,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (preferenceProfiles.last() != profile) {
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clickable(onClick = onManageClick),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.manage_config),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                )
            }
            AgentSimpleToggleSettingItem(
                title = stringResource(R.string.memory_auto_update),
                icon = if (enableMemoryAutoUpdate) Icons.Rounded.Save else Icons.Outlined.Save,
                isChecked = enableMemoryAutoUpdate,
                onToggle = onToggleMemoryAutoUpdate,
                onInfoClick = onMemoryAutoUpdateInfoClick,
            )
            AgentSimpleToggleSettingItem(
                title = stringResource(R.string.disable_user_preference_description),
                icon = Icons.Outlined.DataObject,
                isChecked = disableUserPreferenceDescription,
                onToggle = onToggleDisableUserPreferenceDescription,
                onInfoClick = onDisableUserPreferenceDescriptionInfoClick,
            )
            AgentActionSettingItem(
                title = stringResource(R.string.manual_memory_update),
                icon = Icons.Outlined.Save,
                onClick = onManualMemoryUpdate,
                onInfoClick = onManualMemoryUpdateInfoClick,
            )
        }
    }
}

@Composable
private fun AgentSettingsGroupHeader(
    title: String,
    value: String,
    icon: ImageVector,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clickable { onExpandedChange(!expanded) }
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp),
        )
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun AgentToolsPermissionGroupItem(
    enableTools: Boolean,
    permissionLevel: PermissionLevel,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectPermissionLevel: (PermissionLevel) -> Unit,
    toolSlotToggles: List<InputMenuToggleDefinition>,
    onToggleInfoClick: (String, String) -> Unit,
    onManageTools: () -> Unit,
    onInfoClick: () -> Unit,
) {
    val effectiveLevel = if (enableTools) permissionLevel else PermissionLevel.FORBID
    val valueText =
        when (effectiveLevel) {
            PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
            PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
            PermissionLevel.FORBID -> stringResource(R.string.agent_menu_permission_disabled)
        }

    AgentSettingsGroupHeader(
        title = stringResource(R.string.agent_menu_tools),
        value = valueText,
        icon = Icons.Outlined.Security,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        onInfoClick = onInfoClick,
    )

    if (expanded) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            AgentPermissionSegmentedControl(
                selectedLevel = effectiveLevel,
                onSelectPermissionLevel = onSelectPermissionLevel,
            )
            toolSlotToggles.forEach { toggle ->
                AgentInputMenuToggleSettingItem(
                    toggle = toggle,
                    onInfoClick = onToggleInfoClick,
                )
            }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clickable(onClick = onManageTools),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.manage_tools),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun AgentPermissionSegmentedControl(
    selectedLevel: PermissionLevel,
    onSelectPermissionLevel: (PermissionLevel) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.permission_level),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
        listOf(PermissionLevel.FORBID, PermissionLevel.ASK, PermissionLevel.ALLOW).forEach { level ->
            val isSelected = selectedLevel == level
            val label =
                when (level) {
                    PermissionLevel.ALLOW -> stringResource(R.string.permission_level_allow)
                    PermissionLevel.ASK -> stringResource(R.string.permission_level_ask)
                    PermissionLevel.FORBID -> stringResource(R.string.agent_menu_permission_disabled)
                }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.Transparent
                            },
                        )
                        .border(
                            1.dp,
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            },
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 10.dp)
                        .clickable { onSelectPermissionLevel(level) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color =
                        if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (level != PermissionLevel.ALLOW) {
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
        }
    }
}

@Composable
private fun AgentBehaviorSettingsGroupItem(
    disableStreamOutput: Boolean,
    onToggleDisableStreamOutput: () -> Unit,
    isAutoReadEnabled: Boolean,
    onToggleAutoRead: () -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    onDisableStreamOutputInfoClick: () -> Unit,
    onAutoReadInfoClick: () -> Unit,
) {
    val valueText =
        if (disableStreamOutput) {
            stringResource(R.string.agent_menu_behavior_non_streaming)
        } else {
            stringResource(R.string.agent_menu_behavior_streaming)
        }

    AgentSettingsGroupHeader(
        title = stringResource(R.string.agent_menu_behavior),
        value = valueText,
        icon = Icons.Outlined.Speed,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        onInfoClick = onInfoClick,
    )

    if (expanded) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp),
        ) {
            AgentSimpleToggleSettingItem(
                title = stringResource(R.string.disable_stream_output),
                icon = if (disableStreamOutput) Icons.Outlined.Block else Icons.Outlined.Speed,
                isChecked = disableStreamOutput,
                onToggle = onToggleDisableStreamOutput,
                onInfoClick = onDisableStreamOutputInfoClick,
            )
            AgentSimpleToggleSettingItem(
                title = stringResource(R.string.auto_read_message),
                icon =
                    if (isAutoReadEnabled) {
                        Icons.AutoMirrored.Rounded.VolumeUp
                    } else {
                        Icons.AutoMirrored.Outlined.VolumeOff
                    },
                isChecked = isAutoReadEnabled,
                onToggle = onToggleAutoRead,
                onInfoClick = onAutoReadInfoClick,
            )
        }
    }
}

@Composable
private fun AgentPluginSettingsGroupItem(
    toggles: List<InputMenuToggleDefinition>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onToggleInfoClick: (String, String) -> Unit,
    onInfoClick: () -> Unit,
) {
    val enabledCount = toggles.count { it.isChecked }
    val valueText = "${enabledCount}/${toggles.size}"

    AgentSettingsGroupHeader(
        title = stringResource(R.string.agent_menu_plugins),
        value = valueText,
        icon = Icons.Outlined.Hub,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        onInfoClick = onInfoClick,
    )

    if (expanded) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp),
        ) {
            toggles.forEach { toggle ->
                AgentInputMenuToggleSettingItem(
                    toggle = toggle,
                    onInfoClick = onToggleInfoClick,
                )
            }
        }
    }
}

@Composable
private fun AgentSimpleToggleSettingItem(
    title: String,
    icon: ImageVector,
    isChecked: Boolean,
    isEnabled: Boolean = true,
    onToggle: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .toggleable(
                    value = isChecked,
                    enabled = isEnabled,
                    onValueChange = { onToggle() },
                    role = Role.Switch,
                )
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint =
                if (!isEnabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                } else if (isChecked) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                },
            modifier = Modifier.size(16.dp),
        )
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color =
                if (isEnabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = isChecked,
            onCheckedChange = null,
            enabled = isEnabled,
            modifier = Modifier.scale(0.65f),
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
        )
    }
}

@Composable
internal fun AgentInputMenuToggleSettingItem(
    toggle: InputMenuToggleDefinition,
    onInfoClick: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val toggleTitle =
        if (toggle.titleRes != 0) stringResource(toggle.titleRes)
        else toggle.title.orEmpty()
    val toggleIcon = MaterialIconNameResolver.resolveOrDefault(toggle.icon, Icons.Outlined.Hub)
    AgentSimpleToggleSettingItem(
        title = toggleTitle,
        icon = toggleIcon,
        isChecked = toggle.isChecked,
        isEnabled = toggle.isEnabled,
        onToggle = toggle.onToggle,
        onInfoClick = {
            val infoTitle =
                if (toggle.titleRes != 0) context.getString(toggle.titleRes)
                else toggle.title.orEmpty()
            val infoDescription =
                if (toggle.descriptionRes != 0) context.getString(toggle.descriptionRes)
                else toggle.description.orEmpty()
            onInfoClick(infoTitle, infoDescription)
        },
    )
}

@Composable
private fun AgentActionSettingItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp),
        )
        IconButton(onClick = onInfoClick, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.details),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun AgentInfoPopup(
    popupContainerColor: Color,
    infoPopupContent: Pair<String, String>,
    onDismiss: () -> Unit,
) {
    Popup(
        alignment = Alignment.TopStart,
        onDismissRequest = onDismiss,
        properties =
            PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            ),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Card(
                modifier =
                    Modifier
                        .padding(bottom = 52.dp, end = 12.dp)
                        .width(220.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                shape = RoundedCornerShape(8.dp),
                colors =
                    CardDefaults.cardColors(
                        containerColor = popupContainerColor,
                    ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text(
                        text = infoPopupContent.first,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = infoPopupContent.second,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 20.sp,
                    )
                }
            }
        }
    }
}
