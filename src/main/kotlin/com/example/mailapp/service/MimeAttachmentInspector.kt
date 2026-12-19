package com.example.mailapp.service

import jakarta.mail.Message
import jakarta.mail.Multipart
import jakarta.mail.Part
import jakarta.mail.internet.MimePart
import org.eclipse.angus.mail.imap.IMAPMessage
import org.eclipse.angus.mail.imap.protocol.BODYSTRUCTURE
import org.slf4j.LoggerFactory
import java.lang.reflect.Field
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.max

/**
 * 添付ファイルの高速判定、パート検索、サイズ推定、Content-Type 正規化、BIMI ロゴ抽出を担当する。
 */
internal object MimeAttachmentInspector {
    private val log = LoggerFactory.getLogger(MimeAttachmentInspector::class.java)

    private val SIZE_PARAM_PATTERN = Pattern.compile("(?:^|;)\\s*size\\s*=\\s*\"?(\\d+)\"?", Pattern.CASE_INSENSITIVE)

    private val BS_FIELD: Field? = try {
        IMAPMessage::class.java.getDeclaredField("bs").apply { isAccessible = true }
    } catch (e: Exception) {
        log.warn("Failed to access IMAPMessage.bs: {}", e.message)
        null
    }

    fun findAttachmentPart(part: Part, targetIndex: Int, counter: IntArray): Part? {
        val disposition = part.disposition
        val fileName = part.fileName
        val cids = part.getHeader("Content-ID")
        val contentId = if (!cids.isNullOrEmpty() && !cids[0].isNullOrBlank()) cids[0].trim() else null

        if (contentId != null || (part.isMimeType("image/*") && Part.INLINE.equals(disposition, ignoreCase = true))) {
            if (!Part.ATTACHMENT.equals(disposition, ignoreCase = true)) {
                return null
            }
        }

        if (Part.ATTACHMENT.equals(disposition, ignoreCase = true) ||
            (!fileName.isNullOrBlank() && !part.isMimeType("text/*"))
        ) {
            if (counter[0] == targetIndex) {
                return part
            }
            counter[0]++
            return null
        }

        if (part.isMimeType("text/plain") || part.isMimeType("text/html")) {
            return null
        } else if (part.isMimeType("multipart/*")) {
            val mp = part.content as Multipart
            for (i in 0 until mp.count) {
                val found = findAttachmentPart(mp.getBodyPart(i), targetIndex, counter)
                if (found != null) {
                    return found
                }
            }
        } else if (part.isMimeType("message/rfc822")) {
            return findAttachmentPart(part.content as Part, targetIndex, counter)
        } else {
            if (!fileName.isNullOrBlank()) {
                if (counter[0] == targetIndex) {
                    return part
                }
                counter[0]++
            }
        }
        return null
    }

    fun checkHasAttachmentFast(msg: Message?): Boolean {
        if (msg == null) return false

        if (BS_FIELD != null && msg is IMAPMessage) {
            try {
                val bsObj = BS_FIELD.get(msg)
                if (bsObj is BODYSTRUCTURE) {
                    return checkBodyStructureForAttachment(bsObj)
                }
            } catch (e: Exception) {
                log.debug("Failed to read BODYSTRUCTURE from IMAPMessage: {}", e.message)
            }
        }

        try {
            val disps = MimeHeaderDecoder.getHeaderSafe(msg, "Content-Disposition")
            if (disps != null) {
                for (disp in disps) {
                    val dispLower = disp.lowercase(Locale.ROOT)
                    if (dispLower.contains("attachment") || dispLower.contains("filename=")) {
                        return true
                    }
                }
            }

            val contentType = msg.contentType
            if (contentType != null) {
                val ctLower = contentType.lowercase(Locale.ROOT)
                if (ctLower.contains("multipart/mixed")) {
                    return true
                }
                if (ctLower.contains("name=") || ctLower.contains("filename=")) {
                    return true
                }
            }

            if (!msg.isMimeType("text/*") && !msg.isMimeType("multipart/*")) {
                return true
            }
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in checkHasAttachmentFast: {}", suppressed.toString())
        }
        return false
    }

    fun checkBodyStructureForAttachment(bs: BODYSTRUCTURE?): Boolean {
        if (bs == null) return false

        if (!bs.bodies.isNullOrEmpty()) {
            for (child in bs.bodies) {
                if (checkBodyStructureForAttachment(child)) {
                    return true
                }
            }
            return false
        }

        val disp = bs.disposition?.lowercase(Locale.ROOT) ?: ""
        if ("attachment".equals(disp, ignoreCase = true)) {
            return true
        }

        var filename: String? = null
        if (bs.dParams != null) {
            filename = bs.dParams["filename"]
        }
        if (filename.isNullOrBlank() && bs.cParams != null) {
            filename = bs.cParams["name"]
        }

        val hasCid = !bs.id.isNullOrBlank()
        val isInline = "inline".equals(disp, ignoreCase = true) || hasCid

        if (!filename.isNullOrBlank()) {
            if (!isInline) {
                return true
            }
            val type = bs.type?.lowercase(Locale.ROOT) ?: ""
            if (!"text".equals(type, ignoreCase = true) && !"image".equals(type, ignoreCase = true)) {
                return true
            }
        }

        val type = bs.type?.lowercase(Locale.ROOT) ?: ""
        if (!"text".equals(type, ignoreCase = true) && !"multipart".equals(type, ignoreCase = true)) {
            if (!filename.isNullOrBlank() && !isInline) {
                return true
            }
        }

        return false
    }

    fun extractBimiLogo(msg: Message): String? {
        try {
            val bimiIndicators = MimeHeaderDecoder.getHeaderSafe(msg, "BIMI-Indicator")
            if (!bimiIndicators.isNullOrEmpty()) {
                val logo = parseBimiIndicator(bimiIndicators[0])
                if (logo != null) return logo
            }

            val xBimiIndicators = MimeHeaderDecoder.getHeaderSafe(msg, "X-BIMI-Indicator")
            if (!xBimiIndicators.isNullOrEmpty()) {
                val logo = parseBimiIndicator(xBimiIndicators[0])
                if (logo != null) return logo
            }
        } catch (e: Exception) {
            log.warn("Error parsing BIMI headers: {}", e.message)
        }
        return null
    }

    private fun parseBimiIndicator(valStr: String?): String? {
        if (valStr.isNullOrBlank()) return null
        val trimmed = valStr.trim()
        return if (trimmed.startsWith("<svg") || trimmed.contains("<svg")) {
            "data:image/svg+xml;utf8,${URLEncoder.encode(trimmed, StandardCharsets.UTF_8)}"
        } else if (trimmed.startsWith("data:image/")) {
            trimmed
        } else {
            val clean = trimmed.replace(Regex("\\s+"), "")
            "data:image/svg+xml;base64,$clean"
        }
    }

    fun cleanContentType(part: Part): String {
        try {
            val rawType = part.contentType
            if (rawType != null) {
                val semi = rawType.indexOf(';')
                val clean = (if (semi != -1) rawType.substring(0, semi) else rawType).trim().lowercase()
                if (clean.isNotBlank()) {
                    return clean
                }
            }
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in cleanContentType: {}", suppressed.toString())
        }
        return "application/octet-stream"
    }

    fun estimateAttachmentSize(part: Part?): Long {
        if (part == null) {
            return -1
        }
        return try {
            val dispositionHeaders = part.getHeader("Content-Disposition")
            if (dispositionHeaders != null) {
                for (disp in dispositionHeaders) {
                    if (disp != null) {
                        val matcher = SIZE_PARAM_PATTERN.matcher(disp)
                        if (matcher.find()) {
                            try {
                                val s = matcher.group(1).toLong()
                                if (s >= 0) {
                                    return s
                                }
                            } catch (ignored: NumberFormatException) {
                            }
                        }
                    }
                }
            }

            val rawSize = part.size.toLong()
            if (rawSize <= 0) {
                return rawSize
            }

            var encoding: String? = null
            if (part is MimePart) {
                try {
                    encoding = part.encoding
                } catch (suppressed: Exception) {
                    log.debug("Ignored non-fatal exception in estimateAttachmentSize: {}", suppressed.toString())
                }
            }
            if (encoding == null) {
                val encHeaders = part.getHeader("Content-Transfer-Encoding")
                if (!encHeaders.isNullOrEmpty() && encHeaders[0] != null) {
                    encoding = encHeaders[0].trim()
                }
            }

            if (encoding != null && encoding.equals("base64", ignoreCase = true)) {
                val numLines = rawSize / 78
                val rem = rawSize % 78
                val remChars = if (rem >= 2) rem - 2 else rem
                val est = numLines * 57 + (remChars * 3) / 4
                return max(0L, est)
            }

            rawSize
        } catch (e: Exception) {
            log.debug("Failed to estimate attachment size: {}", e.message)
            try {
                part.size.toLong()
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in estimateAttachmentSize: {}", suppressed.toString())
                -1L
            }
        }
    }
}
