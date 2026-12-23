package com.example.mailapp.service.cache

import com.example.mailapp.dto.DomainInfoDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

internal class InMemoryDomainInfoCacheServiceTest {

    private lateinit var cacheService: InMemoryDomainInfoCacheService

    @BeforeEach
    fun setUp() {
        cacheService = InMemoryDomainInfoCacheService()
    }

    @Test
    fun testPutAndGet() {
        val dto = DomainInfoDto(
            "www.example.com",
            "example.com",
            "1995-08-14T04:00:00Z",
            10000L,
            false,
            "IANA",
            null
        )

        cacheService.put("example.com", dto)

        // 小文字・大文字・前後の空白が正規化されて取得できる
        val cached = cacheService.get("EXAMPLE.COM ")
        assertNotNull(cached)
        assertEquals("example.com", cached!!.registrableDomain)
        assertEquals("IANA", cached.registrar)
        assertEquals(1, cacheService.size())
    }

    @Test
    fun testGetWithSlidingTtl() {
        val dto = DomainInfoDto(
            "test.com", "test.com", "2020-01-01", 1000L, false, "Test Registrar", null
        )

        // 100ms の短い TTL で保存
        cacheService.put("test.com", dto, Duration.ofMillis(100))

        // 50ms 後にアクセスし、TTL を 500ms にスライディング延長
        Thread.sleep(50)
        val extended = cacheService.get("test.com", Duration.ofMillis(500))
        assertNotNull(extended)

        // 最初の 100ms 経過後（計120ms）でも、スライディング延長されているため取得可能
        Thread.sleep(70)
        assertNotNull(cacheService.get("test.com"))
    }

    @Test
    fun testExpiredEntry() {
        val dto = DomainInfoDto(
            "exp.com", "exp.com", "2020-01-01", 1000L, false, "Test Registrar", null
        )

        // 50ms で期限切れになるTTL
        cacheService.put("exp.com", dto, Duration.ofMillis(50))
        assertEquals(1, cacheService.size())

        Thread.sleep(80)

        // 期限切れ後は null になり、ストアからも削除される
        assertNull(cacheService.get("exp.com"))
        assertEquals(0, cacheService.size())
    }

    @Test
    fun testEvict() {
        val dto1 = DomainInfoDto("a.com", "a.com", null, null, false, null, null)
        val dto2 = DomainInfoDto("b.com", "b.com", null, null, false, null, null)

        cacheService.put("a.com", dto1)
        cacheService.put("b.com", dto2)
        assertEquals(2, cacheService.size())

        cacheService.evict("a.com")
        assertNull(cacheService.get("a.com"))
        assertNotNull(cacheService.get("b.com"))
        assertEquals(1, cacheService.size())
    }

    @Test
    fun testClear() {
        val dto = DomainInfoDto("a.com", "a.com", null, null, false, null, null)
        cacheService.put("a.com", dto)
        assertEquals(1, cacheService.size())

        cacheService.clear()
        assertEquals(0, cacheService.size())
        assertNull(cacheService.get("a.com"))
    }

    @Test
    fun testMaxCacheEntriesCleanup() {
        // 期限切れのエントリを大量に入れる
        for (i in 0 until InMemoryDomainInfoCacheService.MAX_CACHE_ENTRIES) {
            val dto = DomainInfoDto("d$i.com", "d$i.com", null, null, false, null, null)
            // 期限切れ（1ms）
            cacheService.put("d$i.com", dto, Duration.ofMillis(1))
        }

        try {
            Thread.sleep(10)
        } catch (_: InterruptedException) {
        }

        // MAX_CACHE_ENTRIES 以上の新しいエントリを追加すると、期限切れが自動削除される
        val newDto = DomainInfoDto("new.com", "new.com", null, null, false, null, null)
        cacheService.put("new.com", newDto, Duration.ofHours(1))

        assertNotNull(cacheService.get("new.com"))
        assertTrue(cacheService.size() <= InMemoryDomainInfoCacheService.MAX_CACHE_ENTRIES)
    }
}
