package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.content.Context
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.core.tools.ADBResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.system.AndroidShellExecutor
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.ToolValidationResult
import kotlinx.coroutines.runBlocking

/** Executes Android shell commands through the configured permission-level executor. */
open class StandardShellToolExecutor(private val context: Context) {

    companion object {
        private const val TAG = "ShellToolExecutor"
    }

    fun invoke(tool: AITool): ToolResult {
        // Validate parameters
        val validationResult = validateParameters(tool)
        if (!validationResult.valid) {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = validationResult.errorMessage
            )
        }

        val command = tool.parameters.find { it.name == "command" }?.value ?: ""

        return try {
            fun parameter(name: String) = tool.parameters.firstOrNull { it.name == name }?.value.orEmpty()
            val environment = parameter("environment").trim().lowercase()
            val workdir = parameter("workdir")
            val requires = parameter("requires")
            val shellCommand = when (environment) {
                "", "android" -> {
                    require(workdir.isBlank() && requires.isBlank()) {
                        "workdir and requires need environment=termux"
                    }
                    command
                }
                "termux" -> TermuxShellEnvironment.prepare(context, command, workdir, requires)
                else -> error("execute_shell environment must be android or termux")
            }
            val result = runBlocking { AndroidShellExecutor.executeShellCommand(shellCommand) }

            if (result.success) {
                ToolResult(
                        toolName = tool.name,
                        success = true,
                        result =
                                ADBResultData(
                                        command = command,
                                        output = result.stdout,
                                        exitCode = result.exitCode
                                )
                )
            } else {
                // Combine stdout and stderr for error reporting
                val errorOutput =
                        if (result.stderr.isNotEmpty()) {
                            "${result.stderr.trim()}\n${result.stdout.trim()}"
                        } else {
                            result.stdout.trim()
                        }

                ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error =
                                "Shell command execution failed (exit code: ${result.exitCode}): $errorOutput"
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error executing shell command", e)
            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Shell command execution failed: ${e.message}"
            )
        }
    }

    /** Validates the parameters for the shell tool. */
    fun validateParameters(tool: AITool): ToolValidationResult {
        val command = tool.parameters.find { it.name == "command" }?.value

        // Shell input can include quoted source code. Validate presence here, not script text.
        return if (command.isNullOrBlank()) {
            ToolValidationResult(valid = false, errorMessage = "Command parameter is required")
        } else {
            ToolValidationResult(valid = true)
        }
    }
}
