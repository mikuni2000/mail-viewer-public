package com.example.mailapp.service

import com.example.mailapp.dto.AttachmentDto
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.internet.ContentType
import jakarta.mail.internet.InternetHeaders
import jakarta.mail.internet.MimeUtility
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * MIME パートを再帰的に走査し、テキスト本文・HTML本文・添付ファイル・インライン画像を抽出する。
 */
internal class MimeBodyExtractor {
    val textBody = StringBuilder()
    val htmlBody = StringBuilder()
    val attachments = mutableListOf<AttachmentDto>()
    val inlineImages = HashMap<String, String>()
    private var attachmentIndex = 0

    fun toExtractedBody(): ImapMessageParser.ExtractedBody =
        ImapMessageParser.ExtractedBody(
            textBody.toString(),
            htmlBody.toString(),
            attachments,
            inlineImages
        )

    private fun addAttachment(part: Part, rawFileName: String?) {
        val decodedName = MimeHeaderDecoder.decodeAttachmentFileName(rawFileName, attachmentIndex)
        val size = MimeAttachmentInspector.estimateAttachmentSize(part)
        val contentType = MimeAttachmentInspector.cleanContentType(part)
        attachments.add(AttachmentDto(attachmentIndex, decodedName, size, contentType))
    }

    @Throws(MessagingException::class, IOException::class)
    fun extract(part: Part) {
        val disposition = part.disposition
        val fileName = part.fileName
        val cids = part.getHeader("Content-ID")
        val contentId = if (!cids.isNullOrEmpty() && !cids[0].isNullOrBlank()) cids[0].trim() else null

        val isIndexed = MimeAttachmentInspector.isIndexedAttachment(part)

        // 本文パート (text/plain, text/html) や multipart/* にも Content-ID が付く配信システムがあるため、image/* のみインライン画像として扱う
        if (part.isMimeType("image/*") &&
            (contentId != null || Part.INLINE.equals(disposition, ignoreCase = true))
        ) {
            val dataUri = readPartAsDataUri(part)
            if (dataUri != null) {
                if (contentId != null) {
                    inlineImages[contentId] = dataUri
                    if (contentId.startsWith("<") && contentId.endsWith(">")) {
                        inlineImages[contentId.substring(1, contentId.length - 1).trim()] = dataUri
                    }
                }
                if (!fileName.isNullOrBlank()) {
                    inlineImages[MimeHeaderDecoder.decodeAttachmentFileName(fileName, attachmentIndex)] = dataUri
                    inlineImages[fileName] = dataUri
                }
            }
            if (!Part.ATTACHMENT.equals(disposition, ignoreCase = true)) {
                // 本文に埋め込めた画像は一覧に出さないが、取得側と番号がずれないよう番号は消費する
                if (isIndexed) {
                    if (dataUri == null) {
                        addAttachment(part, fileName)
                    }
                    attachmentIndex++
                }
                return
            }
        }

        if (isIndexed) {
            addAttachment(part, fileName)
            attachmentIndex++
            return
        }

        if (part.isMimeType("text/plain")) {
            val text = readContentAsString(part)
            if (text != null) {
                textBody.append(text)
            }
        } else if (part.isMimeType("text/html")) {
            val html = readContentAsString(part)
            if (html != null) {
                htmlBody.append(html)
            }
        } else if (part.isMimeType("multipart/*")) {
            val mp = part.content as Multipart
            for (i in 0 until mp.count) {
                extract(mp.getBodyPart(i))
            }
        } else if (part.isMimeType("message/delivery-status")) {
            appendDeliveryStatus(part)
        } else if (part.isMimeType("text/rfc822-headers")) {
            appendRfc822Headers(part)
        } else if (part.isMimeType("message/rfc822")) {
            val inner = part.content as? Part
            if (inner != null) {
                appendEmbeddedMessageSummary(inner)
                extract(inner)
            }
        }
    }

    private fun appendDeliveryStatus(part: Part) {
        val raw = readRawTextFromStream(part) ?: return
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        if (textBody.isNotEmpty() && !textBody.endsWith("\n")) {
            textBody.append("\n")
        }
        textBody.append("\n--- 配信ステータス ---\n").append(trimmed).append("\n")
    }

    private fun appendRfc822Headers(part: Part) {
        try {
            part.inputStream.use { input ->
                val headers = InternetHeaders(input)
                val lines = mutableListOf<String>()
                val targetKeys = listOf("Date", "From", "To", "Cc", "Subject")
                for (key in targetKeys) {
                    val values = headers.getHeader(key)
                    if (!values.isNullOrEmpty()) {
                        for (v in values) {
                            val decoded = MimeHeaderDecoder.decodeHeader(v).trim()
                            if (decoded.isNotEmpty()) {
                                lines.add("$key: $decoded")
                            }
                        }
                    }
                }
                if (lines.isNotEmpty()) {
                    if (textBody.isNotEmpty() && !textBody.endsWith("\n")) {
                        textBody.append("\n")
                    }
                    textBody.append("\n--- 元のメール情報 ---\n")
                    for (line in lines) {
                        textBody.append(line).append("\n")
                    }
                }
            }
        } catch (e: Exception) {
            log.debug("Failed to parse text/rfc822-headers: {}", e.message)
            val fallback = readRawTextFromStream(part)?.trim()
            if (!fallback.isNullOrEmpty()) {
                textBody.append("\n--- 元のメール情報 ---\n").append(fallback).append("\n")
            }
        }
    }

    private fun appendEmbeddedMessageSummary(inner: Part) {
        if (inner !is Message) return
        val lines = mutableListOf<String>()
        MimeHeaderDecoder.getHeaderSafe(inner, "Date")?.firstOrNull()?.let {
            lines.add("Date: ${MimeHeaderDecoder.decodeHeader(it).trim()}")
        }
        MimeHeaderDecoder.getFromSafe(inner)?.let { lines.add("From: ${MimeHeaderDecoder.decodeAddresses(it)}") }
        MimeHeaderDecoder.getToSafe(inner)?.let { lines.add("To: ${MimeHeaderDecoder.decodeAddresses(it)}") }
        MimeHeaderDecoder.getSubjectSafe(inner)?.takeIf { it.isNotBlank() }?.let { lines.add("Subject: $it") }
        if (lines.isNotEmpty()) {
            if (textBody.isNotEmpty() && !textBody.endsWith("\n")) {
                textBody.append("\n")
            }
            textBody.append("\n--- 元のメール ---\n")
            for (line in lines) {
                textBody.append(line).append("\n")
            }
        }
    }

    private fun readRawTextFromStream(part: Part): String? {
        return try {
            part.inputStream.use { input ->
                val bytes = input.readAllBytes()
                String(bytes, StandardCharsets.UTF_8)
            }
        } catch (e: Exception) {
            log.debug("Failed to read raw text from part stream: {}", e.message)
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(MimeBodyExtractor::class.java)
        private const val MAX_INLINE_IMAGE_BYTES = 5 * 1024 * 1024 // 5MB

        private fun readPartAsDataUri(part: Part): String? {
            try {
                if (part.size > MAX_INLINE_IMAGE_BYTES) {
                    log.info("Inline image skipped due to size limit: {} bytes > {} bytes", part.size, MAX_INLINE_IMAGE_BYTES)
                    return null
                }
                val rawType = part.contentType
                var mimeType = "image/png"
                if (rawType != null) {
                    val semi = rawType.indexOf(';')
                    mimeType = (if (semi != -1) rawType.substring(0, semi) else rawType).trim().lowercase()
                }
                val bytes: ByteArray
                part.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    val baos = ByteArrayOutputStream()
                    var totalRead = 0
                    var n: Int
                    while (input.read(buffer).also { n = it } != -1) {
                        totalRead += n
                        if (totalRead > MAX_INLINE_IMAGE_BYTES) {
                            log.info("Inline image stream exceeded {} bytes limit, aborting data URI encoding", MAX_INLINE_IMAGE_BYTES)
                            return null
                        }
                        baos.write(buffer, 0, n)
                    }
                    bytes = baos.toByteArray()
                }
                if (bytes.isNotEmpty()) {
                    val base64 = Base64.getEncoder().encodeToString(bytes)
                    return "data:$mimeType;base64,$base64"
                }
            } catch (e: Exception) {
                log.warn("Failed to read inline image: {}", e.message)
            }
            return null
        }

        private fun readContentAsString(part: Part): String? {
            try {
                val bytes = part.inputStream?.use { it.readAllBytes() }
                if (bytes != null) {
                    val declaredName = extractCharset(part.contentType)
                    return decodeBodyBytes(bytes, declaredName)
                }
                val content = part.content
                if (content is String) {
                    return content
                }
            } catch (e: Exception) {
                log.warn("Failed to read part content: {}", e.message)
            }
            return ""
        }

        private fun decodeBodyBytes(bytes: ByteArray, declaredCharsetName: String): String {
            if (bytes.isEmpty()) return ""
            val normalized = MimeUtility.javaCharset(declaredCharsetName).trim()
            val isIso2022Jp = normalized.equals("ISO2022JP", ignoreCase = true) ||
                declaredCharsetName.equals("iso-2022-jp", ignoreCase = true)
            val hasEightBit = bytes.any { (it.toInt() and 0x80) != 0 }

            if (isIso2022Jp && !hasEightBit && bytes.none { it == 0x1B.toByte() }) {
                tryDecodeEscStrippedIso2022Jp(bytes)?.let { return it }
            }

            val primaryCharset = resolvePreferredCharset(normalized)
            if (primaryCharset != null && !(isIso2022Jp && hasEightBit)) {
                decodeStrictOrNull(bytes, primaryCharset)?.let { return it }
            }

            // 宣言 charset と実バイトが食い違っている場合（例: iso-2022-jp 宣言で実体が Shift_JIS/UTF-8）のフォールバック
            val fallbacks = listOfNotNull(
                StandardCharsets.UTF_8,
                runCatching { java.nio.charset.Charset.forName("Windows-31J") }.getOrNull(),
                runCatching { java.nio.charset.Charset.forName("EUC-JP") }.getOrNull()
            )
            for (fb in fallbacks) {
                if (fb == primaryCharset) continue
                decodeStrictOrNull(bytes, fb)?.let { return it }
            }

            val fallbackCs = primaryCharset ?: StandardCharsets.UTF_8
            return String(bytes, fallbackCs)
        }

        /**
         * エスケープ文字 (0x1B) が欠落した iso-2022-jp テキスト（例: $BF|K\...(J）を復元してデコードする。
         */
        private fun tryDecodeEscStrippedIso2022Jp(bytes: ByteArray): String? {
            val ascii = String(bytes, StandardCharsets.ISO_8859_1)
            val regex = Regex("""(\$[B@])([\x21-\x7E]+?)(\([BJ]|(?=\r?\n|$))""")
            var replaced = false
            val restored = regex.replace(ascii) { m ->
                val jisIn = m.groupValues[1]
                val payload = m.groupValues[2]
                val jisOut = m.groupValues[3]
                if (payload.length % 2 != 0) {
                    return@replace m.value
                }
                replaced = true
                val endEsc = if (jisOut.isNotEmpty()) "\u001b$jisOut" else "\u001b(B"
                "\u001b$jisIn$payload$endEsc"
            }
            if (!replaced) return null

            val cs = resolvePreferredCharset("ISO2022JP") ?: return null
            val decoded = decodeStrictOrNull(restored.toByteArray(StandardCharsets.ISO_8859_1), cs) ?: return null
            val hasJapanese = decoded.any { ch ->
                val code = ch.code
                code in 0x3000..0x30FF || // 記号・ひらがな・カタカナ
                    code in 0x3200..0x33FF || // 囲み文字（㈱など）・組文字
                    code in 0x4E00..0x9FFF || // CJK統合漢字
                    code in 0xFF01..0xFF60 // 全角英数・記号
            }
            return if (hasJapanese) decoded else null
        }

        private fun resolvePreferredCharset(name: String): java.nio.charset.Charset? {
            return try {
                when {
                    name.equals("Shift_JIS", ignoreCase = true) || name.equals("SJIS", ignoreCase = true) ->
                        java.nio.charset.Charset.forName("Windows-31J")
                    name.equals("ISO2022JP", ignoreCase = true) || name.equals("ISO-2022-JP", ignoreCase = true) ->
                        runCatching { java.nio.charset.Charset.forName("x-windows-iso2022jp") }.getOrNull()
                            ?: java.nio.charset.Charset.forName("ISO2022JP")
                    else ->
                        java.nio.charset.Charset.forName(name)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun decodeStrictOrNull(bytes: ByteArray, cs: java.nio.charset.Charset): String? {
            return try {
                val decoder = cs.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                null
            } catch (_: Exception) {
                null
            }
        }

        private fun extractCharset(contentType: String?): String {
            if (contentType != null) {
                try {
                    val ct = ContentType(contentType)
                    val c = ct.getParameter("charset")
                    if (!c.isNullOrBlank()) {
                        return c
                    }
                } catch (suppressed: Exception) {
                    log.debug("Ignored non-fatal exception in extractCharset: {}", suppressed.toString())
                }
            }
            return "UTF-8"
        }
    }
}
