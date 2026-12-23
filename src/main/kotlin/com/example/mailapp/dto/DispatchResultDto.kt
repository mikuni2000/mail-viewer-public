package com.example.mailapp.dto

/**
 * メール振り分け処理の実行結果DTO。
 */
@JvmRecord
data class DispatchResultDto(
    val success: Boolean,
    val totalProcessed: Int,
    val movedCount: Int,
    val skippedCount: Int,
    val destinations: Map<String, Int>?,
    val results: List<DispatchItemResult>?
) {
    @JvmRecord
    data class DispatchItemResult(
        val uid: Long,
        val targetFolder: String?,
        val status: String?,
        val destUid: Long?
    ) {
        constructor(uid: Long, targetFolder: String?, status: String?) : this(uid, targetFolder, status, null)
    }
}
