package com.example.mailapp.service.ai

import com.example.mailapp.config.AiProperties
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient

/**
 * Google AI Studio / Gemini Developer API を利用したメール診断プロバイダ実装。
 */
@Service
class GeminiAiMailAnalysisProvider @Autowired constructor(
    private val aiProperties: AiProperties,
    private val objectMapper: ObjectMapper
) : AiMailAnalysisProvider {

    private var customRestClient: RestClient? = null

    internal constructor(
        aiProperties: AiProperties,
        objectMapper: ObjectMapper,
        restClient: RestClient
    ) : this(aiProperties, objectMapper) {
        this.customRestClient = restClient
    }

    override val providerId: String = "gemini"

    override val modelName: String
        get() = aiProperties.model.trim().ifEmpty { "gemini-3.5-flash-lite" }

    override fun isConfigured(): Boolean = aiProperties.apiKey.trim().isNotEmpty()

    override fun analyze(input: AiMailAnalysisInput): AiMailAnalysisResult {
        val apiKey = aiProperties.apiKey.trim()
        if (apiKey.isEmpty()) {
            throw AiAnalysisException("Gemini API キーが設定されていません", 503)
        }

        val baseUrl = aiProperties.gemini.baseUrl.trim().trimEnd('/')
        val url = "$baseUrl/models/$modelName:generateContent"
        val restClient = customRestClient ?: GeminiGenerateContentSupport.buildRestClient(aiProperties.timeoutMs)

        return GeminiGenerateContentSupport.executeGenerateContent(
            restClient = restClient,
            url = url,
            authHeaderName = "x-goog-api-key",
            authHeaderValue = apiKey,
            providerLabel = "Gemini API",
            input = input,
            objectMapper = objectMapper
        )
    }

    internal fun parseGeminiResponse(rawResponseJson: String): AiMailAnalysisResult =
        GeminiGenerateContentSupport.parseResponse(rawResponseJson, "Gemini API", objectMapper)
}
