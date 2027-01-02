package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.InMemoryHeaderCacheService
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.FolderClosedException
import jakarta.mail.FolderNotFoundException
import jakarta.mail.Message
import jakarta.mail.Session
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPMessage
import org.eclipse.angus.mail.imap.IMAPStore
import org.eclipse.angus.mail.imap.protocol.FetchResponse
import org.eclipse.angus.mail.imap.protocol.IMAPProtocol
import org.eclipse.angus.mail.imap.protocol.IMAPResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.AdditionalAnswers.delegatesTo
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doNothing
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import java.util.Properties

internal class ImapMailOperationTest {

    private val message = MimeMessage(Session.getInstance(Properties())).apply {
        subject = "Re: test"
        setHeader("In-Reply-To", "\r\n <parent@example.com>")
        setHeader("References", "<root@example.com>\r\n <parent@example.com>")
        setText("body")
    }
    private val folder = mock(IMAPFolder::class.java)
    private val store = mock(IMAPStore::class.java)
    private val connections = mock(ImapConnectionFactory::class.java)
    private val folderSupport = mock(ImapFolderSupport::class.java)

    @BeforeEach
    fun setUp() {
        `when`(connections.connect(any(), any(), any())).thenReturn(store)
        `when`(store.getFolder(anyString())).thenReturn(folder)
        `when`(store.hasCapability("UIDPLUS")).thenReturn(true)
        `when`(folder.exists()).thenReturn(true)
        `when`(folder.isOpen).thenReturn(true)
        `when`(folder.getMessageByUID(anyLong())).thenReturn(message)
        `when`(folder.getMessagesByUID(any<LongArray>())).thenReturn(arrayOf<Message>(message))
        `when`(folder.doCommand(any())).thenReturn(1L)
    }

    private fun deleteFrom(folderName: String) =
        ImapMessageCommandService(connections, ImapProperties(), null, null, null, null, null, folderSupport)
            .deleteMessages("default", "user", "pass", folderName, listOf(1L))

    private fun moveBetween(srcName: String, dstName: String) =
        ImapMessageCommandService(connections, ImapProperties(), null, null, null, null, null, folderSupport)
            .moveMessagesWithResult("default", "user", "pass", srcName, dstName, listOf(1L))

    @Test
    fun `ごみ箱から送信済みへの移動は復元として許可される`() {
        val trash = mock(IMAPFolder::class.java)
        val sent = mock(IMAPFolder::class.java)
        `when`(trash.exists()).thenReturn(true)
        `when`(trash.isOpen).thenReturn(true)
        `when`(trash.fullName).thenReturn("Trash")
        `when`(trash.getMessagesByUID(any<LongArray>())).thenReturn(arrayOf<Message>(message))
        `when`(sent.exists()).thenReturn(true)
        `when`(sent.fullName).thenReturn("Sent")
        `when`(store.getFolder("Trash")).thenReturn(trash)
        `when`(store.getFolder("Sent")).thenReturn(sent)
        `when`(folderSupport.determineFolderRole(trash)).thenReturn(FolderRole.TRASH)
        `when`(folderSupport.determineFolderRole(sent)).thenReturn(FolderRole.SENT)

        val result = moveBetween("Trash", "Sent")

        assertEquals(true, result.success)
        assertEquals("Sent", result.targetFolder)
        verify(trash).moveUIDMessages(arrayOf<Message>(message), sent)
    }

    @Test
    fun `受信箱から送信済みへの移動は拒否される`() {
        val inbox = mock(IMAPFolder::class.java)
        val sent = mock(IMAPFolder::class.java)
        `when`(inbox.exists()).thenReturn(true)
        `when`(sent.exists()).thenReturn(true)
        `when`(store.getFolder("INBOX")).thenReturn(inbox)
        `when`(store.getFolder("Sent")).thenReturn(sent)
        `when`(folderSupport.determineFolderRole(inbox)).thenReturn(FolderRole.INBOX)
        `when`(folderSupport.determineFolderRole(sent)).thenReturn(FolderRole.SENT)

        assertThrows(IllegalArgumentException::class.java) { moveBetween("INBOX", "Sent") }
        verify(inbox, never()).moveUIDMessages(any<Array<Message>>(), any())
    }

    @Test
    fun `ごみ箱から下書きへの移動は拒否される`() {
        val trash = mock(IMAPFolder::class.java)
        val drafts = mock(IMAPFolder::class.java)
        `when`(trash.exists()).thenReturn(true)
        `when`(drafts.exists()).thenReturn(true)
        `when`(store.getFolder("Trash")).thenReturn(trash)
        `when`(store.getFolder("Drafts")).thenReturn(drafts)
        `when`(folderSupport.determineFolderRole(trash)).thenReturn(FolderRole.TRASH)
        `when`(folderSupport.determineFolderRole(drafts)).thenReturn(FolderRole.DRAFTS)

        assertThrows(IllegalArgumentException::class.java) { moveBetween("Trash", "Drafts") }
        verify(trash, never()).moveUIDMessages(any<Array<Message>>(), any())
    }

    @Test
    fun `送信済みから受信箱への移動は拒否される`() {
        val sent = mock(IMAPFolder::class.java)
        val inbox = mock(IMAPFolder::class.java)
        `when`(sent.exists()).thenReturn(true)
        `when`(inbox.exists()).thenReturn(true)
        `when`(store.getFolder("Sent")).thenReturn(sent)
        `when`(store.getFolder("INBOX")).thenReturn(inbox)
        `when`(folderSupport.determineFolderRole(sent)).thenReturn(FolderRole.SENT)
        `when`(folderSupport.determineFolderRole(inbox)).thenReturn(FolderRole.INBOX)

        assertThrows(IllegalArgumentException::class.java) { moveBetween("Sent", "INBOX") }
        verify(sent, never()).moveUIDMessages(any<Array<Message>>(), any())
    }

    @Test
    fun `ごみ箱のメールの削除は拒否し何も変更しない`() {
        `when`(folderSupport.determineFolderRole(any<Folder>())).thenReturn(FolderRole.TRASH)

        assertThrows(IllegalArgumentException::class.java) { deleteFrom("Trash") }

        verify(folder, never()).open(Folder.READ_WRITE)
        verify(folder, never()).setFlags(any<Array<Message>>(), any(), anyBoolean())
        verify(folder, never()).expunge()
        verify(folder, never()).expunge(any())
    }

    @Test
    fun `迷惑メールの削除はごみ箱への移動だけを行う`() {
        val trash = mock(IMAPFolder::class.java)
        `when`(trash.exists()).thenReturn(true)
        `when`(trash.fullName).thenReturn("Trash")
        `when`(folderSupport.determineFolderRole(any<Folder>())).thenReturn(FolderRole.JUNK)
        `when`(folderSupport.findTrashFolder(store)).thenReturn(trash)

        deleteFrom("Junk")

        verify(folder).moveMessages(arrayOf<Message>(message), trash)
        verify(folder, never()).setFlags(any<Array<Message>>(), any(), anyBoolean())
        verify(folder, never()).expunge()
        verify(folder, never()).expunge(any())
    }

    @Test
    fun `折り返されたスレッド情報を1行に戻して返す`() {
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.DRAFTS)

        val detail = ImapMessageDetailService(connections, null, null, null, null, Duration.ofDays(1), folderSupport)
            .fetchMailDetailByUid("default", "user", "pass", "Drafts", 1L)

        assertEquals("<parent@example.com>", detail?.inReplyTo)
        assertEquals("<root@example.com> <parent@example.com>", detail?.references)
    }

    @Test
    fun `取得中に別のメールへずれたら内容を保存せずに取り直す`() {
        val shifted = MimeMessage(message).apply { subject = "別のメール" }
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.INBOX)
        `when`(folder.getMessageByUID(1L)).thenReturn(messageIn(folder, shifted), messageIn(folder, message))
        `when`(folder.doCommand(any())).thenReturn(2L, 1L)
        val headerCache = InMemoryHeaderCacheService()

        val detail = ImapMessageDetailService(connections, null, null, null, headerCache, Duration.ofDays(1), folderSupport)
            .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

        assertEquals("Re: test", detail?.subject)
        val userKey = ImapConnectionFactory.buildUserKey("default", "user")
        assertEquals("Re: test", headerCache.get(userKey, "INBOX", 0L, 1L, Duration.ofDays(1))?.subject)
        verify(folder, times(2)).doCommand(any())
    }

    @Test
    fun `取り直してもずれたままなら別のメールを返さずエラーにする`() {
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.INBOX)
        `when`(folder.getMessageByUID(1L)).thenReturn(messageIn(folder, message))
        `when`(folder.doCommand(any())).thenReturn(2L)

        assertThrows(MailClientException::class.java) {
            ImapMessageDetailService(connections, null, null, null, null, Duration.ofDays(1), folderSupport)
                .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)
        }
    }

    @Test
    fun `本文は既読にせずに読み取り UIDの確認後に既読にする`() {
        val imapMessage = mock(IMAPMessage::class.java, delegatesTo<Any>(message))
        doReturn(folder).`when`(imapMessage).folder
        doNothing().`when`(imapMessage).peek = true
        `when`(folder.mode).thenReturn(Folder.READ_WRITE)
        `when`(folder.getMessageByUID(1L)).thenReturn(imapMessage)
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.INBOX)

        val detail = ImapMessageDetailService(connections, null, null, null, null, Duration.ofDays(1), folderSupport)
            .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

        assertEquals(true, detail?.seen)
        inOrder(imapMessage, folder).apply {
            verify(imapMessage).peek = true
            verify(folder).doCommand(any())
            verify(imapMessage).setFlag(Flags.Flag.SEEN, true)
        }
    }

    @Test
    fun `フォルダーを閉じる前に結果を渡し 閉じるのに失敗しても取り直さない`() {
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.INBOX)
        doThrow(FolderClosedException(folder)).`when`(folder).close(false)
        val fetched = mutableListOf<String?>()

        val detail = detailService().fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L) {
            verify(folder, never()).close(anyBoolean())
            fetched += it.subject
        }

        assertEquals(listOf("Re: test"), fetched)
        assertEquals("Re: test", detail?.subject)
        verify(folder).close(false)
    }

    @Test
    fun `フォルダーがなければキャッシュを破棄し 読み取り専用で開き直さない`() {
        doThrow(FolderNotFoundException(folder, "not found")).`when`(folder).open(Folder.READ_WRITE)
        val headerCache = mock(HeaderCacheService::class.java)

        val error = assertThrows(MailClientException::class.java) {
            ImapMessageDetailService(connections, null, null, null, headerCache, Duration.ofDays(1), folderSupport)
                .fetchMailDetailByUid("default", "user", "pass", "Gone", 1L)
        }

        assertEquals("フォルダーが見つかりません: Gone", error.message)
        verify(headerCache).evictFolder(ImapConnectionFactory.buildUserKey("default", "user"), "Gone")
        verify(folder, never()).open(Folder.READ_ONLY)
    }

    @Test
    fun `添付の取得中に別のメールへずれたら取り直す`() {
        val target = messageWithAttachment("正しい添付")
        `when`(folder.getMessageByUID(1L))
            .thenReturn(messageIn(folder, messageWithAttachment("別の添付")), messageIn(folder, message), messageIn(folder, target))
        `when`(folder.doCommand(any())).thenReturn(2L, 2L, 1L)

        val attachment = detailService().fetchAttachment("default", "user", "pass", "INBOX", 1L, 0)

        assertEquals("正しい添付", attachment?.data?.toString(Charsets.UTF_8))
    }

    @Test
    fun `emlはUIDを指定して取得し 別のメールや本文のない応答は使わない`() {
        val protocol = mock(IMAPProtocol::class.java)
        `when`(folder.doCommand(any())).thenAnswer { it.getArgument<IMAPFolder.ProtocolCommand>(0).doCommand(protocol) }
        val responses = arrayOf(
            rawResponse(2L, "Subject: other\r\n\r\nother"),
            fetchResponse("UID 1 FLAGS (\\Seen)"),
            rawResponse(1L, "Subject: a\r\n b\r\n\r\nbody"),
            IMAPResponse("A1 OK done")
        )
        `when`(protocol.command("UID FETCH 1 (UID BODY.PEEK[])", null)).thenReturn(responses)

        val eml = detailService().openEmlStream("default", "user", "pass", "INBOX", 1L)

        assertEquals("a b.eml", eml?.fileName)
        assertEquals("Subject: a\r\n b\r\n\r\nbody", eml?.inputStream?.readAllBytes()?.toString(Charsets.UTF_8))
        `when`(protocol.command("UID FETCH 3 (UID BODY.PEEK[])", null)).thenReturn(arrayOf(IMAPResponse("A2 OK done")))
        assertThrows(MailClientException::class.java) {
            detailService().openEmlStream("default", "user", "pass", "INBOX", 3L)
        }
    }

    @Test
    fun `添付のない小さなメールは1回で取得し 同時に既読にする`() {
        val protocol = protocolReturning(wholeResponse(MULTIPART))

        val detail = detailServiceWithCachedHeader(hasAttachment = false)
            .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

        assertEquals("本文", detail?.textBody)
        assertEquals("<p>本文</p>", detail?.htmlBody?.trim())
        assertEquals("<a@example.com>", detail?.messageId)
        assertEquals("2026-12-27 10:00", detail?.internalDate)
        assertEquals(true, detail?.flagged)
        assertEquals(true, detail?.seen)
        verify(protocol, never()).simpleCommand(anyString(), any())
        verify(folder, times(1)).doCommand(any())
        verify(folder, never()).getMessageByUID(anyLong())
    }

    @Test
    fun `読み取り専用で開いたフォルダーでは未読のまま返す`() {
        protocolReturning(wholeResponse(MULTIPART))
        `when`(folder.mode).thenReturn(Folder.READ_ONLY)

        val detail = detailServiceWithCachedHeader(hasAttachment = false)
            .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

        assertEquals("本文", detail?.textBody)
        assertEquals(false, detail?.seen)
    }

    @Test
    fun `全文が揃わないか解析できなければパートごとの取得に切り替える`() {
        val truncated = "Subject: big\r\n\r\n".padEnd(256 * 1024, 'x')
        val broken = "Content-Type: multipart/mixed; boundary=b\r\n\r\nno boundary"
        for (raw in listOf(truncated, broken)) {
            protocolReturning(wholeResponse(raw))

            val detail = detailServiceWithCachedHeader(hasAttachment = false)
                .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

            assertEquals("body", detail?.textBody)
        }
        verify(folder, times(2)).getMessageByUID(1L)
    }

    @Test
    fun `添付のあるメールは原文ごと取得しない`() {
        val protocol = protocolReturning(wholeResponse(MULTIPART))

        val detail = detailServiceWithCachedHeader(hasAttachment = true)
            .fetchMailDetailByUid("default", "user", "pass", "INBOX", 1L)

        assertEquals("body", detail?.textBody)
        verify(protocol, never()).command(anyString(), any())
    }

    /** 原文の取得に [response] を返す。 */
    private fun protocolReturning(response: FetchResponse): IMAPProtocol {
        val protocol = mock(IMAPProtocol::class.java)
        doAnswer { it.getArgument<IMAPFolder.ProtocolCommand>(0).doCommand(protocol) }.`when`(folder).doCommand(any())
        `when`(folder.mode).thenReturn(Folder.READ_WRITE)
        `when`(protocol.command("UID FETCH 1 (UID FLAGS BODY[]<0.262144>)", null))
            .thenReturn(arrayOf(response, IMAPResponse("A1 OK done")))
        return protocol
    }

    private fun wholeResponse(raw: String) =
        fetchResponse("UID 1 FLAGS (\\Flagged) BODY[]<0> {${raw.toByteArray().size}}\r\n$raw")

    private fun detailServiceWithCachedHeader(hasAttachment: Boolean): ImapMessageDetailService {
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any())).thenReturn(FolderRole.INBOX)
        val header = ImapMessageParser.toCachedHeaderDto(message, 1L, null)
            .copy(internalDate = "2026-12-27 10:00", hasAttachment = hasAttachment)
        val headerCache = InMemoryHeaderCacheService()
        headerCache.put(ImapConnectionFactory.buildUserKey("default", "user"), "INBOX", 0L, 1L, header, Duration.ofDays(1))
        return ImapMessageDetailService(connections, null, null, null, headerCache, Duration.ofDays(1), folderSupport)
    }

    private fun detailService() =
        ImapMessageDetailService(connections, null, null, null, null, Duration.ofDays(1), folderSupport)

    private fun messageWithAttachment(content: String): MimeMessage =
        MimeMessage(Session.getInstance(Properties())).apply {
            setContent(MimeMultipart(MimeBodyPart().apply {
                setText(content, "UTF-8")
                fileName = "a.txt"
                disposition = "attachment"
            }))
            saveChanges()
        }

    private fun rawResponse(uid: Long, raw: String) =
        fetchResponse("UID $uid BODY[] {${raw.length}}\r\n$raw")

    private fun fetchResponse(items: String) =
        FetchResponse(IMAPResponse("* 1 FETCH ($items)"), null, mock(IMAPProtocol::class.java))

    private fun messageIn(folder: Folder, source: MimeMessage): MimeMessage =
        object : MimeMessage(source) {
            override fun getFolder(): Folder = folder
        }

    private companion object {
        val MULTIPART = """
            Message-ID: <a@example.com>
            Content-Type: multipart/alternative; boundary=b

            --b
            Content-Type: text/plain; charset=UTF-8
            Content-Transfer-Encoding: base64

            5pys5paH
            --b
            Content-Type: text/html; charset=UTF-8
            Content-Transfer-Encoding: base64

            PHA+5pys5paHPC9wPg==
            --b--
        """.trimIndent().replace("\n", "\r\n")
    }
}
