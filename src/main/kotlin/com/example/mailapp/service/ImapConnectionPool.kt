package com.example.mailapp.service

import jakarta.mail.Store
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * ユーザー・資格情報単位で IMAP [Store] を保持する軽量コネクションプール。
 * 待機本数上限・アイドルタイムアウト・最大寿命・タイムアウト付き死活確認・ログアウト世代管理を備え、
 * 異常終了した接続やログアウト済みユーザーの接続は即座に破棄する。
 */
open class ImapConnectionPool(
    private val maxIdlePerUser: Int,
    private val maxTotalIdle: Int,
    idleTimeoutMs: Long,
    maxLifetimeMs: Long,
    private val validationTimeoutMs: Long = 3_000L,
    startSweeper: Boolean = true,
    private val clockNanos: () -> Long = System::nanoTime,
    private val aliveChecker: (Store) -> Boolean = Companion::defaultIsAlive,
    private val storeCloser: (Store) -> Unit = Companion::closeAsync
) : AutoCloseable {

    data class PoolKey(
        val serverKey: String,
        val normalizedUsername: String,
        val credentialHash: String
    )

    class PooledEntry(
        val store: Store,
        val key: PoolKey,
        val createdAtNanos: Long,
        @Volatile var lastReturnedAtNanos: Long,
        val userGeneration: Long = 0L,
        val serverUserGeneration: Long = 0L
    )

    private val idleTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(idleTimeoutMs.coerceAtLeast(0L))
    private val maxLifetimeNanos = TimeUnit.MILLISECONDS.toNanos(maxLifetimeMs.coerceAtLeast(0L))

    private val pools = ConcurrentHashMap<PoolKey, ConcurrentLinkedDeque<PooledEntry>>()
    private val userGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val serverUserGenerations = ConcurrentHashMap<String, AtomicLong>()
    private val totalIdleCount = AtomicInteger(0)
    private val closed = AtomicBoolean(false)

    private val sweeper: ScheduledExecutorService? = if (startSweeper) {
        Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "imap-pool-sweeper").apply { isDaemon = true }
        }.also { exec ->
            exec.scheduleWithFixedDelay(
                { try { evictExpired() } catch (_: Exception) {} },
                SWEEP_INTERVAL_SECONDS,
                SWEEP_INTERVAL_SECONDS,
                TimeUnit.SECONDS
            )
        }
    } else {
        null
    }

    data class GenerationSnapshot(
        val userGeneration: Long,
        val serverUserGeneration: Long
    )

    fun captureGeneration(key: PoolKey): GenerationSnapshot = GenerationSnapshot(
        userGeneration = currentUserGeneration(key.normalizedUsername),
        serverUserGeneration = currentServerUserGeneration(key.serverKey, key.normalizedUsername)
    )

    fun newEntry(
        store: Store,
        key: PoolKey,
        generation: GenerationSnapshot = captureGeneration(key)
    ): PooledEntry {
        val now = clockNanos()
        return PooledEntry(
            store = store,
            key = key,
            createdAtNanos = now,
            lastReturnedAtNanos = now,
            userGeneration = generation.userGeneration,
            serverUserGeneration = generation.serverUserGeneration
        )
    }

    fun borrow(key: PoolKey): PooledEntry? {
        if (closed.get()) return null
        val deque = pools[key] ?: return null
        while (true) {
            val entry = deque.pollFirst() ?: return null
            totalIdleCount.decrementAndGet()
            val now = clockNanos()
            if (isStaleGeneration(entry) || isExpired(entry, now)) {
                storeCloser(entry.store)
                continue
            }
            if (!isAliveWithTimeout(entry.store)) {
                storeCloser(entry.store)
                continue
            }
            return entry
        }
    }

    open fun release(entry: PooledEntry, healthy: Boolean) {
        if (!healthy || closed.get() || maxIdlePerUser <= 0 || maxTotalIdle <= 0 || isStaleGeneration(entry)) {
            storeCloser(entry.store)
            return
        }
        val now = clockNanos()
        if (maxLifetimeNanos > 0L && now - entry.createdAtNanos >= maxLifetimeNanos) {
            storeCloser(entry.store)
            return
        }
        val deque = pools.computeIfAbsent(entry.key) { ConcurrentLinkedDeque() }
        if (deque.size >= maxIdlePerUser) {
            storeCloser(entry.store)
            return
        }
        if (totalIdleCount.incrementAndGet() > maxTotalIdle) {
            totalIdleCount.decrementAndGet()
            storeCloser(entry.store)
            return
        }
        entry.lastReturnedAtNanos = now
        deque.addFirst(entry)

        // 返却直後にクローズまたはログアウトされた場合の取り残し防止
        if ((closed.get() || isStaleGeneration(entry)) && deque.remove(entry)) {
            totalIdleCount.decrementAndGet()
            storeCloser(entry.store)
        }
    }

    fun evictExpired() {
        val now = clockNanos()
        val iterator = pools.entries.iterator()
        while (iterator.hasNext()) {
            val (_, deque) = iterator.next()
            val entryIt = deque.iterator()
            while (entryIt.hasNext()) {
                val entry = entryIt.next()
                if ((isStaleGeneration(entry) || isExpired(entry, now)) && deque.remove(entry)) {
                    totalIdleCount.decrementAndGet()
                    storeCloser(entry.store)
                }
            }
        }
    }

    fun evictUser(serverKey: String?, username: String?) {
        val normalizedUser = username?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        val targetServer = serverKey?.trim()?.takeIf { it.isNotEmpty() }
        if (targetServer != null) {
            serverUserGenerations
                .computeIfAbsent("$targetServer|$normalizedUser") { AtomicLong(0L) }
                .incrementAndGet()
        } else {
            userGenerations
                .computeIfAbsent(normalizedUser) { AtomicLong(0L) }
                .incrementAndGet()
        }
        for ((key, deque) in pools) {
            if (key.normalizedUsername != normalizedUser) continue
            if (targetServer != null && !key.serverKey.equals(targetServer, ignoreCase = true)) continue
            while (true) {
                val entry = deque.pollFirst() ?: break
                totalIdleCount.decrementAndGet()
                storeCloser(entry.store)
            }
        }
    }

    fun totalIdleCount(): Int = totalIdleCount.get().coerceAtLeast(0)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        sweeper?.shutdownNow()
        for ((_, deque) in pools) {
            while (true) {
                val entry = deque.pollFirst() ?: break
                totalIdleCount.decrementAndGet()
                storeCloser(entry.store)
            }
        }
        pools.clear()
    }

    private fun currentUserGeneration(normalizedUsername: String): Long =
        userGenerations[normalizedUsername]?.get() ?: 0L

    private fun currentServerUserGeneration(serverKey: String, normalizedUsername: String): Long =
        serverUserGenerations["$serverKey|$normalizedUsername"]?.get() ?: 0L

    private fun isStaleGeneration(entry: PooledEntry): Boolean {
        if (entry.userGeneration != currentUserGeneration(entry.key.normalizedUsername)) {
            return true
        }
        if (entry.serverUserGeneration != currentServerUserGeneration(entry.key.serverKey, entry.key.normalizedUsername)) {
            return true
        }
        return false
    }

    private fun isExpired(entry: PooledEntry, nowNanos: Long): Boolean {
        if (idleTimeoutNanos > 0L && nowNanos - entry.lastReturnedAtNanos >= idleTimeoutNanos) {
            return true
        }
        if (maxLifetimeNanos > 0L && nowNanos - entry.createdAtNanos >= maxLifetimeNanos) {
            return true
        }
        return false
    }

    private fun isAliveWithTimeout(store: Store): Boolean {
        if (validationTimeoutMs <= 0L) {
            return try {
                aliveChecker(store)
            } catch (e: Exception) {
                log.debug("IMAP pooled store alive check failed: {}", e.toString())
                false
            }
        }
        val future = CompletableFuture.supplyAsync(
            { aliveChecker(store) },
            { task -> Thread.startVirtualThread(task) }
        )
        return try {
            future.get(validationTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(true)
            log.debug("IMAP pooled store alive check timed out or failed: {}", e.toString())
            false
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapConnectionPool::class.java)
        private const val SWEEP_INTERVAL_SECONDS = 15L

        fun hashCredential(password: String?): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest((password ?: "").toByteArray(StandardCharsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun defaultIsAlive(store: Store): Boolean =
            try {
                // Angus Mail の IMAPStore.isConnected は内部で NOOP を送信して疎通確認する
                store.isConnected
            } catch (_: Exception) {
                false
            }

        fun closeAsync(store: Store) {
            // 無応答ソケットで呼び出しスレッドを止めないよう、isConnected (NOOP) を呼ばず仮想スレッドで閉じる
            Thread.startVirtualThread {
                try {
                    store.close()
                } catch (suppressed: Exception) {
                    log.debug("Ignored non-fatal exception while closing pooled IMAP store: {}", suppressed.toString())
                }
            }
        }
    }
}
