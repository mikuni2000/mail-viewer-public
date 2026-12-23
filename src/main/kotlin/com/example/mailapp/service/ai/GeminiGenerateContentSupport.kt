package com.example.mailapp.service.ai

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.http.MediaType
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.time.Duration

/**
 * Gemini Developer API / Vertex AI Gemini API 共通の generateContent リクエスト・レスポンス処理ヘルパー。
 */
internal object GeminiGenerateContentSupport {

    private val log = LoggerFactory.getLogger(GeminiGenerateContentSupport::class.java)

    private val RESPONSE_SCHEMA = mapOf(
        "type" to "OBJECT",
        "properties" to mapOf(
            "phishingScore" to mapOf("type" to "INTEGER"),
            "phishingRank" to mapOf("type" to "STRING"),
            "qualityScore" to mapOf("type" to "INTEGER"),
            "qualityRank" to mapOf("type" to "STRING"),
            "appliedMode" to mapOf("type" to "STRING"),
            "advice" to mapOf("type" to "STRING"),
            "securityReasons" to mapOf(
                "type" to "ARRAY",
                "items" to mapOf("type" to "STRING")
            ),
            "qualityReasons" to mapOf(
                "type" to "ARRAY",
                "items" to mapOf("type" to "STRING")
            )
        ),
        "required" to listOf(
            "phishingScore",
            "phishingRank",
            "qualityScore",
            "qualityRank",
            "appliedMode",
            "advice",
            "securityReasons",
            "qualityReasons"
        )
    )

    fun buildRestClient(timeoutMs: Long): RestClient {
        val timeout = Duration.ofMillis(timeoutMs.coerceAtLeast(3000L))
        val factory = SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(timeout)
            setReadTimeout(timeout)
        }
        return RestClient.builder()
            .requestFactory(factory)
            .build()
    }

    fun buildRequestBody(input: AiMailAnalysisInput): Map<String, Any> = mapOf(
        "systemInstruction" to mapOf(
            "parts" to listOf(mapOf("text" to AiPromptConstants.SYSTEM_PROMPT))
        ),
        "contents" to listOf(
            mapOf(
                "role" to "user",
                "parts" to listOf(mapOf("text" to AiPromptConstants.buildUserPrompt(input)))
            )
        ),
        "generationConfig" to mapOf(
            "temperature" to 0.2,
            "responseMimeType" to "application/json",
            "responseSchema" to RESPONSE_SCHEMA
        )
    )

    fun executeGenerateContent(
        restClient: RestClient,
        url: String,
        authHeaderName: String,
        authHeaderValue: String,
        providerLabel: String,
        input: AiMailAnalysisInput,
        objectMapper: ObjectMapper
    ): AiMailAnalysisResult {
        val responseJson: String = try {
            restClient
                .post()
                .uri(url)
                .header(authHeaderName, authHeaderValue)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(buildRequestBody(input))
                .retrieve()
                .body(String::class.java)
                ?: throw AiAnalysisException("$providerLabel から空のレスポンスが返されました", 502)
        } catch (e: RestClientResponseException) {
            val status = e.statusCode.value()
            log.warn("{} error: status={}, body={}", providerLabel, status, e.responseBodyAsString.take(400))
            when (status) {
                401, 403 -> throw AiAnalysisException("$providerLabel の認証に失敗しました（認証設定を確認してください）", 502, e)
                402 -> throw AiAnalysisException("$providerLabel のクレジット残高または請求設定を確認してください (HTTP 402)", 402, e)
                429 -> throw AiAnalysisException("$providerLabel のレート制限または利用枠上限に達しました", 429, e)
                else -> throw AiAnalysisException("$providerLabel 呼び出しに失敗しました (HTTP $status)", 502, e)
            }
        } catch (e: ResourceAccessException) {
            log.warn("{} timeout or connection error: {}", providerLabel, e.message)
            throw AiAnalysisException("$providerLabel への接続がタイムアウトしました", 504, e)
        } catch (e: AiAnalysisException) {
            throw e
        } catch (e: Exception) {
            log.error("Unexpected error calling {}: {}", providerLabel, e.message, e)
            throw AiAnalysisException("$providerLabel 呼び出し中にエラーが発生しました", 502, e)
        }

        return parseResponse(responseJson, providerLabel, objectMapper)
    }

    fun parseResponse(
        rawResponseJson: String,
        providerLabel: String,
        objectMapper: ObjectMapper
    ): AiMailAnalysisResult {
        val root = try {
            objectMapper.readTree(rawResponseJson)
        } catch (e: Exception) {
            throw AiAnalysisException("$providerLabel レスポンスの JSON 解析に失敗しました", 502, e)
        }

        val textNode = root.path("candidates")
            .path(0)
            .path("content")
            .path("parts")
            .path(0)
            .path("text")

        val jsonText = textNode.asText("").trim()
        if (jsonText.isEmpty()) {
            val blockReason = root.path("promptFeedback").path("blockReason").asText("")
            if (blockReason.isNotEmpty()) {
                throw AiAnalysisException("$providerLabel により応答がブロックされました ($blockReason)", 502)
            }
            throw AiAnalysisException("$providerLabel から診断テキストが返されませんでした", 502)
        }

        val parsed: JsonNode = try {
            objectMapper.readTree(jsonText)
        } catch (e: Exception) {
            log.warn("Failed to parse {} structured JSON: {}", providerLabel, jsonText.take(300))
            throw AiAnalysisException("AI 診断結果の形式解析に失敗しました", 502, e)
        }

        val phishingScore = parsed.path("phishingScore").asInt(0).coerceIn(0, 100)
        val qualityScore = parsed.path("qualityScore").asInt(0).coerceIn(0, 100)

        val phishingRank = parsed.path("phishingRank").asText("").trim().ifEmpty {
            when {
                phishingScore <= 20 -> "安全"
                phishingScore <= 60 -> "要注意"
                else -> "危険"
            }
        }
        val qualityRank = parsed.path("qualityRank").asText("").trim().ifEmpty {
            when {
                qualityScore >= 80 -> "優良"
                qualityScore >= 50 -> "標準"
                else -> "要改善"
            }
        }

        val appliedMode = parsed.path("appliedMode").asText("").trim().ifEmpty { "推定判定" }
        val advice = parsed.path("advice").asText("").trim()
        val securityReasons = extractStringList(parsed.path("securityReasons"))
        val qualityReasons = extractStringList(parsed.path("qualityReasons"))

        return AiMailAnalysisResult(
            phishingScore = phishingScore,
            phishingRank = phishingRank,
            qualityScore = qualityScore,
            qualityRank = qualityRank,
            appliedMode = appliedMode,
            advice = advice,
            securityReasons = securityReasons,
            qualityReasons = qualityReasons
        )
    }

    private fun extractStringList(node: JsonNode): List<String> {
        if (!node.isArray) return emptyList()
        return node.mapNotNull { item ->
            item.asText("").trim().takeIf { it.isNotEmpty() }
        }
    }
}
