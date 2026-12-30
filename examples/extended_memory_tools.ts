/* METADATA
{
    "name": "extended_memory_tools",

    "display_name": {
        "zh": "增强记忆工具",
        "en": "Extended Memory Tools"
    },
    "description": {
        "zh": "更新用户偏好。",
        "en": "Update user preferences."
    },
    "category": "Memory",
    "enabledByDefault": true,
    "tools": [
        {
            "name": "update_user_preferences",
            "description": { "zh": "更新用户偏好信息（至少提供一个字段）。", "en": "Update user preferences (provide at least one field)." },
            "parameters": [
                { "name": "birth_date", "description": { "zh": "可选：出生日期（Unix 毫秒时间戳）", "en": "Optional: birth date (Unix ms timestamp)" }, "type": "number", "required": false },
                { "name": "gender", "description": { "zh": "可选：性别", "en": "Optional: gender" }, "type": "string", "required": false },
                { "name": "personality", "description": { "zh": "可选：性格特征", "en": "Optional: personality" }, "type": "string", "required": false },
                { "name": "identity", "description": { "zh": "可选：身份/角色", "en": "Optional: identity/role" }, "type": "string", "required": false },
                { "name": "occupation", "description": { "zh": "可选：职业", "en": "Optional: occupation" }, "type": "string", "required": false },
                { "name": "ai_style", "description": { "zh": "可选：偏好 AI 交互风格", "en": "Optional: preferred AI interaction style" }, "type": "string", "required": false }
            ]
        }
    ]
}*/

const ExtendedMemoryTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    function resolveCallerCardId(): string | undefined {
        if (typeof getCallerCardId !== 'function') {
            return undefined;
        }
        const callerCardId = String(getCallerCardId() || '').trim();
        return callerCardId || undefined;
    }

    async function update_user_preferences(params: { birth_date?: number; gender?: string; personality?: string; identity?: string; occupation?: string; ai_style?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {};
        if (params.birth_date !== undefined) toolParams.birth_date = params.birth_date;
        if (params.gender !== undefined) toolParams.gender = params.gender;
        if (params.personality !== undefined) toolParams.personality = params.personality;
        if (params.identity !== undefined) toolParams.identity = params.identity;
        if (params.occupation !== undefined) toolParams.occupation = params.occupation;
        if (params.ai_style !== undefined) toolParams.ai_style = params.ai_style;

        const result = await toolCall({ name: "update_user_preferences", params: toolParams });
        const success = result.length > 0;
        return { success, message: '用户偏好更新完成', data: result };
    }

    async function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>, params: P) {
        try {
            const result = await func(params);
            complete(result);
        } catch (error: any) {
            console.error(`Tool ${func.name} failed unexpectedly`, error);
            complete({
                success: false,
                message: `工具执行时发生意外错误: ${error.message}`,
            });
        }
    }

    async function main() {
        const results: any[] = [];

        // 这些工具都可能修改记忆/偏好，默认不做自动化演示，避免污染用户数据。
        results.push({ tool: 'update_user_preferences', result: { success: null, message: '未测试（会修改用户偏好）' } });

        complete({
            success: true,
            message: "拓展记忆工具包加载完成（未执行破坏性测试）",
            data: { results }
        });
    }

    return {
        update_user_preferences: (params: { birth_date?: number; gender?: string; personality?: string; identity?: string; occupation?: string; ai_style?: string }) => wrapToolExecution(update_user_preferences, params),
        main,
    };
})();

exports.update_user_preferences = ExtendedMemoryTools.update_user_preferences;
exports.main = ExtendedMemoryTools.main;
