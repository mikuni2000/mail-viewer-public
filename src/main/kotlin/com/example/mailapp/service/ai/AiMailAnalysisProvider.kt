package com.example.mailapp.service.ai

/**
 * AI プロバイダを抽象化する共通インターフェース。
 * 新しいプロバイダ（Vertex AI / OpenAI / Anthropic 等）を追加する際は本インターフェースを実装します。
 */
interface AiMailAnalysisProvider {

    /** プロバイダ識別子（例: "gemini", "vertex-ai", "openai"） */
    val providerId: String

    /** 使用するモデル名 */
    val modelName: String

    /** 必要な認証情報・設定が揃っているか */
    fun isConfigured(): Boolean

    /** 構造化されたメール入力データを解析し、診断結果を返す */
    fun analyze(input: AiMailAnalysisInput): AiMailAnalysisResult
}
