package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.InMemoryNewMailStateStore
import com.example.mailapp.service.cache.RedisNewMailStateStore
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.HashOperations
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration

@ExtendWith(MockitoExtension::class)
internal class NewMailStateServiceTest {

    @Mock
    private lateinit var stringRedisTemplate: StringRedisTemplate

    @Mock
    private lateinit var hashOps: HashOperations<String, String, String>

    private val accountKey = "default:user@example.com"
    private val redisKey = "mail:newstate:uidnext:default:user@example.com"

    /** 未読件数の問い合わせに渡された範囲 */
    private val queriedRanges = mutableListOf<Pair<Long, Long>>()

    private fun folders(inboxUidNext: Long, inboxUnread: Int = 5) = listOf(
        FolderDto("INBOX", "INBOX", true, 10, inboxUnread, inboxUidNext, FolderRole.INBOX),
        FolderDto("Work", "Work", true, 5, 1, null, FolderRole.OTHER)
    )

    /** 確認して位置を進め、受信箱の新着件数を返す */
    private fun NewMailStateService.check(uidNext: Long, unread: Int = 5, unseenInRange: Int = 0): Int? {
        val evaluation = evaluate(accountKey, folders(uidNext, unread)) { from, to ->
            queriedRanges.add(from to to)
            unseenInRange
        }
        evaluation.commit()
        assertNull(evaluation.folders[1].recentCount, "受信箱以外は新着として扱わない")
        return evaluation.folders[0].recentCount
    }

    @Test
    fun `counts only unseen mail that arrived after the previous check, once`() {
        val service = NewMailStateService()

        assertEquals(0, service.check(100L), "初回は基準を保存するだけ")
        assertEquals(2, service.check(103L, unseenInRange = 2))
        assertEquals(0, service.check(103L), "同じ未読は繰り返し数えない")
        assertEquals(listOf(100L to 102L), queriedRanges, "候補がないときは問い合わせない")
    }

    @Test
    fun `mail read or removed elsewhere is not new`() {
        val service = NewMailStateService()
        service.check(100L)

        assertEquals(0, service.check(102L, unseenInRange = 0))
        assertEquals(1, queriedRanges.size)

        assertEquals(0, service.check(105L, unread = 0))
        assertEquals(1, queriedRanges.size, "未読がなければ問い合わせない")
    }

    @Test
    fun `position does not advance when query fails or response is not committed`() {
        val service = NewMailStateService()
        service.check(100L)

        val failed = service.evaluate(accountKey, folders(102L)) { _, _ -> throw IllegalStateException("down") }
        failed.commit()
        assertNull(failed.folders[0].recentCount)

        // 応答を送れず commit されなかった場合
        service.evaluate(accountKey, folders(102L)) { _, _ -> 2 }

        assertEquals(3, service.check(103L, unseenInRange = 3))
        assertEquals(listOf(100L to 102L), queriedRanges)
    }

    @Test
    fun `position does not advance when redis read fails`() {
        `when`(stringRedisTemplate.opsForHash<String, String>()).thenReturn(hashOps)
        `when`(hashOps.get(redisKey, "INBOX")).thenThrow(RuntimeException("LOADING Redis is loading the dataset in memory"))
        val service = NewMailStateService(RedisNewMailStateStore(stringRedisTemplate))

        assertNull(service.check(105L))

        verify(hashOps, never()).put(redisKey, "INBOX", "105")
    }

    @Test
    fun `redis store keeps position for a year and tolerates write failure`() {
        `when`(stringRedisTemplate.opsForHash<String, String>()).thenReturn(hashOps)
        `when`(hashOps.get(redisKey, "INBOX")).thenReturn("100")
        val service = NewMailStateService(RedisNewMailStateStore(stringRedisTemplate))

        assertEquals(1, service.check(101L, unseenInRange = 1))
        verify(hashOps).put(redisKey, "INBOX", "101")
        verify(stringRedisTemplate).expire(redisKey, Duration.ofDays(365))

        doThrow(RedisConnectionFailureException("down")).`when`(hashOps).put(redisKey, "INBOX", "102")
        assertDoesNotThrow { service.check(102L) }
    }

    @Test
    fun `in-memory store expires position after ttl`() {
        var nowMs = 1_000L
        val store = InMemoryNewMailStateStore.withClock { nowMs }
        store.saveInboxUidNext(accountKey, 100L, NewMailStateService.UID_NEXT_TTL)

        nowMs += Duration.ofDays(365).toMillis()
        assertEquals(100L, store.loadInboxUidNext(accountKey))
        nowMs += 1L
        assertNull(store.loadInboxUidNext(accountKey))
    }
}
