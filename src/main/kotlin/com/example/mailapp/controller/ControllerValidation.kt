package com.example.mailapp.controller

internal const val MAX_BATCH_UIDS = 100
internal const val MAX_FLAG_BATCH_UIDS = 500
internal const val MAX_SORT_RULE_TEST_UIDS = 250

internal fun requireFolder(folder: String?, errorMessage: String = "フォルダー名(folder)の指定が必要です"): String {
    if (folder.isNullOrBlank()) {
        throw IllegalArgumentException(errorMessage)
    }
    return folder
}

internal fun requireUids(
    uids: List<Long>?,
    errorMessage: String,
    maxCount: Int = MAX_BATCH_UIDS
): List<Long> {
    if (uids.isNullOrEmpty()) {
        throw IllegalArgumentException(errorMessage)
    }
    if (uids.size > maxCount) {
        throw IllegalArgumentException("一度に指定できるメール件数は最大${maxCount}件です（指定: ${uids.size}件）")
    }
    return uids
}
