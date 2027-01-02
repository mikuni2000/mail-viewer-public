package com.example.mailapp.service.cache

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによる新着判定状態の保管実装（cache.type=in-memory 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryNewMailStateStore private constructor(
    private val clock: () -> Long
) : NewMailStateStore {

    @Autowired
    constructor() : this(System::currentTimeMillis)

    private data class Entry(val uidNext: Long, val expiresAtMs: Long)

    private val entries = ConcurrentHashMap<String, Entry>()

    override fun loadInboxUidNext(accountKey: String): Long? {
        val entry = entries[accountKey] ?: return null
        if (clock() > entry.expiresAtMs) {
            entries.remove(accountKey, entry)
            return null
        }
        return entry.uidNext
    }

    override fun saveInboxUidNext(accountKey: String, uidNext: Long, ttl: Duration) {
        entries[accountKey] = Entry(uidNext, clock() + ttl.toMillis())
    }

    override fun storageType(): String = "in-memory"

    internal companion object {
        fun withClock(clock: () -> Long): InMemoryNewMailStateStore =
            InMemoryNewMailStateStore(clock)
    }
}
