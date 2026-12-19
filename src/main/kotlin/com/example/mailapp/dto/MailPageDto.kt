package com.example.mailapp.dto

@JvmRecord
data class MailPageDto(
    val emails: List<MailSummaryDto>?,
    val page: Int,
    val size: Int,
    val totalMessages: Int,
    val totalPages: Int,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val folderTotalMessages: Int?,
    val folderUnreadMessages: Int?,
    val sortOrder: String?,
    val sortSupported: Boolean?
) {
    constructor(
        emails: List<MailSummaryDto>?,
        page: Int,
        size: Int,
        totalMessages: Int,
        totalPages: Int,
        hasPrevious: Boolean,
        hasNext: Boolean
    ) : this(emails, page, size, totalMessages, totalPages, hasPrevious, hasNext, null, null, null, null)

    constructor(
        emails: List<MailSummaryDto>?,
        page: Int,
        size: Int,
        totalMessages: Int,
        totalPages: Int,
        hasPrevious: Boolean,
        hasNext: Boolean,
        folderTotalMessages: Int?,
        folderUnreadMessages: Int?
    ) : this(
        emails,
        page,
        size,
        totalMessages,
        totalPages,
        hasPrevious,
        hasNext,
        folderTotalMessages,
        folderUnreadMessages,
        null,
        null
    )
}
