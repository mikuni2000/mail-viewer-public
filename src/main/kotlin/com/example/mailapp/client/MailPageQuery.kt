package com.example.mailapp.client

/**
 * メール一覧・検索・ソートの取得条件。
 */
@JvmRecord
data class MailPageQuery(
    val folderName: String,
    val page: Int = 1,
    val size: Int = 50,
    val refresh: Boolean = false,
    val query: String? = null,
    val since: String? = "3m",
    val target: String? = "header",
    val periodOffset: Int = 0,
    val sort: String? = "arrival",
    val condition: String? = "all",
    val prefetch: Boolean = true,
    val cacheOnly: Boolean = false
)
