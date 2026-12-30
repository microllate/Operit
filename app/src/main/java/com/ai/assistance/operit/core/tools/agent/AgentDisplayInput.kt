package com.ai.assistance.operit.core.tools.agent

import android.view.KeyEvent
import com.ai.assistance.operit.core.tools.system.AndroidPermissionLevel
import com.ai.assistance.operit.core.tools.system.AndroidShellExecutor
import com.ai.assistance.operit.core.tools.system.ShellIdentity
import com.ai.assistance.operit.data.preferences.androidPermissionPreferences

/** Pin each operation to the display observed before dispatch. Never retry on display 0. */
internal class AgentDisplayInput(private val agentId: String, private val display: Int?) {
    private val virtual = agentId.isNotBlank() && agentId != "default"
    private val root = virtual && androidPermissionPreferences.getPreferredPermissionLevel() == AndroidPermissionLevel.ROOT

    private suspend fun dispatch(args: String, binder: suspend () -> Boolean): Boolean {
        if (!virtual) return binder()
        val id = display?.takeIf { it > 0 } ?: return false
        if (ShowerController.getDisplayId(agentId) != id) return false
        if (!root) return binder()
        if (androidPermissionPreferences.getPreferredPermissionLevel() != AndroidPermissionLevel.ROOT) return false
        // The Shower service runs as shell and can swallow INJECT_EVENTS failures.
        // Only fixed verbs and integers reach the command, never model text or clipboard data.
        val result = AndroidShellExecutor.executeShellCommand("input -d $id $args", ShellIdentity.ROOT)
        return result.success && result.exitCode == 0 && result.stderr.isBlank() &&
            result.stdout.isBlank() && ShowerController.getDisplayId(agentId) == id
    }

    suspend fun tap(x: Int, y: Int) = dispatch("tap $x $y") { ShowerController.tap(agentId, x, y) }

    suspend fun swipe(x: Int, y: Int, endX: Int, endY: Int) =
        dispatch("swipe $x $y $endX $endY 300") { ShowerController.swipe(agentId, x, y, endX, endY) }

    suspend fun key(code: Int) = dispatch("keyevent $code") { ShowerController.key(agentId, code) }

    suspend fun selectAll() = dispatch("keycombination ${KeyEvent.KEYCODE_CTRL_LEFT} ${KeyEvent.KEYCODE_A}") {
        ShowerController.keyWithMeta(agentId, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
    }
}
