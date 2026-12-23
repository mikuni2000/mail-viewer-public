package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * AI メール診断の API レスポンスおよびキャッシュ保存用 DTO。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class AiMailAnalysisResponse(
    val phishingScore: Int,
    val phishingRank: String,
    val qualityScore: Int,
    val qualityRank: String,
    val appliedMode: String,
    val advice: String,
    val securityReasons: List<String>,
    val qualityReasons: List<String>,
    val provider: String,
    val model: String,
    val cached: Boolean,
    val analyzedAt: String,
    val promptVersion: String? = null
) {
    fun toSummary(): AiAnalysisSummaryDto = AiAnalysisSummaryDto(
        phishingScore = phishingScore,
        phishingRank = phishingRank,
        qualityScore = qualityScore,
        qualityRank = qualityRank
    )
}

/**
 * 一覧・詳細ヘッダー表示用の軽量な AI 診断スコアサマリー DTO。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class AiAnalysisSummaryDto(
    val phishingScore: Int,
    val phishingRank: String,
    val qualityScore: Int,
    val qualityRank: String
)

/**
 * AI 診断で使用するプロンプト（System Prompt / 対象メール用 User Prompt）のプレビュー DTO。
 */
@JvmRecord
data class AiPromptPreviewDto(
    val promptVersion: String,
    val systemPrompt: String,
    val userPrompt: String
)
