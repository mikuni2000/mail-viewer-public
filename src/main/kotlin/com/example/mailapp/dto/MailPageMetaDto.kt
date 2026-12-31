package com.example.mailapp.dto

/**
 * メール一覧ストリーミング配信時のページおよびフォルダー全体のメタデータDTO
 */
@JvmRecord
data class MailPageMetaDto(
    val page: Int,
    val size: Int,
    val totalMessages: Int,
    val totalPages: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val folderTotalMessages: Int,
    val folderUnreadMessages: Int?,
    val sortOrder: String?,
    val sortSupported: Boolean?,
    val folderRecentMessages: Int? = null
) {
    constructor(
        page: Int,
        size: Int,
        totalMessages: Int,
        totalPages: Int,
        hasPrevious: Boolean,
        hasNext: Boolean,
        folderTotalMessages: Int,
        folderUnreadMessages: Int?
    ) : this(
        page,
        size,
        totalMessages,
        totalPages,
        hasPrevious,
        hasNext,
        folderTotalMessages,
        folderUnreadMessages,
        null,
        null,
        null
    )
}
