package com.example.mailapp.service

import com.example.mailapp.dto.FromHeaderDto
import jakarta.mail.Address
import jakarta.mail.Message
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeUtility
import org.slf4j.LoggerFactory
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.StringJoiner
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * メールヘッダー・アドレスの RFC 2047 デコード、文字化け救済、および安全なヘッダー/日付ゲッターを担当する。
 */
internal object MimeHeaderDecoder {
    private val log = LoggerFactory.getLogger(MimeHeaderDecoder::class.java)

    val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")
    private val JST_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")
    private val RFC2047_ENCODED_WORD = Pattern.compile("=\\?([^?]+)\\?([BbQq])\\?([^?]+)\\?=")

    fun parseFromHeader(addresses: Array<Address>?, rawFrom: String?, summaryFrom: String?): FromHeaderDto {
        if (addresses.isNullOrEmpty()) {
            return FromHeaderDto("(不明)", "", "", "(不明)")
        }
        val primary = addresses[0]
        var address: String
        var domain: String?

        if (primary is InternetAddress) {
            address = primary.address?.trim() ?: ""
            domain = DomainAuthService.extractDomainFromEmail(address)
        } else {
            address = primary.toString()
            domain = DomainAuthService.extractDomainFromEmail(address)
        }

        if (domain == null) domain = ""
        if (domain.isNotBlank() && address.contains("@")) {
            val atIdx = address.lastIndexOf('@')
            address = address.substring(0, atIdx + 1) + domain
        }
        val name = if (!summaryFrom.isNullOrBlank()) summaryFrom else address
        val raw = if (!rawFrom.isNullOrBlank()) rawFrom else primary.toString()

        return FromHeaderDto(name, address, domain, raw)
    }

    fun decodeAttachmentFileName(raw: String?, index: Int): String {
        if (raw.isNullOrBlank()) {
            return "attachment-${index + 1}"
        }
        val decoded = decodeHeader(raw)
        if (decoded.isBlank() || "(件名なし)" == decoded || "(題名なし)" == decoded) {
            return "attachment-${index + 1}"
        }
        return fixLatin1Mojibake(decoded) ?: decoded
    }

    /**
     * UTF-8バイト列がISO-8859-1として誤解釈された文字列（例: "ã\u0083..."）をUTF-8として復元する。
     * 正当なUTF-8バイト列でない場合は元の文字列をそのまま返す。
     */
    fun fixLatin1Mojibake(text: String?): String? {
        if (text.isNullOrEmpty()) {
            return text
        }
        var hasNonAsciiLatin1 = false
        for (i in 0 until text.length) {
            val c = text[i]
            if (c.code > 0xFF) {
                return text
            }
            if (c.code >= 0x80) {
                hasNonAsciiLatin1 = true
            }
        }
        if (!hasNonAsciiLatin1) {
            return text
        }
        val bytes = text.toByteArray(StandardCharsets.ISO_8859_1)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            text
        }
    }

    fun decodeHeader(text: String?): String {
        if (text.isNullOrBlank()) {
            return "(題名なし)"
        }
        val preDecoded = if (text.contains("=?")) decodeRfc2047Adjacent(text) else text
        var decoded: String?
        try {
            decoded = MimeUtility.decodeText(preDecoded)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in decodeHeader: {}", suppressed.toString())
            decoded = preDecoded
        }
        if (decoded == null || !decoded.contains("=?")) {
            return decoded ?: ""
        }
        return try {
            val matcher = RFC2047_ENCODED_WORD.matcher(decoded)
            val sb = StringBuilder()
            while (matcher.find()) {
                val word = matcher.group(0)
                try {
                    val replacement = MimeUtility.decodeWord(word)
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement))
                } catch (e: Exception) {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(word))
                }
            }
            matcher.appendTail(sb)
            sb.toString()
        } catch (e: Exception) {
            decoded
        }
    }

    /**
     * 隣接する同じ charset の RFC 2047 encoded-word（マルチバイト文字の境界分断を含む）を
     * バイト列として結合してからデコードする。
     */
    private fun decodeRfc2047Adjacent(text: String): String {
        val matcher = RFC2047_ENCODED_WORD.matcher(text)
        if (!matcher.find()) return text

        val result = StringBuilder()
        var lastEnd = 0
        var pendingCharset: String? = null
        val pendingBytes = java.io.ByteArrayOutputStream()

        fun flushPending() {
            val csName = pendingCharset ?: return
            if (pendingBytes.size() > 0) {
                val charset = try {
                    java.nio.charset.Charset.forName(MimeUtility.javaCharset(csName))
                } catch (_: Exception) {
                    Charsets.UTF_8
                }
                result.append(String(pendingBytes.toByteArray(), charset))
                pendingBytes.reset()
            }
            pendingCharset = null
        }

        do {
            val start = matcher.start()
            val end = matcher.end()
            val between = text.substring(lastEnd, start)
            val charsetName = matcher.group(1)
            val encoding = matcher.group(2)
            val payload = matcher.group(3)

            val chunkBytes = decodeEncodedWordBytes(encoding, payload)
            if (chunkBytes == null) {
                flushPending()
                result.append(between)
                result.append(matcher.group(0))
            } else if (pendingCharset != null &&
                pendingCharset.equals(charsetName, ignoreCase = true) &&
                between.isBlank()
            ) {
                pendingBytes.write(chunkBytes)
            } else {
                flushPending()
                result.append(between)
                pendingCharset = charsetName
                pendingBytes.write(chunkBytes)
            }
            lastEnd = end
        } while (matcher.find())

        flushPending()
        result.append(text.substring(lastEnd))
        return result.toString()
    }

    private fun decodeEncodedWordBytes(encoding: String, payload: String): ByteArray? {
        return try {
            if (encoding.equals("B", ignoreCase = true)) {
                java.util.Base64.getMimeDecoder().decode(payload)
            } else {
                val out = java.io.ByteArrayOutputStream(payload.length)
                var i = 0
                while (i < payload.length) {
                    val c = payload[i]
                    if (c == '_') {
                        out.write(' '.code)
                        i++
                    } else if (c == '=' && i + 2 < payload.length) {
                        val hi = Character.digit(payload[i + 1], 16)
                        val lo = Character.digit(payload[i + 2], 16)
                        if (hi >= 0 && lo >= 0) {
                            out.write((hi shl 4) or lo)
                            i += 3
                        } else {
                            out.write(c.code)
                            i++
                        }
                    } else {
                        out.write(c.code)
                        i++
                    }
                }
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeOptionalAddresses(addresses: Array<Address>?): String? {
        if (addresses.isNullOrEmpty()) {
            return null
        }
        return decodeAddresses(addresses)
    }

    private fun extractRawPersonal(addr: InternetAddress): String? {
        val raw = addr.toString()
        if (raw.contains("=?")) {
            val ltIdx = raw.lastIndexOf('<')
            if (ltIdx > 0) {
                val part = raw.substring(0, ltIdx).trim()
                if (part.isNotEmpty()) {
                    return part.removeSurrounding("\"")
                }
            }
        }
        return addr.personal
    }

    fun decodeAddresses(addresses: Array<Address>?): String {
        if (addresses.isNullOrEmpty()) {
            return "(不明)"
        }
        val sj = StringJoiner(", ")
        for (addr in addresses) {
            if (addr is InternetAddress) {
                val personal = extractRawPersonal(addr)
                if (!personal.isNullOrBlank()) {
                    sj.add("${decodeHeader(personal)} <${addr.address}>")
                } else {
                    sj.add(addr.address)
                }
            } else {
                sj.add(addr.toString())
            }
        }
        return sj.toString()
    }

    fun decodeAddressesForSummary(addresses: Array<Address>?): String {
        if (addresses.isNullOrEmpty()) {
            return "(不明)"
        }
        val sj = StringJoiner(", ")
        for (addr in addresses) {
            if (addr is InternetAddress) {
                val personal = extractRawPersonal(addr)
                if (!personal.isNullOrBlank()) {
                    var decoded = decodeHeader(personal).trim()
                    if (decoded.length >= 2 &&
                        ((decoded.startsWith("\"") && decoded.endsWith("\"")) ||
                            (decoded.startsWith("'") && decoded.endsWith("'")))
                    ) {
                        decoded = decoded.substring(1, decoded.length - 1).trim()
                    }
                    if (decoded.isNotBlank()) {
                        sj.add(decoded)
                        continue
                    }
                }
                val email = addr.address
                if (!email.isNullOrBlank()) {
                    sj.add(email.trim())
                } else {
                    sj.add(addr.toString())
                }
            } else {
                sj.add(addr.toString())
            }
        }
        return sj.toString()
    }

    fun formatDate(date: Date?): String {
        if (date == null) return "-"
        return date.toInstant()
            .atZone(JST_ZONE)
            .format(DATE_FORMATTER)
    }

    fun getHeaderSafe(msg: Message, headerName: String): Array<String>? {
        return try {
            msg.getHeader(headerName)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getHeaderSafe: {}", suppressed.toString())
            null
        }
    }

    fun getSubjectSafe(msg: Message): String? {
        val raw = getHeaderSafe(msg, "Subject")?.firstOrNull()
        if (raw != null) {
            return MimeUtility.unfold(raw)
        }
        return try {
            msg.subject
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getSubjectSafe: {}", suppressed.toString())
            "(取得失敗)"
        }
    }

    fun getFromSafe(msg: Message): Array<Address>? {
        val primary = try {
            msg.from
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getFromSafe: {}", suppressed.toString())
            null
        }
        val rawFrom = getHeaderSafe(msg, "From")?.firstOrNull()
        if (!primary.isNullOrEmpty() && !isBrokenPrimaryFrom(primary, rawFrom)) {
            return primary
        }
        if (!rawFrom.isNullOrBlank()) {
            return parseAddressesFallback(rawFrom)
        }
        return primary
    }

    private fun isBrokenPrimaryFrom(primary: Array<Address>, rawFrom: String?): Boolean {
        val first = primary.firstOrNull() as? InternetAddress ?: return false
        val addr = first.address?.trim() ?: ""
        if (addr.isEmpty() || !addr.contains("@") || addr.contains("<") || addr.contains(">")) {
            return true
        }
        if (!rawFrom.isNullOrBlank() && first.personal.isNullOrBlank()) {
            val ltIdx = rawFrom.indexOf('<')
            if (ltIdx > 0 && rawFrom.substring(0, ltIdx).trim().isNotEmpty()) {
                return true
            }
        }
        return false
    }

    /**
     * 標準の InternetAddress パースが失敗するヘッダー（表示名にクォートなしの '@' が含まれる場合等）を救済するフォールバックパーサー
     */
    fun parseAddressesFallback(rawHeader: String?): Array<Address>? {
        val unfolded = rawHeader?.replace(Regex("\\r?\\n[ \\t]+"), " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        val angleMatch = Regex("^([\\s\\S]*?)<([^<>]+)>\\s*$").find(unfolded)
        if (angleMatch != null && !unfolded.contains(",")) {
            val email = angleMatch.groupValues[2].trim()
            val rawPersonal = angleMatch.groupValues[1].trim()
                .removeSurrounding("\"")
                .trim()
            val addr = InternetAddress().apply {
                address = email
                if (rawPersonal.isNotEmpty()) {
                    setPersonal(decodeHeader(rawPersonal), StandardCharsets.UTF_8.name())
                }
            }
            return arrayOf(addr)
        }

        try {
            val parsed = InternetAddress.parseHeader(unfolded, false)
            if (!parsed.isNullOrEmpty()) {
                return parsed.map { it as Address }.toTypedArray()
            }
        } catch (suppressed: Exception) {
            log.debug("Fallback parseHeader failed for [{}]: {}", unfolded, suppressed.message)
        }

        return arrayOf(InternetAddress().apply { address = unfolded })
    }

    fun getToSafe(msg: Message): Array<Address>? {
        return try {
            msg.getRecipients(Message.RecipientType.TO)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getToSafe: {}", suppressed.toString())
            null
        }
    }

    fun getCcSafe(msg: Message): Array<Address>? {
        return try {
            msg.getRecipients(Message.RecipientType.CC)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getCcSafe: {}", suppressed.toString())
            null
        }
    }

    fun getBccSafe(msg: Message): Array<Address>? {
        return try {
            msg.getRecipients(Message.RecipientType.BCC)
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getBccSafe: {}", suppressed.toString())
            null
        }
    }

    fun getReplyToSafe(msg: Message): Array<Address>? {
        return try {
            val raw = msg.getHeader("Reply-To")
            if (raw.isNullOrEmpty()) {
                return null
            }
            msg.replyTo
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getReplyToSafe: {}", suppressed.toString())
            null
        }
    }

    fun getDateSafe(msg: Message): Date? {
        return try {
            msg.sentDate ?: msg.receivedDate
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getDateSafe: {}", suppressed.toString())
            null
        }
    }

    fun getInternalDateSafe(msg: Message): Date? {
        return try {
            msg.receivedDate
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getInternalDateSafe: {}", suppressed.toString())
            null
        }
    }
}
