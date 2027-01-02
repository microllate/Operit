package com.ai.assistance.operit.ui.theme

import android.os.SystemClock
import com.ai.assistance.operit.data.model.InputProcessingState
import kotlinx.coroutines.delay
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

internal val traceShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

// Use the same ink, wells and hairlines as ChipTrace, independent of wallpaper hue.
private val night = darkColorScheme(
    primary = Color(0xFF9DC1FF), onPrimary = Color(0xFF102748),
    primaryContainer = Color(0xFF21395D), onPrimaryContainer = Color(0xFFD7E6FF),
    secondary = Color(0xFFC3ADFF), onSecondary = Color(0xFF30214F),
    secondaryContainer = Color(0xFF342C50), onSecondaryContainer = Color(0xFFE8DEFF),
    tertiary = Color(0xFF77E0B4), onTertiary = Color(0xFF073B2B),
    tertiaryContainer = Color(0xFF123E35), onTertiaryContainer = Color(0xFFACF5D5),
    background = Color(0xFF0A0F18), onBackground = Color(0xFFF0F5FF),
    surface = Color(0xFF111925), onSurface = Color(0xFFF0F5FF),
    surfaceVariant = Color(0xFF162235), onSurfaceVariant = Color(0xFFAABBD4),
    surfaceContainerLowest = Color(0xFF080D15), surfaceContainerLow = Color(0xFF101824),
    surfaceContainer = Color(0xFF162235), surfaceContainerHigh = Color(0xFF1C2B41),
    surfaceContainerHighest = Color(0xFF23334B), surfaceTint = Color(0xFF9DC1FF),
    outline = Color(0xFF758CAB), outlineVariant = Color(0xFF2A3B54),
    inversePrimary = Color(0xFF254CAD)
)
private val day = lightColorScheme(
    primary = Color(0xFF254CAD), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE8FF), onPrimaryContainer = Color(0xFF173676),
    secondary = Color(0xFF594399), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE7FF), onSecondaryContainer = Color(0xFF382561),
    tertiary = Color(0xFF126D50), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1F5E6), onTertiaryContainer = Color(0xFF104132),
    background = Color(0xFFEEF2F7), onBackground = Color(0xFF122037),
    surface = Color.White, onSurface = Color(0xFF122037),
    surfaceVariant = Color(0xFFE6EDF7), onSurfaceVariant = Color(0xFF455772),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFCFF),
    surfaceContainer = Color(0xFFF3F6FB), surfaceContainerHigh = Color(0xFFEDF3FF),
    surfaceContainerHighest = Color(0xFFE1EAF6), surfaceTint = Color(0xFF254CAD),
    outline = Color(0xFF657B98), outlineVariant = Color(0xFFD7E0ED),
    inversePrimary = Color(0xFF9DC1FF)
)
internal fun traceColors(dark: Boolean) = if (dark) night else day

// Measures visible waiting time only, not CPU activity or a worker timeout.
@Composable
internal fun ToolWaitBadge(state: InputProcessingState) {
    val preparingPrefix = stringResource(R.string.codex_preparing_tools, "").substringBefore("·").trim()
    val timerKey = when (state) {
        is InputProcessingState.ExecutingTool -> "tool:${state.toolName}"
        is InputProcessingState.ToolProgress -> "tool:${state.toolName}"
        is InputProcessingState.Receiving ->
            if (preparingPrefix.isNotEmpty() && state.message.startsWith(preparingPrefix)) {
                "prep:${state.message.substringBefore(" (").trim()}"
            } else {
                return
            }
        else -> return
    }
    key(timerKey) {
        val seconds by produceState(initialValue = 0L) {
            val start = SystemClock.elapsedRealtime()
            while (true) {
                delay(1000L)
                value = (SystemClock.elapsedRealtime() - start) / 1000L
            }
        }
        val colors = MaterialTheme.colorScheme
        val tint by animateColorAsState(if (seconds < 30L) colors.primary else colors.secondary)
        Surface(shape = RoundedCornerShape(50), color = tint.copy(alpha = 0.11f)) {
            Text(stringResource(R.string.chiptrace_wait, seconds), color = tint,
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Spacer(Modifier.width(8.dp))
    }
}
