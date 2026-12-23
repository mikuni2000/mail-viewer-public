package com.example.mailapp.service.cache

import com.example.mailapp.dto.AuthStatusDto
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.DomainAuthDto
import com.example.mailapp.dto.FromHeaderDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration

internal class HeaderCacheServiceTest {

    private lateinit var cacheService: InMemoryHeaderCacheService

    @BeforeEach
    fun setUp() {
        cacheService = InMemoryHeaderCacheService()
    }

    private fun createHeader(uid: Long, subject: String, from: String, to: String): CachedHeaderDto {
        val auth = DomainAuthDto(
            true,
            "PASS",
            AuthStatusDto("pass", "example.com", "spf=pass"),
            AuthStatusDto("pass", "example.com", "dkim=pass"),
            AuthStatusDto("pass", "example.com", "dmarc=pass"),
            null,
            "example.com",
            "Authentication-Results: example.com; dmarc=pass header.from=example.com"
        )
        val rawHeaders = "From: $from\nTo: $to\nSubject: $subject\n"
        val name = if (from.contains("<")) from.substring(0, from.indexOf('<')).trim() else from
        val address = if (from.contains("<") && from.contains(">")) {
            from.substring(from.indexOf('<') + 1, from.indexOf('>')).trim()
        } else {
            from
        }
        val domain = if (address.contains("@")) address.substring(address.indexOf('@') + 1).trim() else ""
        val fromHeader = FromHeaderDto(name, address, domain, from)

        return CachedHeaderDto(
            uid,
            subject,
            fromHeader,
            to,
            "2026/11/01 12:00:00",
            false,
            "https://example.com/logo.svg",
            auth,
            rawHeaders
        )
    }

    @Test
    @DisplayName("利用者単位でUID別ヘッダー全体キャッシュが完全に分離されること（最重要テスト）")
    fun testUserIsolation() {
        val userA = "userA@example.com"
        val userB = "userB@example.com"
        val folder = "INBOX"

        val commonUid = 100L // 同じUID番号であってもユーザー間で完全に隔離されること

        // ユーザーAのメールヘッダーデータ
        val headerA = createHeader(commonUid, "User A Secret Mail", "secret-a@example.com", "userA@example.com")

        // ユーザーBのメールヘッダーデータ
        val headerB = createHeader(commonUid, "User B Business Mail", "business-b@example.com", "userB@example.com")

        // 同じフォルダ(INBOX)・同じUIDにそれぞれ格納
        cacheService.put(userA, folder, commonUid, headerA)
        cacheService.put(userB, folder, commonUid, headerB)

        // 取得の検証
        val retrievedA = cacheService.get(userA, folder, commonUid)
        val retrievedB = cacheService.get(userB, folder, commonUid)

        assertNotNull(retrievedA, "User A should have cached data")
        assertNotNull(retrievedB, "User B should have cached data")

        // ユーザーAのデータがユーザーAのものであること
        assertEquals("User A Secret Mail", retrievedA!!.subject)
        assertEquals("secret-a@example.com", retrievedA.from())
        assertEquals("userA@example.com", retrievedA.to)

        // ユーザーBのデータがユーザーBのものであること
        assertEquals("User B Business Mail", retrievedB!!.subject)
        assertEquals("business-b@example.com", retrievedB.from())
        assertEquals("userB@example.com", retrievedB.to)
    }

    @Test
    @DisplayName("複数UIDの一括取得（getBatch）および一括保存（putBatch）のテスト")
    fun testBatchOperations() {
        val user = "userA@example.com"
        val folder = "INBOX"

        val header1 = createHeader(1L, "Mail 1", "one@example.com", "userA@example.com")
        val header2 = createHeader(2L, "Mail 2", "two@example.com", "userA@example.com")

        cacheService.putBatch(user, folder, mapOf(1L to header1, 2L to header2))

        // 1L, 2L, 3L(未登録) を一括取得
        val batch = cacheService.getBatch(user, folder, listOf(1L, 2L, 3L))

        assertEquals(2, batch.size)
        assertTrue(batch.containsKey(1L))
        assertTrue(batch.containsKey(2L))
        assertFalse(batch.containsKey(3L))
        assertEquals("Mail 1", batch[1L]?.subject)
        assertEquals("Mail 2", batch[2L]?.subject)
    }

    @Test
    @DisplayName("ユーザーAをログアウト（キャッシュ破棄）してもユーザーBのキャッシュは維持されること")
    fun testEvictUserKeepsOtherUsersIntact() {
        val userA = "userA@example.com"
        val userB = "userB@example.com"

        val headerA = createHeader(101L, "User A Mail", "a@example.com", "userA@example.com")
        val headerB = createHeader(202L, "User B Mail", "b@example.com", "userB@example.com")

        cacheService.put(userA, "INBOX", 101L, headerA)
        cacheService.put(userB, "INBOX", 202L, headerB)

        // ユーザーAのみログアウト破棄
        cacheService.evictUser(userA)

        assertNull(cacheService.get(userA, "INBOX", 101L), "User A cache must be evicted")
        assertNotNull(cacheService.get(userB, "INBOX", 202L), "User B cache must remain untouched")
        assertEquals("User B Mail", cacheService.get(userB, "INBOX", 202L)?.subject)
    }

    @Test
    @DisplayName("フォルダー単位のキャッシュ無効化")
    fun testEvictFolder() {
        val userA = "userA@example.com"

        val inboxMail = createHeader(1L, "Inbox Mail", "inbox@example.com", "userA@example.com")
        val sentMail = createHeader(2L, "Sent Mail", "sent@example.com", "other@example.com")

        cacheService.put(userA, "INBOX", 1L, inboxMail)
        cacheService.put(userA, "Sent", 2L, sentMail)

        cacheService.evictFolder(userA, "INBOX")

        assertNull(cacheService.get(userA, "INBOX", 1L), "INBOX cache must be evicted")
        assertNotNull(cacheService.get(userA, "Sent", 2L), "Sent cache must remain untouched")
    }

    @Test
    @DisplayName("CachedHeaderDtoからMailSummaryDtoへの合成変換テスト（構造化Fromヘッダ・To/Cc/Bccアドレス・認証状態の検証）")
    fun testToSummaryConversion() {
        val auth = DomainAuthDto(
            true,
            "PASS",
            AuthStatusDto("pass", "example.com", "spf=pass"),
            AuthStatusDto("pass", "example.com", "dkim=pass"),
            AuthStatusDto("pass", "example.com", "dmarc=pass"),
            null,
            "example.com",
            "Authentication-Results: example.com; dmarc=pass header.from=example.com"
        )
        val fromHeader = FromHeaderDto("Alice", "alice@example.com", "example.com", "Alice <alice@example.com>")
        val header = CachedHeaderDto(
            99L,
            "Test Subject",
            fromHeader,
            "Bob <bob@example.com>",
            "Charlie <charlie@example.com>",
            "Secret <secret@example.com>",
            "Reply <reply@example.com>",
            "2026/11/01 12:00:00",
            "2026/11/01 12:00:05",
            "2026/11/01 12:00:02",
            false,
            "data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=",
            auth,
            "From: Alice <alice@example.com>\nTo: Bob <bob@example.com>\nSubject: Test Subject\n"
        )

        val summary = header.toSummary(true)

        assertEquals(99L, summary.uid)
        assertEquals("Test Subject", summary.subject)
        assertEquals("Alice", summary.from)
        assertEquals("Bob <bob@example.com>", summary.to)
        assertEquals("Charlie <charlie@example.com>", summary.cc)
        assertEquals("Secret <secret@example.com>", summary.bcc)
        assertEquals("Reply <reply@example.com>", summary.replyTo)
        assertTrue(summary.seen)
        assertEquals("PASS", summary.authStatus)
        assertEquals("example.com", summary.dmarcDomain)
        assertEquals("data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=", summary.bimiLogoUrl)
        assertNull(header.copy(bimiLogoUrl = "https://example.com/logo.svg").toSummary(true).bimiLogoUrl)

        // 構造化された FromHeaderDto の検証
        assertNotNull(summary.fromHeader)
        assertEquals("Alice", summary.fromHeader?.name)
        assertEquals("alice@example.com", summary.fromHeader?.address)
        assertEquals("example.com", summary.fromHeader?.domain)
        assertEquals("Alice <alice@example.com>", summary.fromHeader?.raw)

        // 完全な DomainAuthDto の検証
        assertNotNull(summary.authResult)
        assertEquals("PASS", summary.authResult?.overallStatus)
        assertEquals("example.com", summary.authResult?.dmarc?.domain)

        // 生ヘッダー全文キャッシュは廃止され（詳細APIでオンデマンド取得）、キャッシュ側はnullであること
        assertNull(header.rawAllHeaders(), "生ヘッダー全文キャッシュは廃止されCachedHeaderDtoには保持されないこと")

        // withSeen / withFlagged / withoutAuth 実行時も bcc が保持されることの検証
        assertEquals("Secret <secret@example.com>", summary.withSeen(false).bcc)
        assertEquals("Secret <secret@example.com>", summary.withFlagged(true).bcc)
        assertEquals("Secret <secret@example.com>", summary.withoutAuth().bcc)
    }

    @Test
    @DisplayName("スライディング有効期限（参照による有効期限の延長）と期限切れ破棄のテスト")
    fun testSlidingTtlAndExpiration() {
        val user = "userA@example.com"
        val folder = "INBOX"
        val uid = 999L

        val header = createHeader(uid, "Sliding Test", "slide@example.com", user)

        // 100ms の短い TTL で保存
        cacheService.put(user, folder, uid, header, Duration.ofMillis(100))

        // 50ms 後に getAndExpire で 500ms に延長
        Thread.sleep(50)
        val retrieved = cacheService.getAndExpire(user, folder, uid, Duration.ofMillis(500))
        assertNotNull(retrieved)
        assertEquals("Sliding Test", retrieved!!.subject)

        // 初期の 100ms 経過時点（計120ms）でも取得可能（延長されたため）
        Thread.sleep(70)
        assertNotNull(cacheService.get(user, folder, uid))
    }

    @Test
    @DisplayName("一括取得時のスライディング有効期限（getBatch / getBatchAndExpire）テスト")
    fun testBatchSlidingTtl() {
        val user = "userA@example.com"
        val folder = "INBOX"

        val headers = mapOf(
            10L to createHeader(10L, "Batch 10", "b10@example.com", user),
            20L to createHeader(20L, "Batch 20", "b20@example.com", user)
        )

        // 100ms で保存
        cacheService.putBatch(user, folder, headers, Duration.ofMillis(100))

        // 50ms 後に getBatchAndExpire で 500ms に延長
        Thread.sleep(50)
        val batch = cacheService.getBatchAndExpire(user, folder, listOf(10L, 20L), Duration.ofMillis(500))
        assertEquals(2, batch.size)

        // 最初の 100ms 経過後でも取得可能
        Thread.sleep(70)
        val after = cacheService.getBatch(user, folder, listOf(10L, 20L))
        assertEquals(2, after.size)
    }

    @Test
    @DisplayName("UIDVALIDITY（世代番号）が異なれば同じUID番号でも別キャッシュとして扱われること")
    fun testUidValidityIsolation() {
        val user = "userA@example.com"
        val folder = "INBOX"
        val uid = 100L

        val headerGen1 = createHeader(uid, "Subject Gen 1", "sender1@example.com", user)
        val headerGen2 = createHeader(uid, "Subject Gen 2", "sender2@example.com", user)

        // 世代1 (UIDVALIDITY=1000) で保存
        cacheService.put(user, folder, 1000L, uid, headerGen1)

        // 世代1で取得できること
        val retrieved1 = cacheService.get(user, folder, 1000L, uid)
        assertNotNull(retrieved1)
        assertEquals("Subject Gen 1", retrieved1!!.subject)

        // 世代2 (UIDVALIDITY=2000) で問い合わせるとキャッシュミスすること
        val retrieved2 = cacheService.get(user, folder, 2000L, uid)
        assertNull(retrieved2, "異なるUIDVALIDITYではキャッシュミスすること")

        // 世代2で新規保存
        cacheService.put(user, folder, 2000L, uid, headerGen2)

        // それぞれの世代で独立して取得できること
        assertEquals("Subject Gen 1", cacheService.get(user, folder, 1000L, uid)?.subject)
        assertEquals("Subject Gen 2", cacheService.get(user, folder, 2000L, uid)?.subject)

        // evictFolder を呼ぶと両方の世代が破棄されること
        cacheService.evictFolder(user, folder)
        assertNull(cacheService.get(user, folder, 1000L, uid))
        assertNull(cacheService.get(user, folder, 2000L, uid))
    }

    @Test
    @DisplayName("単一UIDのevictおよび複数UIDのevictBatchで指定したキャッシュのみ即座に破棄されること")
    fun testEvictAndEvictBatch() {
        val user = "userA@example.com"
        val folder = "INBOX"
        val validity = 5000L

        cacheService.put(user, folder, validity, 101L, createHeader(101L, "Mail 101", "a@example.com", user))
        cacheService.put(user, folder, validity, 102L, createHeader(102L, "Mail 102", "b@example.com", user))
        cacheService.put(user, folder, validity, 103L, createHeader(103L, "Mail 103", "c@example.com", user))
        cacheService.put(user, folder, validity, 104L, createHeader(104L, "Mail 104", "d@example.com", user))

        // 101L を単一 evict
        cacheService.evict(user, folder, validity, 101L)
        assertNull(cacheService.get(user, folder, validity, 101L), "101L should be evicted")
        assertNotNull(cacheService.get(user, folder, validity, 102L), "102L should remain")

        // 102L と 103L を evictBatch
        cacheService.evictBatch(user, folder, validity, listOf(102L, 103L))
        assertNull(cacheService.get(user, folder, validity, 102L), "102L should be evicted")
        assertNull(cacheService.get(user, folder, validity, 103L), "103L should be evicted")
        assertNotNull(cacheService.get(user, folder, validity, 104L), "104L should still remain")
    }

    @Test
    @DisplayName("MAX_ENTRIES_PER_FOLDER (1000件) を超えて保存した場合、未期限切れであっても古いエントリから間引かれ上限が維持されること")
    fun testMaxEntriesPerFolderEviction() {
        val user = "userA@example.com"
        val folder = "INBOX"
        val validity = 7777L

        val initialBatch = HashMap<Long, CachedHeaderDto>()
        for (uid in 1L..InMemoryHeaderCacheService.MAX_ENTRIES_PER_FOLDER) {
            initialBatch[uid] = createHeader(uid, "Mail $uid", "sender@example.com", user)
        }
        cacheService.putBatch(user, folder, validity, initialBatch, Duration.ofHours(1))

        // 新規に5件（より長いTTL）を追加
        for (uid in 1001L..1005L) {
            cacheService.put(user, folder, validity, uid, createHeader(uid, "Mail $uid", "sender@example.com", user), Duration.ofHours(2))
        }

        // 先頭の5件 (UID 1..5) が間引かれ、UID 6..1005 の計1000件が保持されていること
        for (uid in 1L..5L) {
            assertNull(cacheService.get(user, folder, validity, uid), "UID $uid should have been evicted due to capacity limit")
        }
        assertNotNull(cacheService.get(user, folder, validity, 6L), "UID 6 should still be cached")
        assertNotNull(cacheService.get(user, folder, validity, 1005L), "UID 1005 should be cached")
    }
}
