package com.example.mailapp.controller

internal fun requireFolder(folder: String?, errorMessage: String = "フォルダー名(folder)の指定が必要です"): String {
    if (folder.isNullOrBlank()) {
        throw IllegalArgumentException(errorMessage)
    }
    return folder
}

internal fun requireUids(uids: List<Long>?, errorMessage: String): List<Long> {
    if (uids.isNullOrEmpty()) {
        throw IllegalArgumentException(errorMessage)
    }
    return uids
}
