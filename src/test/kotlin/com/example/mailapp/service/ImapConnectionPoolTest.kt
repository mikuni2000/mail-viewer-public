package com.example.mailapp.service

import jakarta.mail.Store
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class ImapConnectionPoolTest {

    private fun key(user: String = "u@example.com", pw: String = "pw", server: String = "imap.example.com:993") =
        ImapConnectionPool.PoolKey(server, user, ImapConnectionPool.hashCredential(pw))

    private fun connectedStore(): Store =
        mock(Store::class.java).also { `when`(it.isConnected).thenReturn(true) }

    @Test
    fun borrowReturnsLifoAndRespectsMaxIdlePerUserAndTotal() {
        val now = AtomicLong(1_000_000L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 3,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )

        val k1 = key("u1@example.com")
        val s1 = connectedStore()
        val s2 = connectedStore()
        val s3 = connectedStore()

        pool.release(ImapConnectionPool.PooledEntry(s1, k1, now.get(), now.get()), healthy = true)
        pool.release(ImapConnectionPool.PooledEntry(s2, k1, now.get(), now.get()), healthy = true)
        // maxIdlePerUser=2 を超えた 3 本目は即クローズされる
        pool.release(ImapConnectionPool.PooledEntry(s3, k1, now.get(), now.get()), healthy = true)

        verify(s3).close()
        assertEquals(2, pool.totalIdleCount())

        // LIFO で s2 が先に返却される
        assertSame(s2, pool.borrow(k1)?.store)
        assertSame(s1, pool.borrow(k1)?.store)
        assertNull(pool.borrow(k1))
    }

    @Test
    fun releaseClosesUnhealthyAndExpiredEntries() {
        val now = AtomicLong(0L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 60_000,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )

        val unhealthy = connectedStore()
        pool.release(ImapConnectionPool.PooledEntry(unhealthy, key(), 0L, 0L), healthy = false)
        verify(unhealthy).close()

        val expiredLifetime = connectedStore()
        now.set(TimeUnit.SECONDS.toNanos(61))
        pool.release(ImapConnectionPool.PooledEntry(expiredLifetime, key(), 0L, 0L), healthy = true)
        verify(expiredLifetime).close()
        assertEquals(0, pool.totalIdleCount())
    }

    @Test
    fun borrowEvictsIdleTimeoutAndFailedAliveCheck() {
        val now = AtomicLong(0L)
        val alive = AtomicBoolean(true)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            validationTimeoutMs = 200,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { alive.get() },
            storeCloser = { it.close() }
        )

        val s1 = connectedStore()
        pool.release(pool.newEntry(s1, key()), healthy = true)
        // 返却直後でも aliveChecker が呼ばれ、false なら破棄される
        alive.set(false)
        assertNull(pool.borrow(key()))
        verify(s1).close()

        // 30秒経過した待機エントリはアイドルタイムアウトで破棄される
        val s2 = connectedStore()
        pool.release(pool.newEntry(s2, key()), healthy = true)
        now.addAndGet(TimeUnit.SECONDS.toNanos(31))
        alive.set(true)
        assertNull(pool.borrow(key()))
        verify(s2).close()
    }

    @Test
    fun slowAliveCheckerTimesOutAndEvictsWithoutBlocking() {
        val now = AtomicLong(0L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            validationTimeoutMs = 50,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = {
                Thread.sleep(500)
                true
            },
            storeCloser = { it.close() }
        )

        val s1 = connectedStore()
        pool.release(pool.newEntry(s1, key()), healthy = true)
        assertNull(pool.borrow(key()))
        verify(s1).close()
        verify(s1, never()).isConnected
    }

    @Test
    fun inUseEntryIsNotReturnedToPoolAfterEvictUser() {
        val now = AtomicLong(0L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )

        val s1 = connectedStore()
        val entry = pool.newEntry(s1, key("u1@example.com", "pw1"))
        // 使用中にログアウト（evictUser）が発生
        pool.evictUser("imap.example.com:993", "u1@example.com")
        // その後に処理が正常終了して release(healthy=true) されてもプールに戻らずクローズされる
        pool.release(entry, healthy = true)
        verify(s1).close()
        assertEquals(0, pool.totalIdleCount())
        assertNull(pool.borrow(key("u1@example.com", "pw1")))
    }

    @Test
    fun entryCreatedWithPreConnectGenerationIsEvictedAfterLogoutDuringConnect() {
        val now = AtomicLong(0L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )

        val k = key("u1@example.com", "pw1")
        // store.connect 前に世代を取得
        val preConnectGen = pool.captureGeneration(k)
        // 接続確立中にログアウトが発生
        pool.evictUser("imap.example.com:993", "u1@example.com")

        val s1 = connectedStore()
        val entry = pool.newEntry(s1, k, preConnectGen)
        pool.release(entry, healthy = true)
        verify(s1).close()
        assertEquals(0, pool.totalIdleCount())
        assertNull(pool.borrow(k))
    }

    @Test
    fun credentialChangeAndEvictUserAndClose() {
        val now = AtomicLong(0L)
        val pool = ImapConnectionPool(
            maxIdlePerUser = 4,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            clockNanos = now::get,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )

        val s1 = connectedStore()
        val s2 = connectedStore()
        pool.release(ImapConnectionPool.PooledEntry(s1, key("u1@example.com", "pw1"), 0L, 0L), healthy = true)
        pool.release(ImapConnectionPool.PooledEntry(s2, key("u2@example.com", "pw2"), 0L, 0L), healthy = true)

        // パスワード変更後は別キーになるため HIT しない
        assertNull(pool.borrow(key("u1@example.com", "pw-new")))

        // u1 だけログアウト破棄
        pool.evictUser("imap.example.com:993", "U1@example.com")
        verify(s1).close()
        verify(s2, never()).close()
        assertEquals(1, pool.totalIdleCount())

        // close で残りもすべてクローズ
        pool.close()
        verify(s2).close()
        assertEquals(0, pool.totalIdleCount())
    }
}
