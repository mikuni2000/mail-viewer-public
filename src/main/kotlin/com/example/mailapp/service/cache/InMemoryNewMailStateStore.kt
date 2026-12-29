package com.example.mailapp.service.cache

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによる新着判定状態（uidNext / 移動先 UID）保管実装（cache.type=in-memory 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemoryNewMailStateStore private constructor(
    private val clock: () -> Long
) : NewMailStateStore {

    @Autowired
    constructor() : this(System::currentTimeMillis)

    private class TimedMap(
        val entries: ConcurrentHashMap<String, Long>,
        @Volatile var expiresAtMs: Long
    )

    private class TimedUidSet(
        val uids: MutableSet<Long>,
        @Volatile var expiresAtMs: Long
    )

    private val uidNextStore = ConcurrentHashMap<String, TimedMap>()
    private val movedUidsStore = ConcurrentHashMap<String, TimedUidSet>()

    override fun loadUidNextMap(accountKey: String): Map<String, Long> {
        if (accountKey.isBlank()) return emptyMap()
        val entry = uidNextStore[accountKey] ?: return emptyMap()
        if (isExpired(entry.expiresAtMs)) {
            uidNextStore.remove(accountKey, entry)
            return emptyMap()
        }
        return entry.entries.toMap()
    }

    override fun saveUidNextMap(accountKey: String, entries: Map<String, Long>, ttl: Duration) {
        if (accountKey.isBlank() || entries.isEmpty()) return
        if (uidNextStore.size >= PRUNE_THRESHOLD) {
            uidNextStore.entries.removeIf { isExpired(it.value.expiresAtMs) }
        }
        uidNextStore.compute(accountKey) { _, cur ->
            val expiresAt = computeExpiresAt(ttl)
            if (cur == null || isExpired(cur.expiresAtMs)) {
                TimedMap(ConcurrentHashMap<String, Long>().apply { putAll(entries) }, expiresAt)
            } else {
                cur.entries.putAll(entries)
                cur.expiresAtMs = expiresAt
                cur
            }
        }
    }

    override fun getUidNextEntry(accountKey: String, folderFullName: String): Long? {
        if (accountKey.isBlank() || folderFullName.isBlank()) return null
        val entry = uidNextStore[accountKey] ?: return null
        if (isExpired(entry.expiresAtMs)) {
            uidNextStore.remove(accountKey, entry)
            return null
        }
        return entry.entries[folderFullName]
    }

    override fun addMovedUids(accountKey: String, folderFullName: String, uids: Collection<Long>, ttl: Duration) {
        if (accountKey.isBlank() || folderFullName.isBlank() || uids.isEmpty()) return
        if (movedUidsStore.size >= PRUNE_THRESHOLD) {
            movedUidsStore.entries.removeIf { isExpired(it.value.expiresAtMs) }
        }
        val key = movedKey(accountKey, folderFullName)
        movedUidsStore.compute(key) { _, cur ->
            val expiresAt = computeExpiresAt(ttl)
            if (cur == null || isExpired(cur.expiresAtMs)) {
                TimedUidSet(ConcurrentHashMap.newKeySet<Long>().apply { addAll(uids) }, expiresAt)
            } else {
                cur.uids.addAll(uids)
                cur.expiresAtMs = expiresAt
                cur
            }
        }
    }

    override fun loadMovedUids(accountKey: String, folderFullName: String): Set<Long> {
        if (accountKey.isBlank() || folderFullName.isBlank()) return emptySet()
        val key = movedKey(accountKey, folderFullName)
        val entry = movedUidsStore[key] ?: return emptySet()
        if (isExpired(entry.expiresAtMs)) {
            movedUidsStore.remove(key, entry)
            return emptySet()
        }
        return entry.uids.toSet()
    }

    override fun deleteMovedUids(accountKey: String, folderFullName: String) {
        if (accountKey.isBlank() || folderFullName.isBlank()) return
        movedUidsStore.remove(movedKey(accountKey, folderFullName))
    }

    override fun pruneMovedUids(accountKey: String, folderFullName: String, currentUidNext: Long) {
        if (accountKey.isBlank() || folderFullName.isBlank()) return
        val key = movedKey(accountKey, folderFullName)
        movedUidsStore.computeIfPresent(key) { _, cur ->
            if (isExpired(cur.expiresAtMs)) {
                null
            } else {
                cur.uids.removeIf { it < currentUidNext }
                if (cur.uids.isEmpty()) null else cur
            }
        }
    }

    override fun storageType(): String = "in-memory"

    private fun movedKey(accountKey: String, folderFullName: String): String = "$accountKey|$folderFullName"

    private fun computeExpiresAt(ttl: Duration): Long =
        if (!ttl.isZero && !ttl.isNegative) clock() + ttl.toMillis() else Long.MAX_VALUE

    private fun isExpired(expiresAtMs: Long): Boolean = clock() > expiresAtMs

    internal companion object {
        private const val PRUNE_THRESHOLD = 1000

        fun withClock(clock: () -> Long): InMemoryNewMailStateStore =
            InMemoryNewMailStateStore(clock)
    }
}
