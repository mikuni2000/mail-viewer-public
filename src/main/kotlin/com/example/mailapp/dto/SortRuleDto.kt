package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * 振り分け設定の最大登録件数
 */
const val MAX_SORT_RULES = 300

/**
 * 差出人の振り分け先。まだ決めていない差出人は登録しない。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleDto(
    /** メールアドレスか、ドメイン（配下のドメインもすべて含む）。複数の設定に当てはまるときは、細かい方を使う */
    val value: String = "",
    val targetFolder: String = ""
)

/**
 * Redis 等への永続化用ラッパー DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleStorageDto(
    val rules: List<SortRuleDto> = emptyList()
)

/**
 * 振り分け設定の保存リクエスト DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleListRequest(
    val rules: List<SortRuleDto> = emptyList()
)

/**
 * 振り分け設定の取得・保存レスポンス DTO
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
    /** 振り分け先のフォルダーを使えないため取り込まなかった差出人 */
    val skippedValues: List<String> = emptyList()
)

/**
 * 差出人の集計リクエスト DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleSendersRequest(
    val folder: String = "",
    val uids: List<Long> = emptyList()
)

/**
 * フルアドレスごとの差出人とメール件数
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleSenderDto(
    val address: String = "",
    val count: Int = 0
)

/**
 * 差出人の集計レスポンス DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SortRuleSendersResponse(
    val senders: List<SortRuleSenderDto> = emptyList(),
    /** 差出人のアドレスを読み取れず、振り分けの対象にできないメールの件数 */
    val unknownCount: Int = 0
)
