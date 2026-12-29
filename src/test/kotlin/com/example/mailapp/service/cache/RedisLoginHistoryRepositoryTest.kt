package com.example.mailapp.service.cache

import com.example.mailapp.dto.LoginHistoryEntry
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ZSetOperations
import java.time.Duration

@ExtendWith(MockitoExtension::class)
internal class RedisLoginHistoryRepositoryTest {

    @Mock
    private lateinit var stringRedisTemplate: StringRedisTemplate

    @Mock
    private lateinit var zSetOperations: ZSetOperations<String, String>

    private lateinit var objectMapper: ObjectMapper
    private lateinit var repository: RedisLoginHistoryRepository

    @BeforeEach
    fun setUp() {
        objectMapper = JsonMapper.builder().findAndAddModules().build()
        repository = RedisLoginHistoryRepository(stringRedisTemplate, objectMapper, Duration.ofDays(90), 100)
    }

    @Test
    @DisplayName("record は ZSET に追加し 90日超過分削除・TTL 90日設定を行う")
    fun recordStoresInZSetWithTtlAndPrunes() {
        `when`(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations)
        `when`(zSetOperations.zCard("mail:login-history:default:user@example.com")).thenReturn(1L)

        val now = 1_700_000_000_000L
        val entry = LoginHistoryEntry(id = "id-1", timestamp = now, success = true, authType = "PASSWORD", ipAddress = "127.0.0.1")
        val json = objectMapper.writeValueAsString(entry)

        repository.record("default:user@example.com", entry)

        verify(zSetOperations).add("mail:login-history:default:user@example.com", json, now.toDouble())
        val expectedCutoff = (now - Duration.ofDays(90).toMillis()).toDouble()
        verify(zSetOperations).removeRangeByScore("mail:login-history:default:user@example.com", Double.NEGATIVE_INFINITY, expectedCutoff)
        verify(stringRedisTemplate).expire("mail:login-history:default:user@example.com", Duration.ofDays(90))
        assertEquals(90L, repository.ttlDays())
        assertEquals("redis", repository.storageType())
    }

    @Test
    @DisplayName("findRecent は ZSET から新しい順にデシリアライズして返す")
    fun findRecentReturnsDeserializedEntries() {
        `when`(stringRedisTemplate.opsForZSet()).thenReturn(zSetOperations)
        val e1 = LoginHistoryEntry(id = "id-2", timestamp = System.currentTimeMillis(), success = false, reason = "認証失敗")
        val json = objectMapper.writeValueAsString(e1)
        `when`(
            zSetOperations.reverseRangeByScore(
                org.mockito.ArgumentMatchers.eq("mail:login-history:app:keycloak:sub1"),
                org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.eq(Double.POSITIVE_INFINITY),
                org.mockito.ArgumentMatchers.eq(0L),
                org.mockito.ArgumentMatchers.eq(100L)
            )
        ).thenReturn(linkedSetOf(json))

        val result = repository.findRecent("app:keycloak:sub1", 100)
        assertEquals(1, result.size)
        assertEquals("id-2", result[0].id)
        assertEquals("認証失敗", result[0].reason)
    }

    @Test
    @DisplayName("Redis 例外時も record / findRecent は例外を外へ投げない")
    fun gracefulDegradationOnRedisFailure() {
        `when`(stringRedisTemplate.opsForZSet()).thenThrow(RedisConnectionFailureException("down"))

        assertDoesNotThrow {
            repository.record("default:u@example.com", LoginHistoryEntry(id = "x", timestamp = System.currentTimeMillis()))
        }
        val list = repository.findRecent("default:u@example.com")
        assertTrue(list.isEmpty())
    }
}
