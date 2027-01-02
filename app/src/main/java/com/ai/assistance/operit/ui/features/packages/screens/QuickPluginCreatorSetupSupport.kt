package com.ai.assistance.operit.ui.features.packages.screens

import android.content.Context
import com.ai.assistance.operit.core.tools.AIToolHandler
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.packTool.PackageManager
import com.ai.assistance.operit.data.model.ToolResult

private const val OPERIT_EDITOR_PACKAGE_NAME = "operit_editor"
internal fun runQuickPluginCreatorSetup(
    context: Context,
    packageManager: PackageManager,
    toolHandler: AIToolHandler
): ToolResult {
    return ToolResult(
        toolName = "$OPERIT_EDITOR_PACKAGE_NAME:debug_run_sandbox_script",
        success = false,
        result = StringResultData(""),
        error = "Remote setup scripts are disabled in this local build."
    )
}
