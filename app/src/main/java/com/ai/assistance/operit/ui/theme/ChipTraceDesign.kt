package com.ai.assistance.operit.ui.theme

import android.content.Context
import android.os.SystemClock
import com.ai.assistance.operit.data.model.InputProcessingState
import kotlinx.coroutines.delay
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R

internal val LocalChipTrace = staticCompositionLocalOf { false }
private const val DESIGN_KEY = "chiptrace_enabled"

@Stable
internal class DesignChoice(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("operit_design", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean(DESIGN_KEY, false))
        private set

    fun select(value: Boolean) {
        prefs.edit().putBoolean(DESIGN_KEY, value).apply()
        enabled = value
    }
}

internal val LocalDesignChoice = staticCompositionLocalOf<DesignChoice?> { null }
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

@Composable
internal fun ChipTraceSelector() {
    val choice = LocalDesignChoice.current ?: return
    val active = choice.enabled
    val colors = MaterialTheme.colorScheme
    val edge by animateColorAsState(if (active) colors.primary.copy(alpha = 0.42f) else colors.outlineVariant)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, edge), color = colors.surface
    ) {
        Row(
            Modifier.background(Brush.linearGradient(listOf(colors.primary.copy(alpha = 0.11f), Color.Transparent)))
                .toggleable(value = active, role = Role.Switch, onValueChange = choice::select)
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.chiptrace_design), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.chiptrace_design_hint), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            Switch(checked = active, onCheckedChange = null)
        }
    }
}

// Measures visible waiting time only, not CPU activity or a worker timeout.
@Composable
internal fun ToolWaitBadge(state: InputProcessingState) {
    val name = when (state) {
        is InputProcessingState.ExecutingTool -> state.toolName
        is InputProcessingState.ToolProgress -> state.toolName
        else -> return
    }
    key(name) {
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
