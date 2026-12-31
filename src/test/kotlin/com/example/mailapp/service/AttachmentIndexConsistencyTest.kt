package com.example.mailapp.service

import jakarta.activation.DataHandler
import jakarta.mail.Part
import jakarta.mail.Session
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.util.ByteArrayDataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.Properties

/** 添付一覧の番号で取得したパートが、一覧に表示したファイルと一致することを保証する。 */
internal class AttachmentIndexConsistencyTest {

    private val session = Session.getInstance(Properties())

    private fun part(
        fileName: String,
        type: String = "application/pdf",
        disposition: String = Part.ATTACHMENT,
        contentId: String? = null,
        size: Int = 10
    ) = MimeBodyPart().apply {
        dataHandler = DataHandler(ByteArrayDataSource(ByteArray(size), type))
        this.fileName = fileName
        this.disposition = disposition
        contentId?.let { contentID = it }
    }

    private fun message(multipart: MimeMultipart): MimeMessage {
        val source = MimeMessage(session).apply {
            setContent(multipart)
            saveChanges()
        }
        val out = ByteArrayOutputStream()
        source.writeTo(out)
        return MimeMessage(session, out.toByteArray().inputStream())
    }

    private fun assertListedFilesAreDownloadable(message: MimeMessage, vararg expected: String) {
        val attachments = ImapMessageParser.extractBody(message).attachments
        assertEquals(expected.toList(), attachments.map { it.fileName })
        assertEquals(
            expected.toList(),
            attachments.map { ImapMessageParser.findAttachmentPart(message, it.index, intArrayOf(0))?.fileName }
        )
    }

    @Test
    fun `Content-ID付きのインラインPDFがあっても番号がずれない`() {
        assertListedFilesAreDownloadable(
            message(MimeMultipart(part("a.pdf", disposition = Part.INLINE, contentId = "<a@example.com>"), part("b.pdf"))),
            "a.pdf", "b.pdf"
        )
    }

    @Test
    fun `上限超過で一覧に出るインライン画像があっても番号がずれない`() {
        val big = part("big.png", "image/png", Part.INLINE, "<big@example.com>", 6 * 1024 * 1024)
        assertListedFilesAreDownloadable(message(MimeMultipart(big, part("b.pdf"))), "big.png", "b.pdf")
    }

    @Test
    fun `本文に埋め込んだインライン画像は一覧に出さず後続の番号もずれない`() {
        val logo = part("logo.png", "image/png", Part.INLINE, "<logo@example.com>")
        assertListedFilesAreDownloadable(message(MimeMultipart(logo, part("b.pdf"))), "b.pdf")
    }

    @Test
    fun `上限超過の添付画像が一覧に二重に出ない`() {
        val photo = part("photo.png", "image/png", Part.ATTACHMENT, "<photo@example.com>", 6 * 1024 * 1024)
        assertListedFilesAreDownloadable(message(MimeMultipart(photo, part("b.pdf"))), "photo.png", "b.pdf")
    }

    @Test
    fun `Content-ID付きmultipart配下の添付も取得できる`() {
        val nested = MimeBodyPart().apply {
            setContent(MimeMultipart(part("a.pdf")))
            contentID = "<nested@example.com>"
        }
        assertListedFilesAreDownloadable(message(MimeMultipart(nested, part("b.pdf"))), "a.pdf", "b.pdf")
    }

    @Test
    fun `ファイル名付きのtext系パートが混在しても番号がずれない`() {
        val inline = Part.INLINE
        assertListedFilesAreDownloadable(
            message(
                MimeMultipart(
                    part("body.txt", "text/plain", inline),
                    part("headers.txt", "text/rfc822-headers", inline),
                    part("data.csv", "text/csv", inline),
                    part("b.pdf")
                )
            ),
            "data.csv", "b.pdf"
        )
    }

    @Test
    fun `存在しない番号ではnullを返す`() {
        assertNull(ImapMessageParser.findAttachmentPart(message(MimeMultipart(part("a.pdf"))), 1, intArrayOf(0)))
    }
}
