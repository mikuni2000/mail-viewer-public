package com.example.mailapp.service

import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.ParameterList
import org.eclipse.angus.mail.imap.protocol.BODYSTRUCTURE
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.objenesis.ObjenesisStd
import kotlin.math.abs

internal class AttachmentDetectionTest {

    private val objenesis = ObjenesisStd()
    private lateinit var service: ImapMailService

    @BeforeEach
    fun setUp() {
        service = ImapMailService(null, null, null, null)
    }

    private fun createPart(
        type: String,
        subtype: String,
        disposition: String?,
        filename: String?,
        contentId: String?
    ): BODYSTRUCTURE {
        val bs = objenesis.newInstance(BODYSTRUCTURE::class.java)
        bs.type = type
        bs.subtype = subtype
        bs.disposition = disposition
        bs.id = contentId
        if (filename != null) {
            val dParams = ParameterList()
            dParams.set("filename", filename)
            bs.dParams = dParams
        }
        return bs
    }

    @Test
    @DisplayName("null BODYSTRUCTURE は添付なし判定")
    fun testNullBodyStructure() {
        assertFalse(service.checkBodyStructureForAttachment(null))
    }

    @Test
    @DisplayName("単なるテキストメールとHTMLメール (alternative) は添付なし")
    fun testTextAndHtmlMail() {
        val root = objenesis.newInstance(BODYSTRUCTURE::class.java)
        root.type = "multipart"
        root.subtype = "alternative"

        val textPart = createPart("text", "plain", null, null, null)
        val htmlPart = createPart("text", "html", null, null, null)
        root.bodies = arrayOf(textPart, htmlPart)

        assertFalse(service.checkBodyStructureForAttachment(root))
    }

    @Test
    @DisplayName("署名のインライン画像 (cidあり, inline) は添付なしと判定")
    fun testInlineImageOnly() {
        val root = objenesis.newInstance(BODYSTRUCTURE::class.java)
        root.type = "multipart"
        root.subtype = "related"

        val htmlPart = createPart("text", "html", null, null, null)
        val imagePart = createPart("image", "png", "inline", "logo.png", "<logo@company>")
        root.bodies = arrayOf(htmlPart, imagePart)

        assertFalse(service.checkBodyStructureForAttachment(root))
    }

    @Test
    @DisplayName("PDFが添付されている場合 (attachment指定) は添付ありと判定")
    fun testPdfAttachment() {
        val root = objenesis.newInstance(BODYSTRUCTURE::class.java)
        root.type = "multipart"
        root.subtype = "mixed"

        val textPart = createPart("text", "plain", null, null, null)
        val pdfPart = createPart("application", "pdf", "attachment", "見積書.pdf", null)
        root.bodies = arrayOf(textPart, pdfPart)

        assertTrue(service.checkBodyStructureForAttachment(root))
    }

    @Test
    @DisplayName("dispositionが未指定でもPDFファイル名がある場合は添付ありと判定")
    fun testPdfWithoutExplicitDisposition() {
        val root = objenesis.newInstance(BODYSTRUCTURE::class.java)
        root.type = "multipart"
        root.subtype = "mixed"

        val textPart = createPart("text", "plain", null, null, null)
        val pdfPart = createPart("application", "pdf", null, "document.pdf", null)
        root.bodies = arrayOf(textPart, pdfPart)

        assertTrue(service.checkBodyStructureForAttachment(root))
    }

    @Test
    @DisplayName("入れ子のマルチパート (mixed > alternative + attachment) でも添付ありと判定")
    fun testNestedMultipart() {
        val root = objenesis.newInstance(BODYSTRUCTURE::class.java)
        root.type = "multipart"
        root.subtype = "mixed"

        val alt = objenesis.newInstance(BODYSTRUCTURE::class.java)
        alt.type = "multipart"
        alt.subtype = "alternative"
        alt.bodies = arrayOf(
            createPart("text", "plain", null, null, null),
            createPart("text", "html", null, null, null)
        )

        val zipPart = createPart("application", "zip", "attachment", "archive.zip", null)
        root.bodies = arrayOf(alt, zipPart)

        assertTrue(service.checkBodyStructureForAttachment(root))
    }

    @Test
    @DisplayName("Content-Disposition の size パラメータがある場合はその値を採用する")
    fun testEstimateAttachmentSizeWithSizeParam() {
        val part = MimeBodyPart()
        part.setHeader("Content-Disposition", "attachment; filename=\"report.pdf\"; size=54321")
        part.setHeader("Content-Transfer-Encoding", "base64")
        part.setText("dummy")

        assertEquals(54321L, ImapMailService.estimateAttachmentSize(part))
    }

    @Test
    @DisplayName("Base64 エンコード時は MIME 転送サイズ (78バイト/行) から実バイナリサイズへ逆算する")
    fun testEstimateAttachmentSizeBase64() {
        val part = object : MimeBodyPart() {
            override fun getSize(): Int {
                // 100,000 バイトの実バイナリを MIME Base64 (76文字 + CRLF 2バイト = 78バイト/行) でエンコードした時のサイズ
                return 136846
            }
        }
        part.setHeader("Content-Transfer-Encoding", "base64")

        val estimated = ImapMailService.estimateAttachmentSize(part)
        // 実サイズ 100,000 に対してわずか 2 バイトの差 (パディング分)
        assertTrue(abs(estimated - 100000L) <= 2, "推定値 $estimated が 100,000 とほぼ一致すること")
    }

    @Test
    @DisplayName("Base64 以外の unencoded なパートはそのままのサイズを返す")
    fun testEstimateAttachmentSizeUnencoded() {
        val part = object : MimeBodyPart() {
            override fun getSize(): Int = 25000
        }
        part.setHeader("Content-Transfer-Encoding", "8bit")

        assertEquals(25000L, ImapMailService.estimateAttachmentSize(part))
    }
}
