package com.ai.assistance.operit.data.api

import com.ai.assistance.operit.data.preferences.GitHubUser
import kotlinx.serialization.Serializable

@Serializable
data class GitHubOAuthBrokerStartResponse(
    val ok: Boolean,
    val transactionId: String,
    val deliveryCredential: String,
    val authorizationUrl: String,
    val completionRedirectUri: String,
    val expiresAt: Long
)

data class GitHubOAuthBrokerClaimResult(
    val accessToken: String,
    val tokenType: String,
    val scope: String,
    val expiresIn: Long?,
    val refreshToken: String?,
    val user: GitHubUser
)

class GitHubOAuthBrokerService {
    suspend fun startLogin(completionRedirectUri: String): Result<GitHubOAuthBrokerStartResponse> =
        Result.failure(UnsupportedOperationException("Official OAuth broker disabled in this local build."))

    suspend fun claimLogin(
        transactionId: String,
        deliveryCredential: String
    ): Result<GitHubOAuthBrokerClaimResult> =
        Result.failure(UnsupportedOperationException("Official OAuth broker disabled in this local build."))
}
