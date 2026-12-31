package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.FromHeaderDto
import com.example.mailapp.dto.SortRuleSenderDto
import com.example.mailapp.service.cache.InMemoryHeaderCacheService
import com.example.mailapp.service.cache.InMemorySortIndexCacheService
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.IMAPFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import java.util.Properties

internal class ImapFolderOperationServiceTest {

    private fun createTestFixture(headerCache: InMemoryHeaderCacheService): Triple<ImapFolderOperationService, IMAPFolder, Store> {
        val props = ImapProperties().apply { pool.enabled = false }
        val factory = spy(ImapConnectionFactory(props))
        val store = mock(Store::class.java)
        val folder = mock(IMAPFolder::class.java)
        val folderSupport = mock(ImapFolderSupport::class.java)

        doReturn(store).`when`(factory).connect("serverA", "user@example.com", "pw")
        `when`(store.getFolder("INBOX")).thenReturn(folder)
        `when`(folder.exists()).thenReturn(true)
        `when`(folder.isOpen).thenReturn(true)
        `when`(folder.uidValidity).thenReturn(100L)
        `when`(folderSupport.determineFolderRoleForDisplay("servera:user@example.com", folder)).thenReturn(FolderRole.INBOX)

        val service = ImapFolderOperationService(
            connections = factory,
            folderSupport = folderSupport,
            headerCacheService = headerCache,
            sortIndexCacheService = InMemorySortIndexCacheService(Duration.ofSeconds(60)),
            headerCacheTtl = Duration.ofDays(1),
            domainAuthService = null
        )
        return Triple(service, folder, store)
    }

    @Test
    fun `countUnseenInbox counts only unseen messages in the uid range`() {
        val (service, folder) = createTestFixture(InMemoryHeaderCacheService())
        fun message(seen: Boolean) =
            MimeMessage(Session.getInstance(Properties())).apply { setFlag(Flags.Flag.SEEN, seen) }
        `when`(folder.getMessagesByUID(100L, 102L)).thenReturn(arrayOf(message(false), message(true)))

        assertEquals(1, service.countUnseenInbox("serverA", "user@example.com", "pw", 100L, 102L))

        verify(folder).open(Folder.READ_ONLY)
        verify(folder).close(false)
    }

    @Test
    fun `countSenders はキャッシュと新しく取得したメールの差出人を合わせて数える`() {
        val headerCache = InMemoryHeaderCacheService()
        val (service, folder) = createTestFixture(headerCache)
        val cached = CachedHeaderDto(
            uid = 10L, subject = null,
            fromHeader = FromHeaderDto("Shop", "News@mail.shop.example", "mail.shop.example", ""),
            to = null, cc = null, bcc = null, replyTo = null, sentDate = null, internalDate = null,
            receivedDate = null, hasAttachment = false, bimiLogoUrl = null, authResult = null
        )
        headerCache.put("servera:user@example.com", "INBOX", 100L, 10L, cached, Duration.ofDays(1))
        fun message(from: String?) = MimeMessage(Session.getInstance(Properties())).apply {
            from?.let { setFrom(InternetAddress(it)) }
        }
        `when`(folder.getMessagesByUID(longArrayOf(20L, 21L, 22L)))
            .thenReturn(arrayOf(message("Shop <news@mail.shop.example>"), message(null), null))

        val res = service.countSenders("serverA", "user@example.com", "pw", "INBOX", listOf(10L, 20L, 21L, 22L))

        assertEquals(listOf(SortRuleSenderDto("news@mail.shop.example", 2)), res.senders)
        assertEquals(1, res.unknownCount)

        // 読んだヘッダーを残し、次に開いたときはメールサーバーから取り直さない
        val again = service.countSenders("serverA", "user@example.com", "pw", "INBOX", listOf(10L, 20L, 21L))
        assertEquals(res, again)
        verify(folder, times(1)).fetch(any(), any())
    }
}
