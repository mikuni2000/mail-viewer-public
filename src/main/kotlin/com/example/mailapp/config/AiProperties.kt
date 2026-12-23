package com.example.mailapp.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * AI メール診断機能のプロバイダおよび接続設定。
 */
@ConfigurationProperties(prefix = "ai")
class AiProperties {
    var provider: String = "none"
    var apiKey: String = ""
    var model: String = "gemini-3.5-flash-lite"
    var timeoutMs: Long = 30000
    var gemini: GeminiProperties = GeminiProperties()
    var vertex: VertexProperties = VertexProperties()

    class GeminiProperties {
        var baseUrl: String = "https://generativelanguage.googleapis.com/v1beta"
    }

    class VertexProperties {
        var projectId: String = ""
        var location: String = "global"
    }

    fun normalizedProvider(): String = provider.trim().lowercase().ifEmpty { "none" }

    fun resolvedModel(): String = model.trim().ifEmpty { "gemini-3.5-flash-lite" }
}
