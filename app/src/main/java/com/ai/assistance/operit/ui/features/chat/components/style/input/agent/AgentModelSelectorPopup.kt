package com.ai.assistance.operit.ui.features.chat.components.style.input.agent

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.ai.assistance.operit.api.chat.llmprovider.CodexCatalog
import com.ai.assistance.operit.api.chat.llmprovider.ThinkingQualityControl
import com.ai.assistance.operit.api.chat.llmprovider.ThinkingQualityMapping
import com.ai.assistance.operit.api.chat.llmprovider.ThinkingQualityMappingRegistry
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.model.getModelByIndex
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.model.getValidModelIndex
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleHookParams
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleDefinition
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuTogglePluginRegistry
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.InputMenuToggleSlots
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.CodexChoice
import com.ai.assistance.operit.ui.features.chat.components.style.input.common.ThinkingQualitySlider

@Composable
internal fun AgentModelSelectorPopup(
    visible: Boolean,
    popupContainerColor: Color,
    configSummaries: List<ModelConfigSummary>,
    currentConfigMapping: FunctionConfigMapping,
    enableThinkingMode: Boolean,
    onToggleThinkingMode: () -> Unit,
    thinkingOptionId: String,
    onThinkingOptionIdChange: (String) -> Unit,
    enableMaxContextMode: Boolean,
    onToggleEnableMaxContextMode: () -> Unit,
    baseContextLengthInK: Float,
    maxContextLengthInK: Float,
    currentChatId: String?,
    featureStates: Map<String, Boolean>,
    onToggleFeature: (String) -> Unit,
    inputMenuRuntime: String,
    onSelectModel: (String, Int) -> Unit,
    onManageModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    var showThinkingDropdown by remember { mutableStateOf(false) }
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
    val inputMenuTogglesBySlot = inputMenuToggles.groupBy { InputMenuToggleSlots.normalize(it.slot) }
    val currentConfig = configSummaries.find { it.id == currentConfigMapping.configId }
    val currentModelName = currentConfig?.let { config ->
        val validIndex = getValidModelIndex(config.modelName, currentConfigMapping.modelIndex)
        getModelByIndex(config.modelName, validIndex)
    }.orEmpty()
    val codexCatalog by CodexCatalog.models.collectAsState()
    var thinkingQualityMapping by remember(
        currentConfig?.id,
        currentConfig?.apiProviderTypeId,
        currentConfig?.apiEndpoint,
        currentConfig?.thinkingConfigurations,
        currentModelName,
    ) { mutableStateOf<ThinkingQualityMapping?>(null) }
    LaunchedEffect(
        codexCatalog,
        currentConfig?.id,
        currentConfig?.apiProviderTypeId,
        currentConfig?.apiEndpoint,
        currentConfig?.thinkingConfigurations,
        currentModelName
    ) {
        thinkingQualityMapping = ThinkingQualityMappingRegistry.resolveForModel(
            providerTypeId = currentConfig?.apiProviderTypeId.orEmpty(),
            modelName = currentModelName,
            apiEndpoint = currentConfig?.apiEndpoint.orEmpty(),
            thinkingConfigurations = currentConfig?.thinkingConfigurations.orEmpty(),
        )
    }
    LaunchedEffect(thinkingQualityMapping, thinkingOptionId) {
        val firstOption = thinkingQualityMapping?.options?.firstOrNull()
        if (thinkingQualityMapping?.directEffort != true && firstOption != null && thinkingQualityMapping?.optionFor(thinkingOptionId) == null) {
            onThinkingOptionIdChange(firstOption.id)
        }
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
                    AgentThinkingSettingsItem(
                        popupContainerColor = popupContainerColor,
                        enableThinkingMode = enableThinkingMode || thinkingQualityMapping?.reasoningRequired == true,
                        onToggleThinkingMode = if (thinkingQualityMapping?.reasoningRequired == true) ({}) else onToggleThinkingMode,
                        thinkingOptionId = thinkingOptionId,
                        thinkingQualityMapping = thinkingQualityMapping,
                        onThinkingOptionIdChange = { optionId ->
                            onThinkingOptionIdChange(optionId)
                        },
                        thinkingSlotToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.THINKING].orEmpty(),
                        expanded = showThinkingDropdown,
                        onExpandedChange = { showThinkingDropdown = it },
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.thinking_settings) to
                                    context.getString(R.string.thinking_settings_desc)
                        },
                        onThinkingModeInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.thinking_mode) to
                                    context.getString(R.string.thinking_mode_desc)
                        },
                        onThinkingQualityInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.thinking_quality) to
                                    context.getString(R.string.thinking_quality_desc)
                        },
                        onToggleInfoClick = { title, description ->
                            infoPopupContent = title to description
                        },
                    )
                    inputMenuTogglesBySlot[InputMenuToggleSlots.MODEL].orEmpty().forEach { toggle ->
                        AgentInputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description -> infoPopupContent = title to description },
                        )
                    }
                    inputMenuTogglesBySlot[InputMenuToggleSlots.TOOLS].orEmpty().forEach { toggle ->
                        AgentInputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description -> infoPopupContent = title to description },
                        )
                    }
                    inputMenuTogglesBySlot[InputMenuToggleSlots.GENERAL].orEmpty().forEach { toggle ->
                        AgentInputMenuToggleSettingItem(
                            toggle = toggle,
                            onInfoClick = { title, description -> infoPopupContent = title to description },
                        )
                    }
                    AgentMaxContextSettingItem(
                        enableMaxContextMode = enableMaxContextMode,
                        onToggleEnableMaxContextMode = onToggleEnableMaxContextMode,
                        onInfoClick = {
                            val normalLengthText =
                                if (baseContextLengthInK % 1f == 0f) {
                                    baseContextLengthInK.toInt().toString()
                                } else {
                                    String.format("%.1f", baseContextLengthInK)
                                }
                            val maxLengthText =
                                if (maxContextLengthInK % 1f == 0f) {
                                    maxContextLengthInK.toInt().toString()
                                } else {
                                    String.format("%.1f", maxContextLengthInK)
                                }
                            infoPopupContent =
                                context.getString(R.string.max_mode_title) to
                                    context.getString(
                                        R.string.max_mode_info,
                                        normalLengthText,
                                        maxLengthText,
                                    )
                        },
                    )
                    AgentModelSelectorItem(
                        popupContainerColor = popupContainerColor,
                        configSummaries = configSummaries,
                        currentConfigMapping = currentConfigMapping,
                        onSelectModel = onSelectModel,
                        expanded = true,
                        onExpandedChange = {},
                        allowCollapse = false,
                        onManageClick = onManageModels,
                        onInfoClick = {
                            infoPopupContent =
                                context.getString(R.string.model_config) to
                                    context.getString(R.string.model_config_desc)
                        },
                    )
                }
            }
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
private fun AgentThinkingSettingsItem(
    popupContainerColor: Color,
    enableThinkingMode: Boolean,
    onToggleThinkingMode: () -> Unit,
    thinkingOptionId: String,
    thinkingQualityMapping: ThinkingQualityMapping?,
    onThinkingOptionIdChange: (String) -> Unit,
    thinkingSlotToggles: List<InputMenuToggleDefinition>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    onThinkingModeInfoClick: () -> Unit,
    onThinkingQualityInfoClick: () -> Unit,
    onToggleInfoClick: (String, String) -> Unit,
) {
    val thinkingTypeText =
        when {
            thinkingQualityMapping?.directEffort == true -> if (thinkingOptionId == "default") {
                    stringResource(R.string.codex_model_default)
                } else thinkingOptionId
            enableThinkingMode -> stringResource(R.string.thinking_type_mode)
            else -> stringResource(R.string.thinking_type_off)
        }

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
            imageVector = Icons.Rounded.Psychology,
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
            text = stringResource(R.string.thinking_settings) + ":",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = thinkingTypeText,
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
                    .background(popupContainerColor)
                    .padding(horizontal = 12.dp),
        ) {
            if (thinkingQualityMapping?.directEffort == true) {
                CodexChoice(
                    label = stringResource(R.string.thinking_quality),
                    value = thinkingOptionId,
                    options = thinkingQualityMapping.options.map { it.id },
                    labels = thinkingQualityMapping.options.associate { it.id to it.displayLabel },
                    onSelect = onThinkingOptionIdChange
                )
            } else {
                AgentThinkingSubSettingItem(
                    title = stringResource(R.string.thinking_mode),
                    icon = if (enableThinkingMode) Icons.Rounded.Psychology else Icons.Outlined.Psychology,
                    iconTint =
                        if (enableThinkingMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        },
                    isChecked = enableThinkingMode,
                    onToggle = onToggleThinkingMode,
                    onInfoClick = onThinkingModeInfoClick,
                )
                if (enableThinkingMode) {
                    thinkingQualityMapping
                        ?.takeIf { it.control == ThinkingQualityControl.LEVELS }
                        ?.let { mapping ->
                            ThinkingQualitySlider(
                                label = stringResource(R.string.thinking_quality),
                                mapping = mapping,
                                value = thinkingOptionId,
                                onValueChange = onThinkingOptionIdChange,
                                onInfoClick = onThinkingQualityInfoClick,
                            )
                        }
                }
            }
            thinkingSlotToggles.forEach { toggle ->
                AgentInputMenuToggleSettingItem(
                    toggle = toggle,
                    onInfoClick = onToggleInfoClick,
                )
            }
        }
    }
}

@Composable
private fun AgentThinkingSubSettingItem(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    isChecked: Boolean,
    onToggle: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(
                    if (isChecked) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                    } else {
                        Color.Transparent
                    },
                )
                .toggleable(
                    value = isChecked,
                    onValueChange = { onToggle() },
                    role = Role.Switch,
                )
                .heightIn(min = 36.dp)
                .padding(horizontal = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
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
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = if (isChecked) FontWeight.Bold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color =
                    if (isChecked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Switch(
                checked = isChecked,
                onCheckedChange = null,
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
}

@Composable
private fun AgentMaxContextSettingItem(
    enableMaxContextMode: Boolean,
    onToggleEnableMaxContextMode: () -> Unit,
    onInfoClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .padding(horizontal = 12.dp)
                .toggleable(
                    value = enableMaxContextMode,
                    onValueChange = { onToggleEnableMaxContextMode() },
                    role = Role.Switch,
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Whatshot,
            contentDescription = null,
            tint =
                if (enableMaxContextMode) {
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
            text = stringResource(R.string.max_mode_title),
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = enableMaxContextMode,
            onCheckedChange = null,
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
private fun AgentModelSelectorItem(
    popupContainerColor: Color,
    configSummaries: List<ModelConfigSummary>,
    currentConfigMapping: FunctionConfigMapping,
    onSelectModel: (String, Int) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    allowCollapse: Boolean = true,
    onManageClick: () -> Unit,
    onInfoClick: () -> Unit,
) {
    val context = LocalContext.current
    val showAutoGlmError: () -> Unit = {
        Toast.makeText(
            context,
            context.getString(R.string.chat_autoglm_warning),
            Toast.LENGTH_LONG,
        ).show()
    }

    val currentConfig = configSummaries.find { it.id == currentConfigMapping.configId }
    var expandedConfigId by remember { mutableStateOf<String?>(null) }
    val currentModelName =
        currentConfig?.let { config ->
            val validIndex = getValidModelIndex(config.modelName, currentConfigMapping.modelIndex)
            getModelByIndex(config.modelName, validIndex)
        } ?: stringResource(R.string.not_selected)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .then(
                    if (allowCollapse) {
                        Modifier.clickable { onExpandedChange(!expanded) }
                    } else {
                        Modifier
                    },
                )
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
            text = stringResource(R.string.model) + ":",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = currentModelName.ifEmpty { stringResource(R.string.not_selected) },
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (allowCollapse) {
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }

    if (expanded) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(popupContainerColor)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (configSummaries.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_models_available),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            } else {
                configSummaries.forEach { config ->
                    val isSelected = config.id == currentConfigMapping.configId
                    val modelList = getModelList(config.modelName)
                    val hasMultipleModels = modelList.size > 1
                    val isExpanded = expandedConfigId == config.id

                    Column(modifier = Modifier.fillMaxWidth()) {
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
                                    .clickable {
                                        if (hasMultipleModels) {
                                            expandedConfigId = if (isExpanded) null else config.id
                                        } else {
                                            val singleModelName = modelList.firstOrNull().orEmpty()
                                            if (singleModelName.contains("autoglm", ignoreCase = true)) {
                                                showAutoGlmError()
                                            } else {
                                                onSelectModel(config.id, 0)
                                                onExpandedChange(false)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = config.name,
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
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                if (hasMultipleModels) {
                                    Text(
                                        text = stringResource(R.string.chat_model_count, modelList.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 10.sp,
                                    )
                                    Icon(
                                        imageVector =
                                            if (isExpanded) {
                                                Icons.Default.KeyboardArrowUp
                                            } else {
                                                Icons.Default.KeyboardArrowDown
                                            },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = config.modelName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        if (hasMultipleModels && isExpanded) {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .background(popupContainerColor)
                                        .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 8.dp),
                            ) {
                                val validIndex =
                                    getValidModelIndex(config.modelName, currentConfigMapping.modelIndex)
                                modelList.forEachIndexed { index, modelName ->
                                    val isModelSelected = isSelected && validIndex == index
                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(
                                                    if (isModelSelected) {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                                    } else {
                                                        Color.Transparent
                                                    },
                                                )
                                                .clickable {
                                                    if (modelName.contains("autoglm", ignoreCase = true)) {
                                                        showAutoGlmError()
                                                    } else {
                                                        onSelectModel(config.id, index)
                                                        onExpandedChange(false)
                                                        expandedConfigId = null
                                                    }
                                                }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = modelName,
                                            fontSize = 12.sp,
                                            fontWeight =
                                                if (isModelSelected) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                },
                                            color =
                                                if (isModelSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (index < modelList.size - 1) {
                                        Spacer(modifier = Modifier.height(2.dp))
                                    }
                                }
                            }
                        }
                        if (configSummaries.last() != config) {
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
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
        }
    }
}
