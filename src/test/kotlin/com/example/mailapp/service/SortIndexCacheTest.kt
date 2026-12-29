package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.service.cache.InMemorySortIndexCacheService
import com.example.mailapp.service.cache.RedisSortIndexCacheService
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.redis.core.Cursor
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.ScanOptions
import java.time.Duration

internal class SortIndexCacheTest {

    @Test
    @DisplayName("FolderSortCache のシリアライズ/デシリアライズおよびプロパティ検証")
    fun testFolderSortCacheSerialization() {
        val seqs = intArrayOf(10, 9, 8, 7)
        val cache = ImapMailService.FolderSortCache(
            123456789L, 4, "date", seqs
        )

        assertEquals(123456789L, cache.timestamp)
        assertEquals(4, cache.messageCount)
        assertEquals("date", cache.sortKey)
        assertArrayEquals(seqs, cache.sortedSeqNumbers)

        val mapper = JsonMapper.builder().findAndAddModules().build()
        val json = mapper.writeValueAsString(cache)
        val deserialized = mapper.readValue(json, ImapMailService.FolderSortCache::class.java)

        assertEquals(cache.timestamp, deserialized.timestamp)
        assertEquals(cache.messageCount, deserialized.messageCount)
        assertEquals(cache.sortKey, deserialized.sortKey)
        assertArrayEquals(cache.sortedSeqNumbers, deserialized.sortedSeqNumbers)
    }

    @Test
    @DisplayName("TTLデフォルト値（120秒）の確認")
    fun testDefaultTtl() {
        val props = ImapProperties()
        val service = createImapMailService(props)
        assertEquals(Duration.ofSeconds(120), service.sortCacheTtl)
    }

    @Test
    @DisplayName("evictSortCache 呼び出し時に Redis のキーが scan および unlink されることの検証")
    @Suppress("UNCHECKED_CAST")
    fun testEvictSortCacheWithRedis() {
        val props = ImapProperties()
        val mockRedis = mock(RedisTemplate::class.java) as RedisTemplate<String, Any>
        val mockCursor = mock(Cursor::class.java) as Cursor<String>

        `when`(mockCursor.hasNext()).thenReturn(true, true, false)
        `when`(mockCursor.next()).thenReturn(
            "mail:sort:user@example.com:inbox:date",
            "mail:sort:user@example.com:inbox:arrival"
        )
        `when`(mockRedis.scan(any(ScanOptions::class.java))).thenReturn(mockCursor)

        val sortSupport = ImapSortSupport(
            props,
            RedisSortIndexCacheService(mockRedis, JsonMapper.builder().findAndAddModules().build(), Duration.ofSeconds(120)),
            Duration.ofSeconds(120)
        )

        sortSupport.evictSortCache("user@example.com", "INBOX")

        val scanOptionsCaptor = ArgumentCaptor.forClass(ScanOptions::class.java)
        verify(mockRedis).scan(scanOptionsCaptor.capture())
        val options = scanOptionsCaptor.value
        assertTrue(options.toOptionString().contains("mail:sort:user@example.com:inbox:*"))

        val unlinkCaptor = ArgumentCaptor.forClass(Collection::class.java) as ArgumentCaptor<Collection<String>>
        verify(mockRedis).unlink(unlinkCaptor.capture())
        assertTrue(unlinkCaptor.value.contains("mail:sort:user@example.com:inbox:date"))
        assertTrue(unlinkCaptor.value.contains("mail:sort:user@example.com:inbox:arrival"))
    }

    @Test
    @DisplayName("evictSortCache で引数が null の場合は例外を投げずスキップすること")
    fun testEvictSortCacheNullHandling() {
        val props = ImapProperties()
        val sortSupport = ImapSortSupport(props, InMemorySortIndexCacheService(), Duration.ofSeconds(120))
        assertDoesNotThrow { sortSupport.evictSortCache(null, "INBOX") }
        assertDoesNotThrow { sortSupport.evictSortCache("user@example.com", null) }
    }

    @Test
    @DisplayName("InMemorySortIndexCacheService で messageCount が同数でも uidValidity または uidNext が変化したらキャッシュ無効化されること")
    fun testInMemorySortCacheUidValidityAndUidNextValidation() {
        val cacheService = InMemorySortIndexCacheService(Duration.ofSeconds(120))
        val seqs = intArrayOf(10, 9, 8)

        cacheService.put("user@example.com", "INBOX", "arrival", 100, 1L, 101L, seqs, Duration.ofSeconds(120))

        // 完全一致時はキャッシュヒット
        assertArrayEquals(seqs, cacheService.get("user@example.com", "INBOX", "arrival", 100, 1L, 101L))

        // 1通削除+1通新着などで messageCount=100 のまま uidNext が 102L に変化した場合はキャッシュミス
        assertNull(cacheService.get("user@example.com", "INBOX", "arrival", 100, 1L, 102L))

        // 再登録後、uidValidity が変化した場合もキャッシュミス
        cacheService.put("user@example.com", "INBOX", "arrival", 100, 1L, 102L, seqs, Duration.ofSeconds(120))
        assertNull(cacheService.get("user@example.com", "INBOX", "arrival", 100, 2L, 102L))
    }

    @Test
    @DisplayName("ImapProperties の sortWindowSize / searchSortWindowSize デフォルト値が 5000 であること")
    fun testImapPropertiesSearchSortWindowSizeDefault() {
        val props = ImapProperties()
        assertEquals(5000, props.sortWindowSize)
        assertEquals(5000, props.searchSortWindowSize)
    }
}
