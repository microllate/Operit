package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiKeyAvailabilityStatus
import com.ai.assistance.operit.data.model.ApiKeyInfo
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatConfigReadinessTest {
    @Test
    fun googleWithValidKey_isReady() {
        assertReady(remoteConfig(ApiProviderType.GOOGLE, apiKey = "sk-valid"))
    }

    @Test
    fun googleWithChineseKey_isRejected() {
        assertIssue(
            ChatConfigReadinessIssue.API_KEY_INVALID,
            remoteConfig(ApiProviderType.GOOGLE, apiKey = "中文")
        )
    }

    @Test
    fun namedCloudProviderWithoutKey_isRejected() {
        assertIssue(
            ChatConfigReadinessIssue.API_KEY_MISSING,
            remoteConfig(ApiProviderType.GOOGLE, apiKey = "")
        )
    }

    @Test
    fun codexWithoutOAuthLogin_isRejected() {
        assertIssue(
            ChatConfigReadinessIssue.CODEX_LOGIN_REQUIRED,
            remoteConfig(
                ApiProviderType.OPENAI_CODEX,
                apiKey = "",
                endpoint = "https://chatgpt.com/backend-api/codex/responses",
            ),
        )
    }

    @Test
    fun codexWithOAuthLogin_doesNotRequireApiKey() {
        val result = ChatConfigReadiness.evaluate(
            config = remoteConfig(
                ApiProviderType.OPENAI_CODEX,
                apiKey = "",
                endpoint = "https://chatgpt.com/backend-api/codex/responses",
            ),
            modelIndex = 0,
            codexAuthenticated = true,
        )
        assertTrue(result.isReady)
    }

    @Test
    fun invalidEndpoint_isRejected() {
        assertIssue(
            ChatConfigReadinessIssue.ENDPOINT_INVALID,
            remoteConfig(ApiProviderType.GOOGLE, endpoint = "not a url")
        )
    }

    @Test
    fun availableKeyPool_satisfiesNamedCloudProvider() {
        val config =
            remoteConfig(ApiProviderType.GOOGLE, apiKey = "").copy(
                useMultipleApiKeys = true,
                apiKeyPool =
                    listOf(
                        ApiKeyInfo(
                            id = "key-1",
                            key = "sk-pool",
                            availabilityStatus = ApiKeyAvailabilityStatus.AVAILABLE
                        )
                    )
            )

        assertReady(config)
    }

    private fun remoteConfig(
        providerType: ApiProviderType,
        apiKey: String = "sk-valid",
        endpoint: String = "https://api.example.com/v1/chat/completions"
    ): ModelConfigData =
        ModelConfigData(
            id = "remote",
            name = "Remote",
            apiKey = apiKey,
            apiEndpoint = endpoint,
            modelName = "model-1",
            apiProviderType = providerType,
            apiProviderTypeId = providerType.name
        )

    private fun assertReady(config: ModelConfigData) {
        assertTrue(
            ChatConfigReadiness.evaluate(
                config = config,
                modelIndex = 0,
            ).isReady
        )
    }

    private fun assertIssue(expected: ChatConfigReadinessIssue, config: ModelConfigData) {
        assertEquals(
            expected,
            ChatConfigReadiness.evaluate(
                config = config,
                modelIndex = 0,
            ).issue
        )
    }
}
