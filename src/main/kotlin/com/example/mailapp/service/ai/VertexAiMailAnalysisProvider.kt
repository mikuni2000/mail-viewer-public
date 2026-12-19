package com.example.mailapp.service.ai

import com.example.mailapp.config.AiProperties
import com.fasterxml.jackson.databind.ObjectMapper
import com.google.auth.oauth2.GoogleCredentials
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient

/**
 * Google Cloud Vertex AI（Gemini API）を利用したメール診断プロバイダ実装。
 * Cloud Run 上のサービスアカウントやローカルの ADC（Application Default Credentials）で認証します。
 */
@Service
class VertexAiMailAnalysisProvider @Autowired constructor(
    private val aiProperties: AiProperties,
    private val objectMapper: ObjectMapper
) : AiMailAnalysisProvider {

    private var customRestClient: RestClient? = null
    private var customTokenSupplier: (() -> String)? = null

    @Volatile
    private var cachedCredentials: GoogleCredentials? = null

    internal constructor(
        aiProperties: AiProperties,
        objectMapper: ObjectMapper,
        restClient: RestClient,
        tokenSupplier: () -> String
    ) : this(aiProperties, objectMapper) {
        this.customRestClient = restClient
        this.customTokenSupplier = tokenSupplier
    }

    override val providerId: String = "vertex-ai"

    override val modelName: String
        get() = aiProperties.model.trim().ifEmpty { "gemini-3.5-flash-lite" }

    override fun isConfigured(): Boolean = aiProperties.vertex.projectId.trim().isNotEmpty()

    private fun resolveAccessToken(): String {
        customTokenSupplier?.let { return it() }
        return try {
            val credentials = cachedCredentials ?: synchronized(this) {
                cachedCredentials ?: GoogleCredentials.getApplicationDefault()
                    .createScoped(listOf("https://www.googleapis.com/auth/cloud-platform"))
                    .also { cachedCredentials = it }
            }
            credentials.refreshIfExpired()
            credentials.accessToken?.tokenValue
                ?: throw AiAnalysisException("Vertex AI 用のアクセストークンを取得できませんでした", 503)
        } catch (e: AiAnalysisException) {
            throw e
        } catch (e: Exception) {
            log.warn("Failed to obtain Google Cloud Application Default Credentials: {}", e.message)
            throw AiAnalysisException(
                "Vertex AI の認証情報（ADC）が見つかりません。gcloud auth application-default login またはサービスアカウントを確認してください",
                503,
                e
            )
        }
    }

    override fun analyze(input: AiMailAnalysisInput): AiMailAnalysisResult {
        val projectId = aiProperties.vertex.projectId.trim()
        if (projectId.isEmpty()) {
            throw AiAnalysisException("Vertex AI のプロジェクト ID（AI_VERTEX_PROJECT_ID）が設定されていません", 503)
        }

        val location = aiProperties.vertex.location.trim().ifEmpty { "global" }
        val host = if (location == "global") {
            "aiplatform.googleapis.com"
        } else {
            "$location-aiplatform.googleapis.com"
        }
        val url = "https://$host/v1/projects/$projectId/locations/$location/publishers/google/models/$modelName:generateContent"

        val token = resolveAccessToken()
        val restClient = customRestClient ?: GeminiGenerateContentSupport.buildRestClient(aiProperties.timeoutMs)

        return GeminiGenerateContentSupport.executeGenerateContent(
            restClient = restClient,
            url = url,
            authHeaderName = "Authorization",
            authHeaderValue = "Bearer $token",
            providerLabel = "Vertex AI",
            input = input,
            objectMapper = objectMapper
        )
    }

    companion object {
        private val log = LoggerFactory.getLogger(VertexAiMailAnalysisProvider::class.java)
    }
}
