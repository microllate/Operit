package com.ai.assistance.operit.core.config

import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt

/** Keep native function schemas and XML tool descriptions in sync. */
internal fun shellToolPrompt(chinese: Boolean) = ToolPrompt(
    name = "execute_shell",
    description = if (chinese)
        "通过配置的 Root/Shizuku 执行 Android 命令，无需激活 super_admin。专用工具足够时优先使用。Termux 项目用 termux 环境，自动设置用户、网络组和临时目录。推送前查常识库“Termux 推送”，使用已有 Git 凭据，勿输出密钥或假设已安装 gh。"
    else
        "Run Android commands with configured Root/Shizuku without super_admin. Prefer dedicated tools when sufficient. Termux mode sets the user, network group and temp directory. Before pushing consult the saved Termux Git workflow and use configured credentials. Never print secrets or assume gh is installed.",
    parametersStructured = listOf(
        ToolParameterSchema("command", description = if (chinese) "原始命令或脚本" else "Command or script"),
        ToolParameterSchema("environment", description = if (chinese)
            "默认 android。Termux 本地 Git、Bash 用 termux（需 Root）" else
            "android (default) or termux for Termux Git and Bash (requires Root)", required = false),
        ToolParameterSchema("workdir", description = if (chinese)
            "仅 termux，绝对路径或相对 HOME 的目录，默认 HOME" else
            "Termux only. Absolute or HOME-relative directory, defaults to HOME", required = false),
        ToolParameterSchema("requires", description = if (chinese)
            "仅 termux，执行前检查的程序名，用逗号分隔，如 git,mktemp" else
            "Termux only. Comma-separated program names to check before execution, e.g. git,mktemp", required = false)
    )
)
