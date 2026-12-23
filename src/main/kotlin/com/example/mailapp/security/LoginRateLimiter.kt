package com.example.mailapp.security

import java.time.Duration
import java.util.ArrayDeque
import java.util.Deque
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * ログイン失敗の連続を IP / アカウント単位で制限するスライディングウィンドウ式リミッター（インメモリ・単一インスタンス用）。
 * 複数インスタンス構成では各インスタンスで独立に制限される点に注意。
 */
class LoginRateLimiter(
    private val maxFailuresPerAccount: Int,
    private val maxFailuresPerIp: Int,
    window: Duration
) {
    private val windowMillis: Long = window.toMillis()
    private val failures = ConcurrentHashMap<String, Deque<Long>>()

    /** 既定: アカウント 5 回 / IP 20 回 / 15 分 */
    constructor() : this(5, 20, Duration.ofMinutes(15))

    /** ブロック中であれば、解除までの残り秒数（1 以上）を返す。ブロックされていなければ 0。 */
    fun retryAfterSeconds(ip: String?, serverId: String?, username: String?): Long {
        return max(
            retryAfter(accountKey(serverId, username), maxFailuresPerAccount),
            retryAfter(ipKey(ip), maxFailuresPerIp)
        )
    }

    private fun retryAfter(key: String, max: Int): Long {
        if (max <= 0) return 0
        val q = failures[key] ?: return 0
        val now = System.currentTimeMillis()
        synchronized(q) {
            prune(q, now)
            if (q.size >= max) {
                val unblockAt = q.peekFirst() + windowMillis
                return max(1L, (unblockAt - now + 999) / 1000)
            }
        }
        return 0
    }

    fun recordFailure(ip: String?, serverId: String?, username: String?) {
        if (failures.size > MAX_TRACKED_KEYS) {
            purgeExpired()
        }
        record(accountKey(serverId, username))
        record(ipKey(ip))
    }

    private fun record(key: String) {
        val q = failures.computeIfAbsent(key) { ArrayDeque() }
        val now = System.currentTimeMillis()
        synchronized(q) {
            prune(q, now)
            q.addLast(now)
        }
    }

    /** ログイン成功時にアカウント単位の失敗履歴を消去する（IP 単位は残す） */
    fun recordSuccess(serverId: String?, username: String?) {
        failures.remove(accountKey(serverId, username))
    }

    private fun prune(q: Deque<Long>, now: Long) {
        while (q.isNotEmpty() && now - q.peekFirst() > windowMillis) {
            q.pollFirst()
        }
    }

    private fun purgeExpired() {
        val now = System.currentTimeMillis()
        failures.entries.removeIf { e ->
            val q = e.value
            synchronized(q) {
                prune(q, now)
                q.isEmpty()
            }
        }
    }

    companion object {
        private const val MAX_TRACKED_KEYS = 10_000

        private fun accountKey(serverId: String?, username: String?): String =
            "acct:$serverId:${username?.trim()?.lowercase() ?: ""}"

        private fun ipKey(ip: String?): String = "ip:$ip"
    }
}
