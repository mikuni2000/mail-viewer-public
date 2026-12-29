package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * メールヘッダー全体のキャッシュDTO。
 * 送信者（Fromヘッダー全体）を構造化した FromHeaderDto を含み、
 * 一覧表示および詳細表示に必要なパース済みヘッダー情報を保持します。
 * 本文・添付ファイルバイナリおよび生ヘッダー全文（rawAllHeaders）は含まれないため（生ヘッダーは詳細表示時のオンデマンド取得）、
 * メモリ消費を低く抑えつつ、一覧表示（MailSummaryDtoへの変換）および詳細表示の双方で0ms活用されます。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class CachedHeaderDto(
    val uid: Long,
    val subject: String?,
    val fromHeader: FromHeaderDto?, // 構造化されたFromヘッダー
    val to: String?,                // 例: "受信者名 <recipient@example.com>"
    val cc: String?,                // 例: "CC受信者 <cc@example.com>" (存在しない場合は null)
    val bcc: String?,               // 例: "BCC受信者 <bcc@example.com>" (存在しない場合は null)
    val replyTo: String?,           // 例: "返信先 <reply@example.com>" (存在しない場合は null)
    val sentDate: String?,          // 送信日時フォーマット文字列 (Dateヘッダー: 作成日時)
    val internalDate: String?,      // IMAPサーバー受信日時 (INTERNALDATE) フォーマット文字列
    val receivedDate: String?,      // 受信日時フォーマット文字列 (INTERNALDATEと同義)
    val hasAttachment: Boolean,     // 添付ファイル有無
    val bimiLogoUrl: String?,       // BIMIロゴ画像URL
    val authResult: DomainAuthDto?, // 送信ドメイン認証結果 (SPF, DKIM, DMARC, BIMI)
    val hasOneClickUnsubscribe: Boolean = false // RFC 8058 ワンクリック配信停止対応有無
) {
    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        cc: String?,
        bcc: String?,
        replyTo: String?,
        sentDate: String?,
        internalDate: String?,
        receivedDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, cc, bcc, replyTo,
        sentDate, internalDate, receivedDate, hasAttachment, bimiLogoUrl, authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        cc: String?,
        replyTo: String?,
        sentDate: String?,
        internalDate: String?,
        receivedDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, cc, null, replyTo,
        sentDate, internalDate, receivedDate, hasAttachment, bimiLogoUrl, authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        cc: String?,
        replyTo: String?,
        sentDate: String?,
        internalDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, cc, null, replyTo,
        sentDate, internalDate, null, hasAttachment, bimiLogoUrl, authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        cc: String?,
        replyTo: String?,
        sentDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, cc, null, replyTo,
        sentDate, null, null, hasAttachment, bimiLogoUrl, authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        cc: String?,
        sentDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, cc, null, null,
        sentDate, null, null, hasAttachment, bimiLogoUrl, authResult
    )

    constructor(
        uid: Long,
        subject: String?,
        fromHeader: FromHeaderDto?,
        to: String?,
        sentDate: String?,
        hasAttachment: Boolean,
        bimiLogoUrl: String?,
        authResult: DomainAuthDto?,
        rawAllHeaders: String?
    ) : this(
        uid, subject, fromHeader, to, null, null, null,
        sentDate, null, null, hasAttachment, bimiLogoUrl, authResult
    )

    /**
     * 従来のFrom文字列表現（後方互換用）
     */
    @JsonIgnore
    fun from(): String = fromHeader?.raw ?: ""

    /**
     * 生ヘッダー全文（キャッシュ廃止・詳細時オンデマンド取得のため常にnull）
     */
    @JsonIgnore
    fun rawAllHeaders(): String? = null

    /**
     * 一覧用の送信者名（後方互換用）
     */
    @JsonIgnore
    fun summaryFrom(): String {
        if (fromHeader == null) return ""
        return if (!fromHeader.name.isNullOrBlank()) {
            fromHeader.name
        } else {
            fromHeader.raw ?: ""
        }
    }

    /**
     * 一覧表示用サマリーDTO (MailSummaryDto) に変換
     * 最新のSEEN（既読）フラグおよびFLAGGED（スター）フラグを引数として受け取り合成します。
     * 構造化された fromHeader および完全な authResult も含めて変換するため、
     * フロントエンド一覧キャッシュから詳細ヘッダーパネルを即座に0msでフル描画可能となります。
     */
    @JsonIgnore
    fun toSummary(seen: Boolean, flagged: Boolean = false): MailSummaryDto {
        var authStatus: String? = null
        var dmarcDomain: String? = null

        if (authResult != null) {
            val dmarcStatus = authResult.dmarc?.status
            if (!dmarcStatus.isNullOrBlank()) {
                authStatus = dmarcStatus.uppercase()
                val dmarcDom = authResult.dmarc.domain
                dmarcDomain = if (!dmarcDom.isNullOrBlank()) dmarcDom else fromHeader?.domain
            } else if (authResult.authServId != null) {
                authStatus = "NONE"
                dmarcDomain = fromHeader?.domain
            }
        }

        // BIMIロゴは自サーバー検証で資格を満たし、かつヘッダ埋め込み(data:image/)の場合のみ採用
        val effectiveBimiLogoUrl = if (authResult != null && authResult.isBimiEligible) {
            bimiLogoUrl?.takeIf { it.startsWith("data:image/") }
        } else {
            null
        }

        return MailSummaryDto(
            uid,
            subject,
            summaryFrom(),
            sentDate,
            internalDate,
            receivedDate,
            seen,
            flagged,
            hasAttachment,
            effectiveBimiLogoUrl,
            authStatus,
            dmarcDomain,
            to,
            cc,
            bcc,
            replyTo,
            fromHeader,
            authResult,
            hasOneClickUnsubscribe = hasOneClickUnsubscribe
        )
    }

    @JsonIgnore
    fun toSummary(seen: Boolean): MailSummaryDto = toSummary(seen, false)

    /**
     * 移動先フォルダーで新しく採番されたUID（COPYUID）を反映した新しい CachedHeaderDto を生成する
     */
    @JsonIgnore
    fun withUid(newUid: Long): CachedHeaderDto = copy(uid = newUid)
}
