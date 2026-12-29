package com.example.mailapp.service.cache

import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FromHeaderDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.Cursor
import org.springframework.data.redis.core.RedisOperations
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.ScanOptions
import org.springframework.data.redis.core.SessionCallback
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration

@ExtendWith(MockitoExtension::class)
internal class RedisHeaderCacheServiceTest {

    @Mock
    private lateinit var redisTemplate: RedisTemplate<String, Any>

    @Mock
    private lateinit var valueOperations: ValueOperations<String, Any>

    @Mock
    private lateinit var pipelinedOperations: RedisOperations<Any, Any>

    @Mock
    private lateinit var pipelinedValueOps: ValueOperations<Any, Any>

    private lateinit var objectMapper: ObjectMapper
    private lateinit var cacheService: RedisHeaderCacheService

    @BeforeEach
    fun setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build()
        cacheService = RedisHeaderCacheService(redisTemplate, objectMapper, Duration.ofDays(14))
    }

    private fun createHeader(uid: Long, subject: String): CachedHeaderDto {
        val from = FromHeaderDto("Sender", "sender@example.com", "example.com", "Sender <sender@example.com>")
        return CachedHeaderDto(
            uid, subject, from, "to@example.com", "2026/11/08 12:00:00",
            false, null, null, "From: ...\n"
        )
    }

    @Test
    @DisplayName("get - キー規則 mail:header:v2:{username}:{folder}:{uidValidity}:{uid} で取得できること")
    fun testGet() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val header = createHeader(100L, "Test Subject")
        `when`(valueOperations.get("mail:header:v2:user1:INBOX:1000:100")).thenReturn(header)

        val result = cacheService.get("user1", "INBOX", 1000L, 100L)

        assertNotNull(result)
        assertEquals("Test Subject", result!!.subject)
        verify(valueOperations).get("mail:header:v2:user1:INBOX:1000:100")
    }

    @Test
    @DisplayName("get(slidingTtl) - UIDVALIDITYおよびスライディングTTL付きで取得できること")
    fun testGetWithSlidingTtl() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val header = createHeader(100L, "Test Subject")
        val ttl = Duration.ofMinutes(15)
        `when`(valueOperations.getAndExpire("mail:header:v2:user1:INBOX:1000:100", ttl)).thenReturn(header)

        val result = cacheService.get("user1", "INBOX", 1000L, 100L, ttl)

        assertNotNull(result)
        assertEquals("Test Subject", result!!.subject)
        verify(valueOperations).getAndExpire("mail:header:v2:user1:INBOX:1000:100", ttl)
    }

    @Test
    @DisplayName("put - UIDVALIDITYを含めたキーと指定TTLでRedisに保存されること")
    fun testPut() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val header = createHeader(200L, "Put Subject")
        val ttl = Duration.ofHours(1)

        cacheService.put("user1", "Sent", 500L, 200L, header, ttl)

        verify(valueOperations).set("mail:header:v2:user1:Sent:500:200", header, ttl)
    }

    @Test
    @DisplayName("getBatch - パイプライン経由でUIDVALIDITYを含めて一括取得できること")
    @Suppress("UNCHECKED_CAST")
    fun testGetBatch() {
        val h1 = createHeader(1L, "Header 1")
        val h2 = createHeader(2L, "Header 2")

        `when`(redisTemplate.executePipelined(any(SessionCallback::class.java))).thenAnswer { invocation ->
            val callback = invocation.getArgument<SessionCallback<*>>(0)
            `when`(pipelinedOperations.opsForValue()).thenReturn(pipelinedValueOps)
            callback.execute(pipelinedOperations)
            listOf(h1, h2)
        }

        val batch = cacheService.getBatch("user1", "INBOX", 1000L, listOf(1L, 2L), Duration.ofMinutes(10))

        assertEquals(2, batch.size)
        assertEquals("Header 1", batch[1L]?.subject)
        assertEquals("Header 2", batch[2L]?.subject)
        verify(pipelinedValueOps).getAndExpire("mail:header:v2:user1:INBOX:1000:1", Duration.ofMinutes(10))
        verify(pipelinedValueOps).getAndExpire("mail:header:v2:user1:INBOX:1000:2", Duration.ofMinutes(10))
    }

    @Test
    @DisplayName("putBatch - パイプライン経由でUIDVALIDITYを含めて一括保存できること")
    @Suppress("UNCHECKED_CAST")
    fun testPutBatch() {
        val h1 = createHeader(1L, "H1")
        val h2 = createHeader(2L, "H2")

        `when`(redisTemplate.executePipelined(any(SessionCallback::class.java))).thenAnswer { invocation ->
            val callback = invocation.getArgument<SessionCallback<*>>(0)
            `when`(pipelinedOperations.opsForValue()).thenReturn(pipelinedValueOps)
            callback.execute(pipelinedOperations)
            emptyList<Any>()
        }

        cacheService.putBatch("user1", "INBOX", 1000L, mapOf(1L to h1, 2L to h2), Duration.ofMinutes(20))

        verify(pipelinedValueOps).set("mail:header:v2:user1:INBOX:1000:1", h1, Duration.ofMinutes(20))
        verify(pipelinedValueOps).set("mail:header:v2:user1:INBOX:1000:2", h2, Duration.ofMinutes(20))
    }

    @Suppress("UNCHECKED_CAST")
    private fun mockCursor(keys: Set<String>): Cursor<String> {
        val cursor = mock(Cursor::class.java) as Cursor<String>
        val iter = keys.iterator()
        `when`(cursor.hasNext()).thenAnswer { iter.hasNext() }
        `when`(cursor.next()).thenAnswer { iter.next() }
        return cursor
    }

    @Test
    @DisplayName("evictFolder - 該当フォルダー配下の全UIDVALIDITY世代のキーが非ブロッキング走査(SCAN)で削除(UNLINK)されること")
    fun testEvictFolder() {
        val keys = setOf("mail:header:v2:user1:INBOX:1000:1", "mail:header:v2:user1:INBOX:2000:2")
        val cursor = mockCursor(keys)
        `when`(redisTemplate.scan(any(ScanOptions::class.java))).thenReturn(cursor)

        cacheService.evictFolder("user1", "INBOX")

        verify(redisTemplate).scan(any(ScanOptions::class.java))
        verify(redisTemplate).unlink(keys)
    }

    @Test
    @DisplayName("evictUser - 該当ユーザーの全キーが非ブロッキング走査(SCAN)で削除(UNLINK)されること")
    fun testEvictUser() {
        val keys = setOf("mail:header:v2:user1:INBOX:1000:1", "mail:header:v2:user1:Sent:500:2")
        val cursor = mockCursor(keys)
        `when`(redisTemplate.scan(any(ScanOptions::class.java))).thenReturn(cursor)

        cacheService.evictUser("user1")

        verify(redisTemplate).scan(any(ScanOptions::class.java))
        verify(redisTemplate).unlink(keys)
    }

    @Test
    @DisplayName("clear - mail:header:v2:* の全キーが非ブロッキング走査(SCAN)で削除(UNLINK)されること")
    fun testClear() {
        val keys = setOf("mail:header:v2:user1:INBOX:1000:1", "mail:header:v2:user2:INBOX:1000:1")
        val cursor = mockCursor(keys)
        `when`(redisTemplate.scan(any(ScanOptions::class.java))).thenReturn(cursor)

        cacheService.clear()

        verify(redisTemplate).scan(any(ScanOptions::class.java))
        verify(redisTemplate).unlink(keys)
    }

    @Test
    @DisplayName("互換用オーバーロード（uidValidity省略時）は uidValidity=0 としてキー生成されること")
    fun testBackwardCompatibleOverloads() {
        `when`(redisTemplate.opsForValue()).thenReturn(valueOperations)
        val header = createHeader(100L, "Test Subject")
        `when`(valueOperations.get("mail:header:v2:user1:INBOX:0:100")).thenReturn(header)

        val result = cacheService.get("user1", "INBOX", 100L)

        assertNotNull(result)
        verify(valueOperations).get("mail:header:v2:user1:INBOX:0:100")
    }

    @Test
    @DisplayName("Redis 通信エラー発生時も例外をスローせず安全にキャッシュミス（null / 空Map）へフォールバックすること")
    @Suppress("UNCHECKED_CAST")
    fun testGracefulDegradationOnRedisFailure() {
        `when`(redisTemplate.opsForValue()).thenThrow(RedisConnectionFailureException("Redis down"))
        `when`(redisTemplate.executePipelined(any(SessionCallback::class.java)))
            .thenThrow(RedisConnectionFailureException("Redis down"))
        `when`(redisTemplate.scan(any(ScanOptions::class.java)))
            .thenThrow(RedisConnectionFailureException("Redis down"))

        assertNull(cacheService.get("user1", "INBOX", 1000L, 100L))
        assertTrue(cacheService.getBatch("user1", "INBOX", 1000L, listOf(1L, 2L)).isEmpty())
        assertDoesNotThrow { cacheService.put("user1", "INBOX", 1000L, 100L, createHeader(100L, "Subj")) }
        assertDoesNotThrow { cacheService.putBatch("user1", "INBOX", 1000L, mapOf(1L to createHeader(1L, "H1"))) }
        assertDoesNotThrow { cacheService.evictFolder("user1", "INBOX") }
    }
}
