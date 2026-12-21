package com.ai.assistance.operit.data.collects

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

object ModelThinkingConfigDefaults {
        val DEFAULT_JSON: String =
                """
                [
                  {
                    "id": "openai-responses-reasoning-effort",
                    "providers": ["OPENAI_CODEX"],
                    "control": "levels",
                    "parameterLabel": "reasoning.effort",
                    "enable": [
                      {"path": "reasoning.summary", "value": "auto"},
                      {"path": "include", "value": ["reasoning.encrypted_content"]}
                    ],
                    "disable": [
                      {"path": "reasoning.effort", "value": "none"}
                    ],
                    "options": [
                      {"id": "low", "label": "low", "path": "reasoning.effort", "value": "low"},
                      {"id": "medium", "label": "medium", "path": "reasoning.effort", "value": "medium"},
                      {"id": "high", "label": "high", "path": "reasoning.effort", "value": "high"},
                      {"id": "xhigh", "label": "xhigh", "path": "reasoning.effort", "value": "xhigh"},
                      {"id": "max", "label": "max", "path": "reasoning.effort", "value": "max"}
                    ]
                  },
                  {
                    "id": "gemini-25-thinking-budget",
                    "providers": ["GOOGLE"],
                    "match": {"modelPrefix": ["gemini-2.5"]},
                    "control": "levels",
                    "parameterLabel": "thinkingBudget",
                    "enable": [
                      {"path": "generationConfig.thinkingConfig.includeThoughts", "value": true}
                    ],
                    "disable": [
                      {"path": "generationConfig.thinkingConfig.includeThoughts", "value": false},
                      {"path": "generationConfig.thinkingConfig.thinkingBudget", "value": 0}
                    ],
                    "options": [
                      {"id": "1024", "label": "1024", "path": "generationConfig.thinkingConfig.thinkingBudget", "value": 1024},
                      {"id": "4096", "label": "4096", "path": "generationConfig.thinkingConfig.thinkingBudget", "value": 4096},
                      {"id": "8192", "label": "8192", "path": "generationConfig.thinkingConfig.thinkingBudget", "value": 8192},
                      {"id": "16384", "label": "16384", "path": "generationConfig.thinkingConfig.thinkingBudget", "value": 16384},
                      {"id": "32768", "label": "32768", "path": "generationConfig.thinkingConfig.thinkingBudget", "value": 32768}
                    ]
                  },
                  {
                    "id": "gemini-thinking-level",
                    "providers": ["GOOGLE"],
                    "match": {"modelRegex": ["(?:^|/)gemini-(?:[3-9]|[1-9][0-9])(?:[.-]|$)"]},
                    "control": "levels",
                    "parameterLabel": "thinkingLevel",
                    "required": true,
                    "enable": [
                      {"path": "generationConfig.thinkingConfig.includeThoughts", "value": true}
                    ],
                    "options": [
                      {"id": "MINIMAL", "label": "MINIMAL", "path": "generationConfig.thinkingConfig.thinkingLevel", "value": "MINIMAL"},
                      {"id": "LOW", "label": "LOW", "path": "generationConfig.thinkingConfig.thinkingLevel", "value": "LOW"},
                      {"id": "MEDIUM", "label": "MEDIUM", "path": "generationConfig.thinkingConfig.thinkingLevel", "value": "MEDIUM"},
                      {"id": "HIGH", "label": "HIGH", "path": "generationConfig.thinkingConfig.thinkingLevel", "value": "HIGH"}
                    ]
                  }
                ]
                """.trimIndent()

        fun forProvider(providerTypeId: String): String {
                val provider = providerTypeId.trim().uppercase(Locale.US)
                if (provider.isEmpty()) {
                        return "[]"
                }

                val source = JSONArray(DEFAULT_JSON)
                val target = JSONArray()
                for (index in 0 until source.length()) {
                        val rule = source.optJSONObject(index) ?: continue
                        val providers = rule.optJSONArray("providers")
                        val providerTypeIds = rule.optJSONArray("providerTypeIds")
                        if (providers.containsProvider(provider) || providerTypeIds.containsProvider(provider)) {
                                val configRule = JSONObject(rule.toString())
                                configRule.remove("providers")
                                configRule.remove("providerTypeIds")
                                target.put(configRule)
                        }
                }
                return target.toString()
        }

}

private fun JSONArray?.containsProvider(provider: String): Boolean {
        if (this == null) {
                return false
        }
        for (index in 0 until length()) {
                if (optString(index, "").trim().uppercase(Locale.US) == provider) {
                        return true
                }
        }
        return false
}
