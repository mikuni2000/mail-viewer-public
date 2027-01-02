package com.example.mailapp.service.cache

import com.example.mailapp.dto.DomainInfoDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.any
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.Cursor
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.ScanOptions
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration

@ExtendWith(MockitoExtension::class)
internal class RedisDomainInfoCacheServiceTest {

    @Mock
    private lateinit var redisTemplate: RedisTemplate<String, Any>

    @Mock
    private lateinit var valueOperations: ValueOperations<String, Any>

    private lateinit var objectMapper: ObjectMapper
    private lateinit var cacheService: RedisDomainInfoCacheService

    @BeforeEach
    fun setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build()
        cacheService = RedisDomainInfoCacheService(redisTemplate, objectMapper, Duration.ofHours(6))
    }

    private fun createDomainInfo(domain: String): DomainInfoDto {
        return DomainInfoDto(
            domain, domain, "2000-01-01T00:00:00Z",
            8000L, false, "Example Registrar", null
        )
    }

    @Test
    @DisplayName("get - domain:info:{domain} から取得できること")
    fun testGet() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val info = createDomainInfo("example.com")
        `when`(valueOperations.get("domain:info:example.com")).thenReturn(info)

        val result = cacheService.get("example.com")

        assertNotNull(result)
        assertEquals("example.com", result!!.domain)
        verify(valueOperations).get("domain:info:example.com")
    }

    @Test
    @DisplayName("get(slidingTtl) - スライディングTTL付きで取得できること")
    fun testGetWithSlidingTtl() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val info = createDomainInfo("example.com")
        val ttl = Duration.ofHours(12)
        `when`(valueOperations.getAndExpire("domain:info:example.com", ttl)).thenReturn(info)

        val result = cacheService.get("example.com", ttl)

        assertNotNull(result)
        assertEquals("example.com", result!!.domain)
        verify(valueOperations).getAndExpire("domain:info:example.com", ttl)
    }

    @Test
    @DisplayName("put - 指定TTLで保存できること")
    fun testPut() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val info = createDomainInfo("example.com")
        val ttl = Duration.ofHours(24)

        cacheService.put("example.com", info, ttl)

        verify(valueOperations).set("domain:info:example.com", info, ttl)
    }

    @Test
    @DisplayName("evict - 指定ドメインのキーが削除されること")
    fun testEvict() {
        cacheService.evict("example.com")

        verify(redisTemplate).delete("domain:info:example.com")
    }

    @Test
    @DisplayName("clear - domain:info:* の全キーが非ブロッキング走査(SCAN)で削除(UNLINK)されること")
    fun testClear() {
        val keys = setOf("domain:info:example.com", "domain:info:test.org")
        @Suppress("UNCHECKED_CAST")
        val cursor = mock(Cursor::class.java) as Cursor<String>
        val iter = keys.iterator()
        `when`(cursor.hasNext()).thenAnswer { iter.hasNext() }
        `when`(cursor.next()).thenAnswer { iter.next() }
        `when`(redisTemplate.scan(any(ScanOptions::class.java))).thenReturn(cursor)

        cacheService.clear()

        verify(redisTemplate).scan(any(ScanOptions::class.java))
        verify(redisTemplate).unlink(keys)
    }

    @Test
    @DisplayName("Redis 通信エラー発生時も例外をスローせず安全にキャッシュミス（null）へフォールバックすること")
    fun testGracefulDegradationOnRedisFailure() {
        `when`(redisTemplate.opsForValue()).thenThrow(RedisConnectionFailureException("Redis down"))
        doThrow(RedisConnectionFailureException("Redis down")).`when`(redisTemplate).delete(anyString())

        assertNull(cacheService.get("example.com"))
        assertDoesNotThrow { cacheService.put("example.com", createDomainInfo("example.com")) }
        assertDoesNotThrow { cacheService.evict("example.com") }
    }
}
