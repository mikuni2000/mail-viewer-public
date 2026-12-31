package com.example.mailapp.service.cache

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによる OIDC セッション対応付け・失効マーク保管実装（cache.type=in-memory 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryOidcSessionStore private constructor(
    private val clock: () -> Long
) : OidcSessionStore {

    @Autowired
    constructor() : this(System::currentTimeMillis)

    private class TimedSet(
        val ids: MutableSet<String>,
        @Volatile var expiresAtMs: Long
    )

    private class TimedLong(
        val value: Long,
        val expiresAtMs: Long
    )

    private val mappings = ConcurrentHashMap<String, TimedSet>()
    private val revoked = ConcurrentHashMap<String, TimedLong>()

    override fun addMapping(key: String, sessionId: String, ttl: Duration) {
        if (key.isBlank() || sessionId.isBlank()) return
        if (mappings.size >= PRUNE_THRESHOLD) {
            mappings.entries.removeIf { isExpired(it.value.expiresAtMs) }
        }
        mappings.compute(key) { _, cur ->
            val expiresAt = computeExpiresAt(ttl)
            if (cur == null || isExpired(cur.expiresAtMs)) {
                TimedSet(ConcurrentHashMap.newKeySet<String>().apply { add(sessionId) }, expiresAt)
            } else {
                cur.ids.add(sessionId)
                cur.expiresAtMs = expiresAt
                cur
            }
        }
    }

    override fun popMappings(key: String): Set<String> {
        if (key.isBlank()) return emptySet()
        val entry = mappings.remove(key) ?: return emptySet()
        return if (isExpired(entry.expiresAtMs)) emptySet() else entry.ids.toSet()
    }

    override fun markRevoked(key: String, timestamp: Long, ttl: Duration) {
        if (key.isBlank()) return
        if (revoked.size >= PRUNE_THRESHOLD) {
            revoked.entries.removeIf { isExpired(it.value.expiresAtMs) }
        }
        revoked[key] = TimedLong(timestamp, computeExpiresAt(ttl))
    }

    override fun getRevokedAt(key: String): Long? {
        if (key.isBlank()) return null
        val entry = revoked[key] ?: return null
        if (isExpired(entry.expiresAtMs)) {
            revoked.remove(key, entry)
            return null
        }
        return entry.value
    }

    private fun computeExpiresAt(ttl: Duration): Long =
        if (!ttl.isZero && !ttl.isNegative) clock() + ttl.toMillis() else Long.MAX_VALUE

    private fun isExpired(expiresAtMs: Long): Boolean = clock() > expiresAtMs

    internal companion object {
        private const val PRUNE_THRESHOLD = 1000

        fun withClock(clock: () -> Long): InMemoryOidcSessionStore =
            InMemoryOidcSessionStore(clock)
    }
}
