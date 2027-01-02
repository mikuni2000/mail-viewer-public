package com.example.mailapp.service

import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.MailPageMetaDto
import com.example.mailapp.dto.MailSummaryDto
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.InMemorySortIndexCacheService
import jakarta.mail.Folder
import jakarta.mail.FolderNotFoundException
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import jakarta.mail.search.SearchTerm
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.time.Duration
import java.util.Date
import java.util.IdentityHashMap
import java.util.Properties

internal class ImapMessageQueryServiceTest {

    private val connections = mock(ImapConnectionFactory::class.java)
    private val store = mock(IMAPStore::class.java)
    private val folder = mock(IMAPFolder::class.java)
    private val folderSupport = mock(ImapFolderSupport::class.java)
    private val mailSession = Session.getInstance(Properties())
    private val uidByMessage = IdentityHashMap<Message, Long>()
    private lateinit var messagesBySeq: Map<Int, Message>
    private lateinit var service: ImapMessageQueryService

    @BeforeEach
    fun setUp() {
        uidByMessage.clear()
        `when`(connections.connect(any(), any(), any())).thenReturn(store)
        `when`(store.getFolder(anyString())).thenReturn(folder)
        `when`(folder.isOpen).thenReturn(true)
        `when`(folder.messageCount).thenReturn(12)
        `when`(folder.unreadMessageCount).thenReturn(0)
        `when`(folder.newMessageCount).thenReturn(0)
        `when`(folder.uidValidity).thenReturn(1L)
        `when`(folderSupport.determineFolderRoleForDisplay(any(), any<Folder>())).thenReturn(FolderRole.INBOX)

        messagesBySeq = (1..12).associateWith { seq ->
            MimeMessage(mailSession).apply {
                subject = "Test $seq"
                setFrom(InternetAddress("sender$seq@example.com"))
                sentDate = Date()
                setText("body $seq")
            }.also { uidByMessage[it] = seq.toLong() }
        }

        `when`(folder.getMessages(any<IntArray>())).thenAnswer { inv ->
            val seqs = inv.getArgument<IntArray>(0)
            Array<Message>(seqs.size) { i -> messagesBySeq.getValue(seqs[i]) }
        }
        `when`(folder.getUID(any<Message>())).thenAnswer { inv ->
            val msg = inv.getArgument<Message>(0)
            uidByMessage[msg] ?: -1L
        }

        service = queryService(headerCacheService = null)
    }

    private fun queryService(headerCacheService: HeaderCacheService?) =
        ImapMessageQueryService(
            connections = connections,
            imapProperties = ImapProperties(),
            domainAuthService = null,
            headerCacheService = headerCacheService,
            sortIndexCacheService = InMemorySortIndexCacheService(),
            headerCacheTtl = Duration.ofMinutes(1),
            sortCacheTtl = Duration.ofMinutes(1),
            folderSupport = folderSupport
        )

    @Test
    @DisplayName("フォルダーがなければキャッシュを破棄してエラーにし、存在確認の LIST や開き直しはしない")
    fun testMissingFolder() {
        doThrow(FolderNotFoundException(folder, "not found")).`when`(folder).open(anyInt())
        val headerCache = mock(HeaderCacheService::class.java)
        val service = queryService(headerCache)

        val listError = assertThrows(MailClientException::class.java) {
            service.fetchMailPage(
                "default", "user", "pass", "Gone", 1, 12, false, null, null, null, 0, "seq", "all", false, false
            )
        }
        val streamError = assertThrows(MailClientException::class.java) {
            service.streamMailPage(
                "default", "user", "pass", "Gone", 1, 12, 10, false, null, null, null, 0, "seq", "all", false, false,
                mock(MailStreamConsumer::class.java)
            )
        }

        assertEquals("フォルダーが見つかりません: Gone", listError.message)
        assertEquals("フォルダーが見つかりません: Gone", streamError.message)
        verify(headerCache, times(2)).evictFolder(ImapConnectionFactory.buildUserKey("default", "user"), "Gone")
        verify(folder, times(1)).open(Folder.READ_ONLY)
        verify(folder, times(1)).open(Folder.READ_WRITE)
        verify(folder, never()).exists()
    }

    @Test
    @DisplayName("streamMailPage - 読み書きで開けなければ読み取り専用で開き直す")
    fun testFallsBackToReadOnly() {
        doThrow(MessagingException("read-only")).`when`(folder).open(Folder.READ_WRITE)

        assertEquals(listOf(12), collectChunkSizes(chunkSize = 200))
        verify(folder).open(Folder.READ_ONLY)
    }

    @Test
    @DisplayName("normalizeStreamChunkSize - 境界値・既定値・上限下限を正規化する")
    fun testNormalizeStreamChunkSize() {
        assertEquals(5, ImapMessageQueryService.normalizeStreamChunkSize(1, 50))
        assertEquals(10, ImapMessageQueryService.normalizeStreamChunkSize(0, 50))
        assertEquals(10, ImapMessageQueryService.normalizeStreamChunkSize(-1, 50))
        assertEquals(50, ImapMessageQueryService.normalizeStreamChunkSize(200, 50))
        assertEquals(20, ImapMessageQueryService.normalizeStreamChunkSize(20, 50))
        assertEquals(3, ImapMessageQueryService.normalizeStreamChunkSize(10, 3))
        assertEquals(3, ImapMessageQueryService.normalizeStreamChunkSize(1, 3))
        assertEquals(1, ImapMessageQueryService.normalizeStreamChunkSize(10, 0))
    }

    @Test
    @DisplayName("streamMailPage - chunkSize=1 は下限 5 に丸められ [5, 5, 2] で配信される")
    fun testStreamMailPageClampsSmallChunkSize() {
        assertEquals(listOf(5, 5, 2), collectChunkSizes(chunkSize = 1))
    }

    @Test
    @DisplayName("streamMailPage - chunkSize=0 は既定値 10 に丸められ [10, 2] で配信される")
    fun testStreamMailPageDefaultsZeroChunkSize() {
        assertEquals(listOf(10, 2), collectChunkSizes(chunkSize = 0))
    }

    @Test
    @DisplayName("streamMailPage - chunkSize=200 はページサイズ 12 に丸められ [12] で配信される")
    fun testStreamMailPageClampsLargeChunkSize() {
        assertEquals(listOf(12), collectChunkSizes(chunkSize = 200))
    }

    @Test
    @DisplayName("streamMailPage - 検索ヒット件数とフォルダー総通数を分けて配信し、未読数は null にする")
    fun testStreamSearchKeepsFolderTotalMessages() {
        `when`(folder.search(any(SearchTerm::class.java))).thenReturn(
            arrayOf(messagesBySeq.getValue(1), messagesBySeq.getValue(2))
        )
        var capturedMeta: MailPageMetaDto? = null
        val consumer = object : MailStreamConsumer {
            override fun onMeta(meta: MailPageMetaDto) {
                capturedMeta = meta
            }
            override fun onChunk(chunkIndex: Int, emails: List<MailSummaryDto>) = Unit
            override fun onComplete(totalLoaded: Int) = Unit
            override fun isCancelled(): Boolean = false
        }

        service.streamMailPage(
            serverId = "default",
            username = "testuser@example.com",
            password = "password",
            folderName = "INBOX",
            page = 1,
            size = 10,
            chunkSize = 10,
            refresh = false,
            query = "Test",
            since = "all",
            target = "subject",
            periodOffset = 0,
            sort = "seq",
            condition = "all",
            prefetch = false,
            cacheOnly = false,
            consumer = consumer
        )

        assertEquals(2, capturedMeta?.totalMessages)
        assertEquals(12, capturedMeta?.folderTotalMessages)
        assertNull(capturedMeta?.folderUnreadMessages)
    }

    @Test
    @DisplayName("fetchMailPage - 検索ヒット件数（1ページ目・範囲外2ページ目）でもフォルダー総通数を維持する")
    fun testFetchSearchKeepsFolderTotalMessages() {
        `when`(folder.search(any(SearchTerm::class.java))).thenReturn(
            arrayOf(messagesBySeq.getValue(1), messagesBySeq.getValue(2))
        )

        val firstPage = service.fetchMailPage(
            "default", "testuser@example.com", "password", "INBOX", 1, 10, false,
            "Test", "all", "subject", 0, "seq", "all", false, false
        )
        val outOfRangePage = service.fetchMailPage(
            "default", "testuser@example.com", "password", "INBOX", 2, 10, false,
            "Test", "all", "subject", 0, "seq", "all", false, false
        )

        assertEquals(2, firstPage.totalMessages)
        assertEquals(12, firstPage.folderTotalMessages)
        assertNull(firstPage.folderUnreadMessages)

        assertEquals(2, outOfRangePage.totalMessages)
        assertEquals(emptyList<MailSummaryDto>(), outOfRangePage.emails)
        assertEquals(12, outOfRangePage.folderTotalMessages)
        assertNull(outOfRangePage.folderUnreadMessages)
    }

    @Test
    @DisplayName("検索0件でもフォルダーにメールがあれば実総通数を返し、空フォルダーなら0/0を返す")
    fun testSearchZeroMatchesReturnsActualFolderCounts() {
        `when`(folder.search(any(SearchTerm::class.java))).thenReturn(emptyArray())

        var streamMeta: MailPageMetaDto? = null
        val consumer = object : MailStreamConsumer {
            override fun onMeta(meta: MailPageMetaDto) {
                streamMeta = meta
            }
            override fun onChunk(chunkIndex: Int, emails: List<MailSummaryDto>) = Unit
            override fun onComplete(totalLoaded: Int) = Unit
            override fun isCancelled(): Boolean = false
        }

        service.streamMailPage(
            "default", "testuser@example.com", "password", "INBOX", 1, 10, 10, false,
            "NoHit", "all", "subject", 0, "seq", "all", false, false, consumer
        )
        val fetchNonEmpty = service.fetchMailPage(
            "default", "testuser@example.com", "password", "INBOX", 1, 10, false,
            "NoHit", "all", "subject", 0, "seq", "all", false, false
        )

        assertEquals(0, streamMeta?.totalMessages)
        assertEquals(12, streamMeta?.folderTotalMessages)
        assertNull(streamMeta?.folderUnreadMessages)
        assertEquals(0, fetchNonEmpty.totalMessages)
        assertEquals(12, fetchNonEmpty.folderTotalMessages)
        assertNull(fetchNonEmpty.folderUnreadMessages)

        `when`(folder.messageCount).thenReturn(0)
        streamMeta = null
        service.streamMailPage(
            "default", "testuser@example.com", "password", "INBOX", 1, 10, 10, false,
            "NoHit", "all", "subject", 0, "seq", "all", false, false, consumer
        )
        val fetchEmpty = service.fetchMailPage(
            "default", "testuser@example.com", "password", "INBOX", 1, 10, false,
            "NoHit", "all", "subject", 0, "seq", "all", false, false
        )

        assertEquals(0, streamMeta?.folderTotalMessages)
        assertEquals(0, streamMeta?.folderUnreadMessages)
        assertEquals(0, fetchEmpty.folderTotalMessages)
        assertEquals(0, fetchEmpty.folderUnreadMessages)
    }

    private fun collectChunkSizes(chunkSize: Int): List<Int> {
        val chunkSizes = mutableListOf<Int>()
        val consumer = object : MailStreamConsumer {
            override fun onMeta(meta: MailPageMetaDto) = Unit
            override fun onChunk(chunkIndex: Int, emails: List<MailSummaryDto>) {
                chunkSizes.add(emails.size)
            }
            override fun onComplete(totalLoaded: Int) = Unit
            override fun isCancelled(): Boolean = false
        }
        service.streamMailPage(
            serverId = "default",
            username = "testuser@example.com",
            password = "password",
            folderName = "INBOX",
            page = 1,
            size = 12,
            chunkSize = chunkSize,
            refresh = false,
            query = null,
            since = null,
            target = null,
            periodOffset = 0,
            sort = "seq",
            condition = "all",
            prefetch = false,
            cacheOnly = false,
            consumer = consumer
        )
        return chunkSizes
    }
}
