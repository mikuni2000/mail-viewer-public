package com.example.mailapp.service

import com.example.mailapp.client.MailBusyException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * IMAP 同時接続数の制限（サーバー単位・ユーザー単位）。
 * 完全ステートレス設計では操作ごとに接続が発生するため、IMAP サーバー側の接続数上限に達して
 * 全体が失敗しないよう、枠を取得できるまで一定時間待機し、取得できなければ即座に失敗させる。
 * 返却漏れ対策として、保持時間が上限を超えたリースは次回の取得失敗時に強制回収する。
 */
class ImapConnectionLimiter(
    private val perUser: Int,
    private val perServer: Int,
    acquireTimeoutMs: Long,
    leaseMaxMs: Long
) {
    /** 取得済みの接続枠。release() で冪等に解放される。 */
    inner class Lease internal constructor(
        private val serverSem: Semaphore?,
        private val userSem: Semaphore?
    ) {
        internal val acquiredAtNanos: Long = System.nanoTime()
        private val released = AtomicBoolean(false)

        fun release() {
            if (released.compareAndSet(false, true)) {
                activeLeases.remove(this)
                userSem?.release()
                serverSem?.release()
            }
        }
    }

    private val acquireTimeoutMs: Long = max(0L, acquireTimeoutMs)
    private val leaseMaxNanos: Long = TimeUnit.MILLISECONDS.toNanos(max(1L, leaseMaxMs))
    private val userSems = ConcurrentHashMap<String, Semaphore>()
    private val serverSems = ConcurrentHashMap<String, Semaphore>()
    private val activeLeases: MutableSet<Lease> = ConcurrentHashMap.newKeySet()

    @Throws(MailBusyException::class)
    fun acquire(serverKey: String, userKey: String): Lease {
        var lease = tryAcquire(serverKey, userKey)
        if (lease == null && reclaimExpiredLeases() > 0) {
            lease = tryAcquire(serverKey, userKey)
        }
        if (lease == null) {
            throw MailBusyException("メールサーバーへの同時接続数が上限に達しました。しばらくしてから再試行してください")
        }
        return lease
    }

    @Throws(MailBusyException::class)
    private fun tryAcquire(serverKey: String, userKey: String): Lease? {
        val serverSem = if (perServer > 0) {
            serverSems.computeIfAbsent(serverKey) { Semaphore(perServer, true) }
        } else {
            null
        }
        val userSem = if (perUser > 0) {
            userSems.computeIfAbsent("$serverKey|$userKey") { Semaphore(perUser, true) }
        } else {
            null
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(acquireTimeoutMs)
        try {
            if (userSem != null && !userSem.tryAcquire(remaining(deadline), TimeUnit.NANOSECONDS)) {
                return null
            }
            if (serverSem != null && !serverSem.tryAcquire(remaining(deadline), TimeUnit.NANOSECONDS)) {
                userSem?.release()
                return null
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw MailBusyException("接続待機が中断されました")
        }
        val lease = Lease(serverSem, userSem)
        activeLeases.add(lease)
        return lease
    }

    private fun reclaimExpiredLeases(): Int {
        val now = System.nanoTime()
        var reclaimed = 0
        for (lease in activeLeases) {
            if (now - lease.acquiredAtNanos > leaseMaxNanos) {
                lease.release()
                reclaimed++
            }
        }
        return reclaimed
    }

    /** 現在保持中のリース数（監視・テスト用） */
    fun activeCount(): Int = activeLeases.size

    companion object {
        private fun remaining(deadlineNanos: Long): Long = max(0L, deadlineNanos - System.nanoTime())
    }
}
