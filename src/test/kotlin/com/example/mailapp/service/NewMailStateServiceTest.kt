package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.anyString
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.core.HashOperations
import org.springframework.data.redis.core.SetOperations
import org.springframework.data.redis.core.StringRedisTemplate
import java.time.Duration

@ExtendWith(MockitoExtension::class)
internal class NewMailStateServiceTest {

    @Mock
    private lateinit var stringRedisTemplate: StringRedisTemplate

    @Mock
    private lateinit var hashOps: HashOperations<String, String, String>

    @Mock
    private lateinit var setOps: SetOperations<String, String>

    @Test
    fun `in-memory evaluates external new mail excluding own moved uids`() {
        val service = NewMailStateService(null)
        val accountKey = "default:user@example.com"

        // 初回ベースライン登録
        val initial = service.evaluateAndAdvanceUidNext(
            accountKey,
            listOf(
                FolderDto("INBOX", "INBOX", true, 10, 1, 100L, FolderRole.INBOX),
                FolderDto("Work", "Work", true, 5, 0, 50L, FolderRole.OTHER)
            )
        )
        assertEquals(listOf(0, 0), initial.map { it.recentCount })

        // 自身で Work へ UID 50 を移動（その後外部から UID 51 が到着して uidNext=52 になる想定）
        service.recordMovedDestUids(accountKey, "Work", listOf(50L))

        val next = service.evaluateAndAdvanceUidNext(
            accountKey,
            listOf(
                FolderDto("INBOX", "INBOX", true, 12, 3, 102L, FolderRole.INBOX),
                FolderDto("Work", "Work", true, 7, 1, 52L, FolderRole.OTHER)
            )
        )
        assertEquals(2, next[0].recentCount)
        assertEquals(1, next[1].recentCount)
    }

    @Test
    fun `skips recording moved uids for excluded role folders`() {
        `when`(stringRedisTemplate.opsForHash<String, String>()).thenReturn(hashOps)
        `when`(hashOps.entries("mail:newstate:uidnext:default:user@example.com")).thenReturn(emptyMap())
        `when`(hashOps.get("mail:newstate:uidnext:default:user@example.com", "Deleted Items")).thenReturn("-1")

        val service = NewMailStateService(stringRedisTemplate)
        val accountKey = "default:user@example.com"

        // Trash ロール（名前からは判定できない名前）をベースライン評価で記録
        service.evaluateAndAdvanceUidNext(
            accountKey,
            listOf(
                FolderDto("Deleted Items", "Deleted Items", true, 3, 0, 30L, FolderRole.TRASH)
            )
        )

        // 名前から ARCHIVE と分かるフォルダー、および EXCLUDED_MARKER が記録済みの Trash フォルダーへの移動
        service.recordMovedDestUids(accountKey, "Archive", listOf(10L))
        service.recordMovedDestUids(accountKey, "Deleted Items", listOf(31L))

        verify(stringRedisTemplate, never()).opsForSet()
        verify(stringRedisTemplate).delete("mail:newstate:moved:default:user@example.com:Deleted Items")
    }

    @Test
    fun `uses separate TTLs for uidnext (30d) and moved (1h)`() {
        `when`(stringRedisTemplate.opsForHash<String, String>()).thenReturn(hashOps)
        `when`(stringRedisTemplate.opsForSet()).thenReturn(setOps)
        `when`(hashOps.entries("mail:newstate:uidnext:default:user@example.com")).thenReturn(emptyMap())
        `when`(hashOps.get("mail:newstate:uidnext:default:user@example.com", "Work")).thenReturn("50")

        val service = NewMailStateService(stringRedisTemplate)
        val accountKey = "default:user@example.com"

        service.evaluateAndAdvanceUidNext(
            accountKey,
            listOf(FolderDto("Work", "Work", true, 5, 0, 50L, FolderRole.OTHER))
        )
        verify(stringRedisTemplate).expire("mail:newstate:uidnext:default:user@example.com", Duration.ofDays(30))

        service.recordMovedDestUids(accountKey, "Work", listOf(50L, 51L))
        verify(setOps).add("mail:newstate:moved:default:user@example.com:Work", "50", "51")
        verify(stringRedisTemplate).expire("mail:newstate:moved:default:user@example.com:Work", Duration.ofHours(1))
        verify(stringRedisTemplate, never()).delete(anyString())
    }

    @Test
    fun `rethrows exception when redis read fails so baseline is not overwritten`() {
        `when`(stringRedisTemplate.opsForHash<String, String>()).thenReturn(hashOps)
        `when`(hashOps.entries("mail:newstate:uidnext:default:user@example.com"))
            .thenThrow(RuntimeException("LOADING Redis is loading the dataset in memory"))

        val service = NewMailStateService(stringRedisTemplate)
        val accountKey = "default:user@example.com"

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException::class.java) {
            service.evaluateUidNext(
                accountKey,
                listOf(FolderDto("INBOX", "INBOX", true, 10, 2, 105L, FolderRole.INBOX))
            )
        }
        verify(hashOps, never()).putAll(anyString(), org.mockito.ArgumentMatchers.anyMap())
    }
}
