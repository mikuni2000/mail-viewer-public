package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.InMemoryHeaderCacheService
import com.example.mailapp.service.cache.InMemorySortIndexCacheService
import jakarta.mail.Folder
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.IMAPFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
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
        `when`(folderSupport.determineFolderRole(folder)).thenReturn(FolderRole.INBOX)

        val service = ImapFolderOperationService(
            connections = factory,
            folderSupport = folderSupport,
            headerCacheService = headerCache,
            sortIndexCacheService = InMemorySortIndexCacheService(Duration.ofSeconds(60)),
            headerCacheTtl = Duration.ofDays(1),
            mailSortRuleService = DefaultMailSortRuleService(props),
            domainAuthService = null
        )
        return Triple(service, folder, store)
    }

    @Test
    fun `testSortRulesChunk reads header cache using serverId-prefixed userKey`() {
        val headerCache = InMemoryHeaderCacheService()
        val (service, folder) = createTestFixture(headerCache)

        val cached = CachedHeaderDto(
            uid = 10L,
            subject = "Cached Subject",
            fromHeader = null,
            to = null,
            cc = null,
            bcc = null,
            replyTo = null,
            sentDate = null,
            internalDate = null,
            receivedDate = null,
            hasAttachment = false,
            bimiLogoUrl = null,
            authResult = null
        )
        headerCache.put("servera:user@example.com", "INBOX", 100L, 10L, cached, Duration.ofDays(1))

        val res = service.testSortRulesChunk("serverA", "user@example.com", "pw", "INBOX", listOf(10L), emptyList())

        assertEquals(1, res.cachedCount)
        assertEquals(0, res.fetchedCount)
        verify(folder, never()).fetch(any(), any())
        verify(folder).open(Folder.READ_ONLY)
    }

    @Test
    fun `testSortRulesChunk stores fetched headers under serverId-prefixed userKey`() {
        val headerCache = InMemoryHeaderCacheService()
        val (service, folder) = createTestFixture(headerCache)

        val msg = MimeMessage(Session.getInstance(Properties())).apply {
            subject = "hello"
            setFrom(InternetAddress("sender@example.com"))
        }
        `when`(folder.getMessagesByUID(longArrayOf(20L))).thenReturn(arrayOf(msg))
        `when`(folder.getUID(msg)).thenReturn(20L)

        val res = service.testSortRulesChunk("serverA", "user@example.com", "pw", "INBOX", listOf(20L), emptyList())

        assertEquals(0, res.cachedCount)
        assertEquals(1, res.fetchedCount)
        assertNotNull(headerCache.get("servera:user@example.com", "INBOX", 100L, 20L))
        assertNull(headerCache.get("user@example.com", "INBOX", 100L, 20L))
    }
}
