package com.example.mailapp.service

import com.example.mailapp.dto.AttachmentDto
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FromHeaderDto
import jakarta.mail.Address
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Part
import org.eclipse.angus.mail.imap.protocol.BODYSTRUCTURE
import org.slf4j.LoggerFactory
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Date

/**
 * Jakarta Mail / IMAPMessage の MIME 構造解析、RFC 2047 デコード、添付ファイル判定、
 * BIMI ロゴ抽出および本文抽出を担当するファサード。
 * 実装は MimeHeaderDecoder / MimeAttachmentInspector / MimeBodyExtractor へ委譲する。
 */
object ImapMessageParser {
    private val log = LoggerFactory.getLogger(ImapMessageParser::class.java)

    val DATE_FORMATTER: DateTimeFormatter = MimeHeaderDecoder.DATE_FORMATTER

    /**
     * メッセージ本文・添付ファイル・インライン画像(CID)の抽出結果
     */
    @JvmRecord
    data class ExtractedBody(
        val textBody: String,
        val htmlBody: String,
        val attachments: List<AttachmentDto>,
        val inlineImages: Map<String, String>
    )

    /**
     * Message から構造化ヘッダーキャッシュ DTO を構築する
     */
    fun toCachedHeaderDto(msg: Message, uid: Long, domainAuthService: DomainAuthService?): CachedHeaderDto {
        val subject = decodeHeader(getSubjectSafe(msg))
        val fromAddresses = getFromSafe(msg)
        val rawFrom = decodeAddresses(fromAddresses)
        val summaryFrom = decodeAddressesForSummary(fromAddresses)
        val fromHeader = parseFromHeader(fromAddresses, rawFrom, summaryFrom)
        val to = decodeAddresses(getToSafe(msg))
        val cc = decodeOptionalAddresses(getCcSafe(msg))
        val bcc = decodeOptionalAddresses(getBccSafe(msg))
        val replyTo = decodeOptionalAddresses(getReplyToSafe(msg))
        val dateStr = formatDate(getDateSafe(msg))
        val internalDateStr = formatDate(getInternalDateSafe(msg))
        val receivedDateStr = internalDateStr
        val hasAttachment = checkHasAttachmentFast(msg)

        val authHeaders = getHeaderSafe(msg, "Authentication-Results")
        val authResult = domainAuthService?.parse(authHeaders, rawFrom)
        val bimiLogoUrl = if (authResult != null && authResult.isBimiEligible) extractBimiLogo(msg) else null
        val oneClickUnsubscribe = hasOneClickUnsubscribe(msg)

        return CachedHeaderDto(
            uid,
            subject,
            fromHeader,
            to,
            cc,
            bcc,
            replyTo,
            dateStr,
            internalDateStr,
            receivedDateStr,
            hasAttachment,
            bimiLogoUrl,
            authResult,
            oneClickUnsubscribe
        )
    }

    private val listUnsubscribeUriRegex = Regex("<([^>]+)>")
    private val oneClickPostRegex = Regex("\\bList-Unsubscribe\\s*=\\s*One-Click\\b", RegexOption.IGNORE_CASE)

    /**
     * RFC 2369 (List-Unsubscribe の https:// URI) および RFC 8058 (List-Unsubscribe-Post: List-Unsubscribe=One-Click) の対応有無を判定する。
     */
    fun hasOneClickUnsubscribe(msg: Message): Boolean {
        val listUnsubscribe = getHeaderSafe(msg, "List-Unsubscribe")?.joinToString(", ") ?: return false
        val listUnsubscribePost = getHeaderSafe(msg, "List-Unsubscribe-Post")?.joinToString(", ") ?: return false
        if (!oneClickPostRegex.containsMatchIn(listUnsubscribePost)) return false
        return listUnsubscribeUriRegex.findAll(listUnsubscribe).any { match ->
            match.groupValues[1].trim().startsWith("https://", ignoreCase = true)
        }
    }

    /**
     * メッセージから本文（Text/HTML）・添付ファイル一覧・インライン画像(Data URI)を抽出する
     */
    @Throws(MessagingException::class, IOException::class)
    fun extractBody(messagePart: Part): ExtractedBody {
        val extractor = MimeBodyExtractor()
        extractor.extract(messagePart)
        return extractor.toExtractedBody()
    }

    /**
     * メッセージの全生ヘッダー文字列を抽出する
     */
    fun extractRawAllHeaders(msg: Message, uid: Long): String {
        val allHeadersSb = StringBuilder()
        try {
            val allHeaders = msg.allHeaders
            if (allHeaders != null) {
                while (allHeaders.hasMoreElements()) {
                    val h = allHeaders.nextElement()
                    allHeadersSb.append(h.name).append(": ").append(h.value).append("\n")
                }
            }
        } catch (e: Exception) {
            log.warn("Failed to extract all headers for detail UID {}", uid, e)
        }
        return allHeadersSb.toString()
    }

    /**
     * 指定インデックスの添付ファイル Part を再帰探索する
     */
    @Throws(MessagingException::class, IOException::class)
    fun findAttachmentPart(part: Part, targetIndex: Int, counter: IntArray): Part? =
        MimeAttachmentInspector.findAttachmentPart(part, targetIndex, counter)

    fun parseFromHeader(addresses: Array<Address>?, rawFrom: String?, summaryFrom: String?): FromHeaderDto =
        MimeHeaderDecoder.parseFromHeader(addresses, rawFrom, summaryFrom)

    fun checkHasAttachmentFast(msg: Message?): Boolean =
        MimeAttachmentInspector.checkHasAttachmentFast(msg)

    fun checkBodyStructureForAttachment(bs: BODYSTRUCTURE?): Boolean =
        MimeAttachmentInspector.checkBodyStructureForAttachment(bs)

    fun extractBimiLogo(msg: Message): String? =
        MimeAttachmentInspector.extractBimiLogo(msg)

    fun decodeAttachmentFileName(raw: String?, index: Int): String =
        MimeHeaderDecoder.decodeAttachmentFileName(raw, index)

    fun fixLatin1Mojibake(text: String?): String? =
        MimeHeaderDecoder.fixLatin1Mojibake(text)

    fun cleanContentType(part: Part): String =
        MimeAttachmentInspector.cleanContentType(part)

    fun estimateAttachmentSize(part: Part?): Long =
        MimeAttachmentInspector.estimateAttachmentSize(part)

    fun decodeHeader(text: String?): String =
        MimeHeaderDecoder.decodeHeader(text)

    fun decodeOptionalAddresses(addresses: Array<Address>?): String? =
        MimeHeaderDecoder.decodeOptionalAddresses(addresses)

    fun decodeAddresses(addresses: Array<Address>?): String =
        MimeHeaderDecoder.decodeAddresses(addresses)

    fun decodeAddressesForSummary(addresses: Array<Address>?): String =
        MimeHeaderDecoder.decodeAddressesForSummary(addresses)

    fun formatDate(date: Date?): String =
        MimeHeaderDecoder.formatDate(date)

    fun getHeaderSafe(msg: Message, headerName: String): Array<String>? =
        MimeHeaderDecoder.getHeaderSafe(msg, headerName)

    fun getSubjectSafe(msg: Message): String? =
        MimeHeaderDecoder.getSubjectSafe(msg)

    fun getFromSafe(msg: Message): Array<Address>? =
        MimeHeaderDecoder.getFromSafe(msg)

    internal fun parseAddressesFallback(rawHeader: String?): Array<Address>? =
        MimeHeaderDecoder.parseAddressesFallback(rawHeader)

    fun getToSafe(msg: Message): Array<Address>? =
        MimeHeaderDecoder.getToSafe(msg)

    fun getCcSafe(msg: Message): Array<Address>? =
        MimeHeaderDecoder.getCcSafe(msg)

    fun getBccSafe(msg: Message): Array<Address>? =
        MimeHeaderDecoder.getBccSafe(msg)

    fun getReplyToSafe(msg: Message): Array<Address>? =
        MimeHeaderDecoder.getReplyToSafe(msg)

    fun getDateSafe(msg: Message): Date? =
        MimeHeaderDecoder.getDateSafe(msg)

    fun getInternalDateSafe(msg: Message): Date? =
        MimeHeaderDecoder.getInternalDateSafe(msg)
}
