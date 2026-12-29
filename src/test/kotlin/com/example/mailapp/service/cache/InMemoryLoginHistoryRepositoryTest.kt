package com.example.mailapp.service.cache

import com.example.mailapp.dto.LoginHistoryEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration

internal class InMemoryLoginHistoryRepositoryTest {

    @Test
    @DisplayName("record / findRecent は新しい順で返し、アカウントキーごとに分離される")
    fun recordsAndFindsRecentPerAccount() {
        val repo = InMemoryLoginHistoryRepository(Duration.ofDays(90), 100)
        val now = System.currentTimeMillis()
        repo.record("default:alice@example.com", LoginHistoryEntry(id = "1", timestamp = now - 2000, success = true))
        repo.record("default:alice@example.com", LoginHistoryEntry(id = "2", timestamp = now - 1000, success = false, reason = "認証失敗"))
        repo.record("default:bob@example.com", LoginHistoryEntry(id = "3", timestamp = now, success = true))

        val aliceEntries = repo.findRecent("default:alice@example.com")
        assertEquals(2, aliceEntries.size)
        assertEquals("2", aliceEntries[0].id)
        assertEquals("1", aliceEntries[1].id)

        val bobEntries = repo.findRecent("default:bob@example.com")
        assertEquals(1, bobEntries.size)
        assertEquals("3", bobEntries[0].id)
        assertEquals(90L, repo.ttlDays())
        assertEquals("in-memory", repo.storageType())
    }

    @Test
    @DisplayName("90日を超過したエントリと上限件数超過分は削除される")
    fun prunesExpiredAndExcessEntries() {
        val repo = InMemoryLoginHistoryRepository(Duration.ofDays(90), 2)
        val now = System.currentTimeMillis()
        val ninetyOneDaysAgo = now - Duration.ofDays(91).toMillis()

        repo.record("k1", LoginHistoryEntry(id = "old", timestamp = ninetyOneDaysAgo, success = true))
        repo.record("k1", LoginHistoryEntry(id = "e1", timestamp = now - 3000, success = true))
        repo.record("k1", LoginHistoryEntry(id = "e2", timestamp = now - 2000, success = true))
        repo.record("k1", LoginHistoryEntry(id = "e3", timestamp = now - 1000, success = true))

        val entries = repo.findRecent("k1")
        assertEquals(2, entries.size)
        assertEquals(listOf("e3", "e2"), entries.map { it.id })
        assertTrue(entries.none { it.id == "old" })
    }
}
