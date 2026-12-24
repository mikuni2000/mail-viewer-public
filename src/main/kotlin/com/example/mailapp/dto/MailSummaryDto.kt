package com.example.mailapp.dto

/**
 * 一覧表示用メールサマリーDTO。
 * ペイロードサイズおよび Redis キャッシュ消費量を削減するため、生ヘッダー全文（rawAllHeaders）は除外されています。
 * 件名・差出人構造体（fromHeader）・宛先・Cc・Bcc・日時・DMARC認証結果（authResult）などの構造化フィールドは
 * 保持されるため、メール選択時の 0ms プレビュー表示は維持されます。
 */
@JvmRecord
data class MailSummaryDto(
    val uid: Long,
    val subject: String?,
    val from: String?,
    val sentDate: String?,
    val internalDate: String?,
    val receivedDate: String?,
    val seen: Boolean,
    val flagged: Boolean,
    val hasAttachment: Boolean,
    val bimiLogoUrl: String?,
    val authStatus: String?,
    val dmarcDomain: String?,
    val to: String?,
    val cc: String?,
    val bcc: String?,
    val replyTo: String?,
    val fromHeader: FromHeaderDto?,
    val authResult: DomainAuthDto?,
    val fromCache: Boolean = false,
    val aiAnalysisSummary: AiAnalysisSummaryDto? = null,
    val hasOneClickUnsubscribe: Boolean = false,
    val sortTargetFolder: String? = null
) {
    constructor(
        uid: Long,
        subject: String?,
        from: String?,
        sentDate: String?,
        seen: Boolean,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authStatus: String?,
        dmarcDomain: String?,
        to: String?,
        fromHeader: FromHeaderDto?,
        authResult: DomainAuthDto?
    ) : this(
        uid,
        subject,
        from,
        sentDate,
        null,
        null,
        seen,
        false,
        hasAttachment,
        bimiLogoUrl,
        authStatus,
        dmarcDomain,
        to,
        null,
        null,
        null,
        fromHeader,
        authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        from: String?,
        sentDate: String?,
        seen: Boolean,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authStatus: String?,
        dmarcDomain: String?,
        to: String?
    ) : this(
        uid,
        subject,
        from,
        sentDate,
        null,
        null,
        seen,
        false,
        hasAttachment,
        bimiLogoUrl,
        authStatus,
        dmarcDomain,
        to,
        null,
        null,
        null,
        null,
        null
    )

    constructor(
        uid: Long,
        subject: String?,
        from: String?,
        sentDate: String?,
        seen: Boolean,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authStatus: String?,
        dmarcDomain: String?
    ) : this(
        uid,
        subject,
        from,
        sentDate,
        null,
        null,
        seen,
        false,
        hasAttachment,
        bimiLogoUrl,
        authStatus,
        dmarcDomain,
        null,
        null,
        null,
        null,
        null,
        null
    )

    fun withSeen(newSeen: Boolean): MailSummaryDto {
        if (this.seen == newSeen) return this
        return copy(seen = newSeen)
    }

    fun withFlagged(newFlagged: Boolean): MailSummaryDto {
        if (this.flagged == newFlagged) return this
        return copy(flagged = newFlagged)
    }

    fun withoutAuth(): MailSummaryDto {
        if (authStatus == null && dmarcDomain == null && authResult == null && bimiLogoUrl == null) {
            return this
        }
        return copy(bimiLogoUrl = null, authStatus = null, dmarcDomain = null, authResult = null)
    }
}
