package com.example.mailapp.dto

@JvmRecord
data class MailDetailDto(
    val uid: Long,
    val folder: String?,
    val subject: String?,
    val from: String?,
    val to: String?,
    val cc: String?,
    val bcc: String?,
    val replyTo: String?,
    val sentDate: String?,
    val internalDate: String?,
    val receivedDate: String?,
    val textBody: String?,
    val htmlBody: String?,
    val attachments: List<AttachmentDto>?,
    val seen: Boolean,
    val flagged: Boolean,
    val bimiLogoUrl: String?,
    val authResult: DomainAuthDto?,
    val rawAllHeaders: String?,
    val fromHeader: FromHeaderDto?,
    val isSpam: Boolean,
    val role: FolderRole?,
    val messageId: String? = null,
    val references: String? = null,
    val aiAnalysisSummary: AiAnalysisSummaryDto? = null,
    val hasOneClickUnsubscribe: Boolean = false,
    val inReplyTo: String? = null
) {
    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, bcc: String?, replyTo: String?,
        sentDate: String?, internalDate: String?, receivedDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, flagged: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?, isSpam: Boolean
    ) : this(
        uid, folder, subject, from, to, cc, bcc, replyTo,
        sentDate, internalDate, receivedDate, textBody, htmlBody, attachments,
        seen, flagged, bimiLogoUrl, authResult, rawAllHeaders, fromHeader, isSpam, FolderRole.fromFolderName(folder)
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, bcc: String?, replyTo: String?,
        sentDate: String?, internalDate: String?, receivedDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, flagged: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, bcc, replyTo,
        sentDate, internalDate, receivedDate, textBody, htmlBody, attachments,
        seen, flagged, bimiLogoUrl, authResult, rawAllHeaders, fromHeader, false, FolderRole.fromFolderName(folder)
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, replyTo: String?,
        sentDate: String?, internalDate: String?, receivedDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, flagged: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, null, replyTo,
        sentDate, internalDate, receivedDate, textBody, htmlBody, attachments,
        seen, flagged, bimiLogoUrl, authResult, rawAllHeaders, fromHeader, false, FolderRole.fromFolderName(folder)
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, replyTo: String?,
        sentDate: String?, internalDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, flagged: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, null, replyTo,
        sentDate, internalDate, null, textBody, htmlBody, attachments,
        seen, flagged, bimiLogoUrl, authResult, rawAllHeaders, fromHeader
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, replyTo: String?,
        sentDate: String?, internalDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, replyTo,
        sentDate, internalDate, null, textBody, htmlBody, attachments,
        seen, false, bimiLogoUrl, authResult, rawAllHeaders, fromHeader
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?, replyTo: String?,
        sentDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, replyTo,
        sentDate, null, textBody, htmlBody, attachments,
        seen, false, bimiLogoUrl, authResult, rawAllHeaders, fromHeader
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?, cc: String?,
        sentDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, cc, null,
        sentDate, null, textBody, htmlBody, attachments,
        seen, false, bimiLogoUrl, authResult, rawAllHeaders, fromHeader
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?,
        sentDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?,
        fromHeader: FromHeaderDto?
    ) : this(
        uid, folder, subject, from, to, null, null,
        sentDate, null, textBody, htmlBody, attachments,
        seen, false, bimiLogoUrl, authResult, rawAllHeaders, fromHeader
    )

    constructor(
        uid: Long, folder: String?, subject: String?, from: String?, to: String?,
        sentDate: String?, textBody: String?, htmlBody: String?, attachments: List<AttachmentDto>?,
        seen: Boolean, bimiLogoUrl: String?, authResult: DomainAuthDto?, rawAllHeaders: String?
    ) : this(
        uid, folder, subject, from, to, null, null,
        sentDate, null, textBody, htmlBody, attachments,
        seen, false, bimiLogoUrl, authResult, rawAllHeaders, null
    )
}
