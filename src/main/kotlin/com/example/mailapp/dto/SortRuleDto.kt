package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * 振り分けルールの最大登録件数
 */
const val MAX_SORT_RULES = 50

/**
 * 振り分け条件の対象ヘッダー項目
 */
enum class SortRuleField {
    FROM_DOMAIN,
    FROM,
    TO_OR_CC,
    SUBJECT;

    /**
     * 1ルール内での排他グループキー（FROM_DOMAIN と FROM は同時指定不可）
     */
    fun exclusivityKey(): String = when (this) {
        FROM_DOMAIN, FROM -> "FROM"
        else -> name
    }
}

/**
 * 差出人ドメイン条件の検索文字列を正規化する（前後空白・先頭の @ / . を除去して小文字化）
 */
fun normalizeSortRuleDomain(raw: String): String {
    return raw.trim().trimStart('@', '.').trim().lowercase()
}

/**
 * 振り分けルールの単一条件（部分一致）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleConditionDto(
    val field: SortRuleField = SortRuleField.FROM,
    val value: String = "",
    val caseSensitive: Boolean = false
)

/**
 * 振り分けルール1件分の定義
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleDto(
    val id: String = "",
    val conditions: List<SortRuleConditionDto> = emptyList(),
    val targetFolder: String = "",
    val enabled: Boolean = true
)

/**
 * Redis 等への永続化用ラッパー DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleStorageDto(
    val rules: List<SortRuleDto> = emptyList()
)

/**
 * ルール一覧保存リクエスト DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleListRequest(
    val rules: List<SortRuleDto> = emptyList()
)

/**
 * ルール一覧取得・保存レスポンス DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleListResponse(
    val rules: List<SortRuleDto> = emptyList(),
    val maxRules: Int = MAX_SORT_RULES
)

/**
 * XML インポート結果レスポンス DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleImportResponse(
    val rules: List<SortRuleDto> = emptyList(),
    val importedCount: Int = 0,
    val maxRules: Int = MAX_SORT_RULES
)

/**
 * 振り分けルールテスト（ドライラン）チャンク実行リクエスト DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleTestChunkRequest(
    val folder: String = "",
    val uids: List<Long> = emptyList(),
    val rules: List<SortRuleDto> = emptyList()
)

/**
 * 振り分けテスト一致／未一致サンプルメール DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleTestSampleDto(
    val uid: Long = 0L,
    val subject: String = "",
    val from: String = ""
)

/**
 * 振り分けルールテスト（ドライラン）チャンク実行レスポンス DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleTestChunkResponse(
    val processedCount: Int = 0,
    val cachedCount: Int = 0,
    val fetchedCount: Int = 0,
    val ruleHitCounts: Map<String, Int> = emptyMap(),
    val unmatchedCount: Int = 0,
    val ruleSamples: Map<String, List<SortRuleTestSampleDto>> = emptyMap(),
    val unmatchedSamples: List<SortRuleTestSampleDto> = emptyList(),
    val unmatchedDomainCounts: Map<String, Int> = emptyMap()
)
