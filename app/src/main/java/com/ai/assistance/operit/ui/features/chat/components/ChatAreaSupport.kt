package com.ai.assistance.operit.ui.features.chat.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.ui.common.markdown.markdownToPlainTextForCopy
import com.ai.assistance.operit.util.LatexMathMlConverter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun renderCopyText(context: Context, source: String, clean: Boolean): String =
    withContext(Dispatchers.Default) {
        val markdown = if (clean) cleanMessageContentForCopy(source) else source
        markdownToPlainTextForCopy(markdown) { formulas ->
            LatexMathMlConverter.convertAll(context, formulas)
        }
    }

private enum class MessageCopyMode {
    PLAIN_TEXT,
    MARKDOWN_SOURCE,
    XML_SOURCE,
}

private const val COPY_PREVIEW_SHEET_HEIGHT_FRACTION = 0.7f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MessageCopyPreviewBottomSheet(
    content: MessageCopyContent,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val screenHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val sheetMaxHeight =
        remember(screenHeightDp) {
            (screenHeightDp * COPY_PREVIEW_SHEET_HEIGHT_FRACTION).coerceIn(200.dp, 720.dp)
        }
    var copyMode by remember(content) { mutableStateOf(MessageCopyMode.PLAIN_TEXT) }
    var plainText by remember(content.markdownSource) { mutableStateOf<String?>(null) }
    LaunchedEffect(content.markdownSource, context) {
        plainText = renderCopyText(context, content.markdownSource, clean = false)
    }
    val displayedText = when (copyMode) {
        MessageCopyMode.PLAIN_TEXT -> plainText.orEmpty()
        MessageCopyMode.MARKDOWN_SOURCE -> content.markdownSource
        MessageCopyMode.XML_SOURCE -> content.xmlSource
    }
    val copyButtonText = when (copyMode) {
        MessageCopyMode.PLAIN_TEXT -> stringResource(R.string.copy_plain_text)
        MessageCopyMode.MARKDOWN_SOURCE -> stringResource(R.string.copy_markdown_source)
        MessageCopyMode.XML_SOURCE -> stringResource(R.string.copy_xml_source)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = sheetMaxHeight)
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                text = stringResource(id = R.string.copy_message),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                FilterChip(
                    selected = copyMode == MessageCopyMode.PLAIN_TEXT,
                    onClick = { copyMode = MessageCopyMode.PLAIN_TEXT },
                    label = { Text(stringResource(R.string.plain_text)) }
                )
                FilterChip(
                    selected = copyMode == MessageCopyMode.MARKDOWN_SOURCE,
                    onClick = { copyMode = MessageCopyMode.MARKDOWN_SOURCE },
                    label = { Text(stringResource(R.string.markdown_source)) }
                )
                FilterChip(
                    selected = copyMode == MessageCopyMode.XML_SOURCE,
                    onClick = { copyMode = MessageCopyMode.XML_SOURCE },
                    label = { Text(stringResource(R.string.xml_source)) }
                )
            }
            if (copyMode == MessageCopyMode.PLAIN_TEXT && plainText == null) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .padding(bottom = 12.dp)
                ) {
                    CircularProgressIndicator()
                }
            } else {
                SelectionContainer(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = displayedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    enabled = copyMode != MessageCopyMode.PLAIN_TEXT || plainText != null,
                    onClick = {
                        clipboardManager.setText(AnnotatedString(displayedText))
                        Toast.makeText(
                            context,
                            context.getString(R.string.message_copied_to_clipboard),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                ) {
                    Text(text = copyButtonText)
                }
            }
        }
    }
}

internal fun hasDisplayableTokenStats(message: ChatMessage): Boolean {
    return message.inputTokens > 0 || message.cachedInputTokens > 0 || message.outputTokens > 0
}

internal fun calculateMessageTokenSpeed(outputTokens: Long, outputDurationMs: Long): Double? {
    if (outputTokens <= 0L || outputDurationMs <= 0L) return null
    return outputTokens.toDouble() * 1000.0 / outputDurationMs.toDouble()
}

internal fun hasDisplayableTokenSpeedStats(message: ChatMessage): Boolean {
    return calculateMessageTokenSpeed(message.outputTokens, message.outputDurationMs) != null
}

internal fun hasDisplayableTimingStats(message: ChatMessage): Boolean {
    return message.waitDurationMs > 0L || message.outputDurationMs > 0L
}

internal fun hasDisplayableMessageTimestamp(message: ChatMessage): Boolean {
    return message.completedAt > 0L
}

private fun formatCompactDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0ms"
    return if (durationMs >= 1000L) {
        if (durationMs >= 10_000L) {
            String.format(Locale.getDefault(), "%.0fs", durationMs / 1000f)
        } else {
            String.format(Locale.getDefault(), "%.1fs", durationMs / 1000f)
        }
    } else {
        "${durationMs}ms"
    }
}

private fun formatCompactTokenSpeed(tokenSpeed: Double): String {
    return String.format(Locale.getDefault(), "%.1f", tokenSpeed)
}

// One listener per chat, not one per visible message.
@Composable
internal fun rememberChatTimeZoneId(): String {
    val context = LocalContext.current
    var zoneId by remember(context) { mutableStateOf(TimeZone.getDefault().id) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                    zoneId = TimeZone.getDefault().id
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        zoneId = TimeZone.getDefault().id
        onDispose { context.unregisterReceiver(receiver) }
    }
    return zoneId
}

private val compactTimestampFormatter = ThreadLocal<Pair<Locale, SimpleDateFormat>>()

private fun formatCompactTimestamp(completedAt: Long, locale: Locale, zoneId: String): String {
    if (completedAt <= 0L) return ""
    val cached = compactTimestampFormatter.get()
    val formatter = if (cached != null && cached.first == locale && cached.second.timeZone.id == zoneId) {
        cached.second
    } else {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale).also {
            it.timeZone = TimeZone.getTimeZone(zoneId)
            compactTimestampFormatter.set(locale to it)
        }
    }
    return formatter.format(Date(completedAt))
}

@Composable
internal fun MessageFooterBar(
    message: ChatMessage,
    showMessageTokenStats: Boolean,
    showMessageTimingStats: Boolean,
    showMessageTokenSpeed: Boolean,
    showMessageTimestamp: Boolean,
    timeZoneId: String,
    onSelectVariant: (Int) -> Unit,
) {
    val hasPrevious = message.selectedVariantIndex > 0
    val hasNext = message.selectedVariantIndex < message.variantCount - 1
    val context = LocalContext.current
    val tokenSummary =
        remember(context, message.inputTokens, message.cachedInputTokens, message.outputTokens) {
            val totalTokens = message.inputTokens + message.outputTokens
            context.getString(
                R.string.chat_message_token_stats_compact,
                totalTokens,
                message.cachedInputTokens,
                message.inputTokens,
                message.outputTokens,
                formatCacheHitRate(message.cachedInputTokens, message.inputTokens),
            )
        }
    val timeSummary =
        remember(context, message.waitDurationMs, message.outputDurationMs) {
            val totalDuration = (message.waitDurationMs + message.outputDurationMs).coerceAtLeast(0L)
            context.getString(
                R.string.chat_message_timing_stats_compact,
                formatCompactDuration(totalDuration),
                formatCompactDuration(message.waitDurationMs),
                formatCompactDuration(message.outputDurationMs),
            )
        }
    val tokenSpeedSummary =
        remember(context, message.outputTokens, message.outputDurationMs) {
            calculateMessageTokenSpeed(
                message.outputTokens,
                message.outputDurationMs,
            )?.let { tokenSpeed ->
                context.getString(
                    R.string.chat_message_token_speed_compact,
                    formatCompactTokenSpeed(tokenSpeed),
                )
            }
        }
    val timestampLocale = Locale.getDefault()
    val messageTimeSummary =
        remember(context, timestampLocale, timeZoneId, message.completedAt, message.cachedInputTokens, message.inputTokens) {
            val timestamp = context.getString(
                R.string.chat_message_timestamp_compact,
                formatCompactTimestamp(message.completedAt, timestampLocale, timeZoneId),
            )
            val label = context.getString(R.string.token_stats_cost_cache_hit)
            val rate = if (message.inputTokens > 0L) {
                formatCacheHitRate(message.cachedInputTokens, message.inputTokens)
            } else {
                "—"
            }
            "$timestamp · $label $rate"
        }
    val statsTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)

    Column(
        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (message.variantCount > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.chat_previous_variant),
                    tint =
                        if (hasPrevious) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clickable(enabled = hasPrevious) {
                                onSelectVariant(message.selectedVariantIndex - 1)
                            },
                )
                Text(
                    text =
                        stringResource(
                            R.string.chat_message_variant_counter,
                            message.selectedVariantIndex + 1,
                            message.variantCount,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.chat_next_variant),
                    tint =
                        if (hasNext) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clickable(enabled = hasNext) {
                                onSelectVariant(message.selectedVariantIndex + 1)
                            },
                )
            }
        }

        if (showMessageTokenStats && hasDisplayableTokenStats(message)) {
            Text(
                text = tokenSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }

        if (showMessageTimingStats && hasDisplayableTimingStats(message)) {
            Text(
                text = timeSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }

        if (showMessageTokenSpeed && tokenSpeedSummary != null) {
            Text(
                text = tokenSpeedSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }

        if (showMessageTimestamp && hasDisplayableMessageTimestamp(message)) {
            Text(
                text = messageTimeSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }
    }
}

@Composable
internal fun LoadingDotsIndicator(textColor: Color) {
    val infiniteTransition = rememberInfiniteTransition(label = "loading_dots")

    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val jumpHeight = -5f
        val animationDelay = 160

        (0..2).forEach { index ->
            val offsetY by
                infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = jumpHeight,
                    animationSpec =
                        infiniteRepeatable(
                            animation =
                                keyframes {
                                    durationMillis = 600
                                    0f at 0
                                    jumpHeight * 0.4f at 100
                                    jumpHeight * 0.8f at 200
                                    jumpHeight at 300
                                    jumpHeight * 0.8f at 400
                                    jumpHeight * 0.4f at 500
                                    0f at 600
                                },
                            repeatMode = RepeatMode.Restart,
                            initialStartOffset = StartOffset(index * animationDelay),
                        ),
                    label = "loading_dot_$index",
                )

            Box(
                modifier =
                    Modifier
                        .size(6.dp)
                        .offset(y = offsetY.dp)
                        .background(
                            color = textColor.copy(alpha = 0.6f),
                            shape = CircleShape,
                        ),
            )
        }
    }
}
