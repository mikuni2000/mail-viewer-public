package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SendMailRequest
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Flags
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import jakarta.mail.internet.MimeUtility
import org.eclipse.angus.mail.imap.AppendUID
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockMultipartFile
import java.nio.charset.StandardCharsets
import java.util.Properties

internal class SmtpMailServiceTest {

    private fun createProps(): ImapProperties {
        return ImapProperties().apply {
            host = "imap.example.com"
            port = 993
            isSslEnable = true
            smtpHost = "smtp.example.com"
            smtpPort = 465
        }
    }

    private fun createService(props: ImapProperties) =
        SmtpMailService(props, ImapFolderSupport(props), ImapConnectionFactory(props))

    @Test
    @DisplayName("SMTPS (465 SSL) のみ許可し、非SSLポートは拒否する")
    fun validateSmtpSettingsRejectsNon465Port() {
        val service = createService(createProps())
        service.validateSmtpSettings("smtp.example.com", 465)

        assertThrows(IllegalArgumentException::class.java) {
            service.validateSmtpSettings("smtp.example.com", 587)
        }
        assertThrows(IllegalArgumentException::class.java) {
            service.validateSmtpSettings("smtp.example.com", 25)
        }
        assertThrows(IllegalStateException::class.java) {
            service.validateSmtpSettings("", 465)
        }
    }

    @Test
    @DisplayName("SMTPS セッションが SSL 有効・STARTTLS 無効で構成される")
    fun createSmtpsSessionForcesSsl() {
        val service = createService(createProps())
        val session = service.createSmtpsSession("smtp.example.com", 465)
        val p = session.properties
        assertEquals("smtps", p.getProperty("mail.transport.protocol"))
        assertEquals("true", p.getProperty("mail.smtps.ssl.enable"))
        assertEquals("false", p.getProperty("mail.smtps.starttls.enable"))
        assertEquals("465", p.getProperty("mail.smtps.port"))
    }

    @Test
    @DisplayName("テキストメールの MimeMessage が正しく構築される（In-Reply-To / References 含む）")
    fun buildPlainTextMimeMessage() {
        val props = createProps()
        val service = createService(props)
        val session = Session.getInstance(Properties())
        val req = SendMailRequest(
            to = listOf("alice@example.org"),
            cc = listOf("Bob <bob@example.org>"),
            bcc = listOf("carol@example.org"),
            subject = "テスト件名",
            textBody = "こんにちは",
            inReplyTo = "<orig-1@example.com>",
            references = "<root@example.com> <orig-1@example.com>",
            fromName = "送信者太郎"
        )

        val msg = service.buildMimeMessage(session, props.getServer(null), "sender@example.com", req, emptyList(), isDraft = false)
        assertNotNull(msg.messageID)
        assertEquals("テスト件名", msg.subject)
        assertEquals(1, msg.getRecipients(Message.RecipientType.TO).size)
        assertEquals(1, msg.getRecipients(Message.RecipientType.CC).size)
        assertEquals(1, msg.getRecipients(Message.RecipientType.BCC).size)
        assertEquals("<orig-1@example.com>", msg.getHeader("In-Reply-To")[0])
        assertEquals("<root@example.com> <orig-1@example.com>", msg.getHeader("References")[0])
        assertTrue(msg.from[0].toString().contains("sender@example.com"))
    }

    @Test
    @DisplayName("HTML本文と添付ファイルを含む場合に multipart/mixed + alternative で構築され、script が除去される")
    fun buildHtmlAndAttachmentMimeMessage() {
        val props = createProps()
        val service = createService(props)
        val session = Session.getInstance(Properties())
        val req = SendMailRequest(
            to = listOf("alice@example.org"),
            subject = "HTML+添付",
            htmlBody = "<p>Hello</p><script>alert(1)</script>"
        )
        val file = MockMultipartFile(
            "files",
            "../../evil/report.txt",
            "text/plain",
            "sample".toByteArray(StandardCharsets.UTF_8)
        )

        val msg = service.buildMimeMessage(session, props.getServer(null), "sender@example.com", req, listOf(file), isDraft = false)
        assertTrue(msg.from[0].toString().contains("sender@example.com"))
        val mixed = msg.content as MimeMultipart
        assertEquals(2, mixed.count)
        val altPart = mixed.getBodyPart(0).content as MimeMultipart
        assertEquals(2, altPart.count)
        val htmlStr = altPart.getBodyPart(1).content as String
        assertTrue(htmlStr.contains("<p>Hello</p>"))
        assertFalse(htmlStr.contains("<script>"))
        val attachPart = mixed.getBodyPart(1)
        assertEquals("report.txt", attachPart.fileName)
    }

    @Test
    @DisplayName("ヘッダーインジェクション・不正アドレス・宛先空を拒否する")
    fun rejectsHeaderInjectionAndInvalidAddresses() {
        val props = createProps()
        val service = createService(props)
        val session = Session.getInstance(Properties())

        assertThrows(IllegalArgumentException::class.java) {
            service.buildMimeMessage(
                session, props.getServer(null), "sender@example.com",
                SendMailRequest(to = listOf("a@example.com"), subject = "bad\r\nBcc: x@y.com"),
                emptyList(), isDraft = false
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            service.buildMimeMessage(
                session, props.getServer(null), "sender@example.com",
                SendMailRequest(to = listOf("not-an-email"), subject = "ok"),
                emptyList(), isDraft = false
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            service.buildMimeMessage(
                session, props.getServer(null), "sender@example.com",
                SendMailRequest(to = emptyList(), subject = "no recipient"),
                emptyList(), isDraft = false
            )
        }
    }

    @Test
    @DisplayName("SMTP認証失敗時に MailAuthenticationException を送出する")
    fun sendMailThrowsMailAuthenticationExceptionOnAuthFailure() {
        val props = createProps()
        val service = object : SmtpMailService(props, ImapFolderSupport(props), ImapConnectionFactory(props)) {
            override fun dispatchTransport(
                session: Session,
                smtpHost: String,
                smtpPort: Int,
                username: String,
                password: String,
                mimeMessage: MimeMessage
            ) {
                throw MessagingException("auth failed", AuthenticationFailedException("535"))
            }
        }
        assertThrows(MailAuthenticationException::class.java) {
            service.sendMail(
                null,
                "sender@example.com",
                "wrong",
                SendMailRequest(to = listOf("to@example.com"), subject = "test", textBody = "body")
            )
        }
    }

    @Test
    @DisplayName("XOAUTH2 認証時は SASL XOAUTH2 プロパティが有効化される")
    fun createSmtpsSessionConfiguresXoauth2() {
        val service = createService(createProps())
        val session = service.createSmtpsSession("smtp.gmail.com", 465, "XOAUTH2")
        val p = session.properties
        assertEquals("true", p.getProperty("mail.smtps.sasl.enable"))
        assertEquals("XOAUTH2", p.getProperty("mail.smtps.sasl.mechanisms"))
        assertEquals("XOAUTH2", p.getProperty("mail.smtps.auth.mechanisms"))
        assertEquals("true", p.getProperty("mail.smtps.auth.plain.disable"))
        assertEquals("true", p.getProperty("mail.smtps.auth.login.disable"))
    }

    private class DraftFixture(props: ImapProperties, supportsUidPlus: Boolean = true, hasSentFolder: Boolean = true) {
        val folder: IMAPFolder = mock(IMAPFolder::class.java)
        val oldDraft: Message = mock(Message::class.java)
        val service: SmtpMailService

        init {
            val store = mock(IMAPStore::class.java)
            `when`(store.hasCapability("UIDPLUS")).thenReturn(supportsUidPlus)
            `when`(store.getFolder(anyString())).thenReturn(folder)
            `when`(folder.exists()).thenReturn(true)
            `when`(folder.isOpen).thenReturn(true)
            `when`(folder.getMessageByUID(10L)).thenReturn(oldDraft)
            val folderSupport = mock(ImapFolderSupport::class.java)
            `when`(folderSupport.listSortedFolders(store))
                .thenReturn(
                    listOfNotNull(
                        FolderDto("Drafts", "Drafts", true, FolderRole.DRAFTS),
                        FolderDto("Sent", "Sent", true, FolderRole.SENT).takeIf { hasSentFolder }
                    )
                )
            val connections = mock(ImapConnectionFactory::class.java) { inv ->
                if (inv.method.name == "withStore") {
                    inv.getArgument<ImapConnectionFactory.StoreCallback<*>>(3).apply(store)
                } else {
                    null
                }
            }
            service = object : SmtpMailService(props, folderSupport, connections) {
                override fun dispatchTransport(
                    session: Session,
                    smtpHost: String,
                    smtpPort: Int,
                    username: String,
                    password: String,
                    mimeMessage: MimeMessage
                ) = Unit
            }
        }

        fun send() = service.sendMail(
            null, "sender@example.com", "pw",
            SendMailRequest(
                to = listOf("to@example.com"), subject = "draft", textBody = "body", draftUid = 10L, draftFolder = "Drafts"
            )
        )

        fun save(draftFolder: String = "Drafts") = service.saveDraft(
            null, "sender@example.com", "pw",
            SendMailRequest(to = emptyList(), subject = "draft", textBody = "body", draftUid = 10L, draftFolder = draftFolder)
        )
    }

    @Test
    @DisplayName("下書きの新規保存に失敗した場合は旧下書きを削除しない")
    fun saveDraftKeepsOldDraftWhenAppendFails() {
        val fx = DraftFixture(createProps())
        `when`(fx.folder.appendUIDMessages(any())).thenThrow(MessagingException("OVERQUOTA"))

        assertThrows(MessagingException::class.java) { fx.save() }
        verify(fx.folder, never()).setFlags(any<Array<Message>>(), any(), anyBoolean())
    }

    @Test
    @DisplayName("旧下書きは新規保存の成功後に削除し、削除に失敗しても保存は成功とする")
    fun saveDraftDeletesOldDraftAfterAppend() {
        val fx = DraftFixture(createProps())
        `when`(fx.folder.appendUIDMessages(any())).thenReturn(arrayOf(AppendUID(1L, 11L)))

        assertEquals(11L, fx.save().uid)
        val target = arrayOf(fx.oldDraft)
        val deleted = Flags(Flags.Flag.DELETED)
        val order = inOrder(fx.folder)
        order.verify(fx.folder).appendUIDMessages(any())
        order.verify(fx.folder).setFlags(target, deleted, true)
        order.verify(fx.folder).expunge(target)
        // フォルダー全体の EXPUNGE は、削除マークの付いた他のメールまで消すため使わない
        verify(fx.folder, never()).expunge()
        verify(fx.folder, never()).close(true)

        doThrow(MessagingException("delete failed")).`when`(fx.folder).setFlags(target, deleted, true)
        assertEquals(11L, fx.save().uid)
    }

    @Test
    fun `送信後は控えを保存できたときだけ元の下書きを削除する`() {
        val sent = DraftFixture(createProps())
        `when`(sent.folder.appendUIDMessages(any())).thenReturn(arrayOf(AppendUID(1L, 11L)))
        assertTrue(sent.send().savedToSent)
        verify(sent.folder).expunge(arrayOf(sent.oldDraft))

        val noSentFolder = DraftFixture(createProps(), hasSentFolder = false)
        val result = noSentFolder.send()
        assertFalse(result.savedToSent)
        assertTrue(result.warning!!.contains("元の下書きは残しています"))
        verify(noSentFolder.folder, never()).setFlags(any<Array<Message>>(), any(), anyBoolean())

        val appendFailed = DraftFixture(createProps())
        `when`(appendFailed.folder.appendUIDMessages(any())).thenThrow(MessagingException("OVERQUOTA"))
        assertFalse(appendFailed.send().savedToSent)
        verify(appendFailed.folder, never()).setFlags(any<Array<Message>>(), any(), anyBoolean())
    }

    @Test
    fun `下書きフォルダー以外のメールは旧下書きとして削除しない`() {
        val fx = DraftFixture(createProps())
        `when`(fx.folder.appendUIDMessages(any())).thenReturn(arrayOf(AppendUID(1L, 11L)))

        assertEquals(11L, fx.save(draftFolder = "INBOX").uid)
        verify(fx.folder, never()).getMessageByUID(anyLong())
    }

    @Test
    fun `個別に削除できないサーバーでは他に削除マークがなければ削除しあれば中止する`() {
        for ((otherDeleted, expunged) in listOf(0 to 1, 1 to 0)) {
            val fx = DraftFixture(createProps(), supportsUidPlus = false)
            `when`(fx.folder.appendUIDMessages(any())).thenReturn(arrayOf(AppendUID(1L, 11L)))
            `when`(fx.folder.deletedMessageCount).thenReturn(otherDeleted)

            assertEquals(11L, fx.save().uid)
            verify(fx.folder, times(expunged)).setFlags(any<Array<Message>>(), any(), anyBoolean())
            verify(fx.folder, times(expunged)).expunge()
        }
    }

    @Test
    fun `長いReferencesは折り返して送信し元の値に戻せる`() {
        val references = (1..60).joinToString(" ") { "<message-id-$it@mail.example.com>" }
        val service = createService(createProps())
        val msg = service.buildMimeMessage(
            Session.getInstance(Properties()), ImapProperties.ServerConfig(), "sender@example.com",
            SendMailRequest(to = listOf("to@example.com"), subject = "s", textBody = "b", references = references),
            emptyList(), isDraft = false
        )
        val raw = msg.getHeader("References")[0]
        assertTrue(raw.lines().all { it.length < 100 })
        assertEquals(references, MimeUtility.unfold(raw))
    }
}
