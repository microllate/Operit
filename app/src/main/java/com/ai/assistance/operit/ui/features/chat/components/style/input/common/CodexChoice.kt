package com.ai.assistance.operit.ui.features.chat.components.style.input.common

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R

@Composable
internal fun CodexChoice(
    label: String,
    value: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    labels: Map<String, String> = emptyMap(),
    footer: String? = null,
    onFooter: () -> Unit = {}
) {
    val defaultLabel = stringResource(R.string.codex_model_default)
    fun display(id: String): String {
        val label = labels[id] ?: id
        return if (id == "default") label.replaceFirst("default", defaultLabel) else label
    }
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Surface(
            onClick = { open = true },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(12.dp))
                Text(display(value), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.heightIn(max = 380.dp)) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(display(option)) },
                    trailingIcon = { if (value == option) Icon(Icons.Default.Check, null) },
                    onClick = { open = false; onSelect(option) }
                )
            }
            if (footer != null) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text(footer) }, onClick = { open = false; onFooter() })
            }
        }
    }
}
