package com.example.mailapp.service.cache

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによるメールアカウント Vault 保存実装（cache.type=in-memory 時）。
 * スライディング TTL（app.vault.ttl）を適用する。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryMailAccountVaultRepository private constructor(
    private val vaultTtl: Duration,
    private val clock: () -> Long
) : MailAccountVaultRepository {

    @Autowired
    constructor(
        @Value("\${app.vault.ttl:30d}") vaultTtl: Duration = Duration.ofDays(30)
    ) : this(vaultTtl, System::currentTimeMillis)

    private class Entry(
        val blob: String,
        val expiresAtMs: Long
    )

    private val store = ConcurrentHashMap<String, Entry>()

    override fun get(appUserId: String): String? {
        if (appUserId.isBlank()) return null
        val entry = store[appUserId] ?: return null
        if (isExpired(entry)) {
            store.remove(appUserId, entry)
            return null
        }
        return entry.blob
    }

    override fun put(appUserId: String, encryptedBlob: String) {
        if (appUserId.isBlank()) return
        if (store.size >= PRUNE_THRESHOLD) {
            store.entries.removeIf { isExpired(it.value) }
        }
        store[appUserId] = Entry(encryptedBlob, computeExpiresAt())
    }

    override fun refreshTtl(appUserId: String) {
        if (appUserId.isBlank() || vaultTtl.isZero || vaultTtl.isNegative) return
        store.computeIfPresent(appUserId) { _, cur ->
            if (isExpired(cur)) null else Entry(cur.blob, computeExpiresAt())
        }
    }

    override fun delete(appUserId: String) {
        if (appUserId.isBlank()) return
        store.remove(appUserId)
    }

    private fun computeExpiresAt(): Long =
        if (!vaultTtl.isZero && !vaultTtl.isNegative) clock() + vaultTtl.toMillis() else Long.MAX_VALUE

    private fun isExpired(entry: Entry): Boolean = clock() > entry.expiresAtMs

    internal companion object {
        private const val PRUNE_THRESHOLD = 1000

        fun withClock(vaultTtl: Duration, clock: () -> Long): InMemoryMailAccountVaultRepository =
            InMemoryMailAccountVaultRepository(vaultTtl, clock)
    }
}
