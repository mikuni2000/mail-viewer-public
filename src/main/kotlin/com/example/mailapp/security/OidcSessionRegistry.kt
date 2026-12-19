package com.example.mailapp.security

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.session.SessionRepository
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * OIDC の sid / sub と Spring HttpSession ID を対応付け、
 * Back-Channel Logout 受信時に即座に Redis セッション削除および失効マークを行うレジストリ。
 */
@Component
class OidcSessionRegistry @Autowired constructor(
    @Autowired(required = false) private val stringRedisTemplate: StringRedisTemplate?,
    @Autowired(required = false) private val sessionRepository: SessionRepository<*>?
) {
    constructor() : this(null, null)
    private val inMemorySidMap = ConcurrentHashMap<String, MutableSet<String>>()
    private val inMemorySubMap = ConcurrentHashMap<String, MutableSet<String>>()
    private val inMemoryRevokedSids = ConcurrentHashMap<String, Long>()
    private val inMemoryRevokedSubs = ConcurrentHashMap<String, Long>()

    fun registerSession(providerId: String, sub: String, sid: String?, httpSessionId: String) {
        if (sub.isBlank() || httpSessionId.isBlank()) return
        val subKey = subMapKey(providerId, sub)
        addMapping(subKey, httpSessionId, inMemorySubMap)
        if (!sid.isNullOrBlank()) {
            val sidKey = sidMapKey(providerId, sid)
            addMapping(sidKey, httpSessionId, inMemorySidMap)
        }
    }

    fun revokeByBackChannel(providerId: String, sub: String?, sid: String?) {
        val now = System.currentTimeMillis()
        val sessionIds = LinkedHashSet<String>()

        if (!sid.isNullOrBlank()) {
            val sidKey = sidMapKey(providerId, sid)
            sessionIds.addAll(popMappings(sidKey, inMemorySidMap))
            markRevoked(revokedSidKey(providerId, sid), now, inMemoryRevokedSids)
        } else if (!sub.isNullOrBlank()) {
            val subKey = subMapKey(providerId, sub)
            sessionIds.addAll(popMappings(subKey, inMemorySubMap))
            markRevoked(revokedSubKey(providerId, sub), now, inMemoryRevokedSubs)
        }

        for (sessionId in sessionIds) {
            try {
                sessionRepository?.deleteById(sessionId)
            } catch (e: Exception) {
                log.warn("Failed to delete Spring Session [{}] during back-channel logout: {}", sessionId, e.message)
            }
        }
        log.info(
            "Processed OIDC back-channel revocation: provider={}, hasSid={}, hasSub={}, deletedSessions={}",
            providerId, !sid.isNullOrBlank(), !sub.isNullOrBlank(), sessionIds.size
        )
    }

    fun isRevoked(providerId: String, sub: String, sid: String?, loginTime: Long): Boolean {
        if (!sid.isNullOrBlank()) {
            val revSidAt = getRevokedAt(revokedSidKey(providerId, sid), inMemoryRevokedSids)
            if (revSidAt != null) return true
        }
        if (sub.isNotBlank()) {
            val revSubAt = getRevokedAt(revokedSubKey(providerId, sub), inMemoryRevokedSubs)
            if (revSubAt != null && revSubAt >= loginTime) return true
        }
        return false
    }

    private fun addMapping(key: String, sessionId: String, fallback: ConcurrentHashMap<String, MutableSet<String>>) {
        if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.opsForSet().add(key, sessionId)
                stringRedisTemplate.expire(key, REGISTRY_TTL)
                return
            } catch (e: Exception) {
                log.debug("Redis set add failed for key [{}]: {}", key, e.message)
            }
        }
        fallback.computeIfAbsent(key) { ConcurrentHashMap.newKeySet() }.add(sessionId)
    }

    private fun popMappings(key: String, fallback: ConcurrentHashMap<String, MutableSet<String>>): Set<String> {
        val result = LinkedHashSet<String>()
        if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.opsForSet().members(key)?.let { result.addAll(it) }
                stringRedisTemplate.delete(key)
            } catch (e: Exception) {
                log.debug("Redis set pop failed for key [{}]: {}", key, e.message)
            }
        }
        fallback.remove(key)?.let { result.addAll(it) }
        return result
    }

    private fun markRevoked(key: String, timestamp: Long, fallback: ConcurrentHashMap<String, Long>) {
        if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.opsForValue().set(key, timestamp.toString(), REGISTRY_TTL)
                return
            } catch (e: Exception) {
                log.debug("Redis revocation mark failed for key [{}]: {}", key, e.message)
            }
        }
        fallback[key] = timestamp
    }

    private fun getRevokedAt(key: String, fallback: ConcurrentHashMap<String, Long>): Long? {
        if (stringRedisTemplate != null) {
            try {
                val v = stringRedisTemplate.opsForValue().get(key)
                if (v != null) return v.toLongOrNull()
            } catch (e: Exception) {
                log.debug("Redis revocation lookup failed for key [{}]: {}", key, e.message)
            }
        }
        return fallback[key]
    }

    private fun sidMapKey(providerId: String, sid: String): String =
        "mail:oidc:sid:${providerId.trim().lowercase()}:$sid"

    private fun subMapKey(providerId: String, sub: String): String =
        "mail:oidc:sub:${providerId.trim().lowercase()}:$sub"

    private fun revokedSidKey(providerId: String, sid: String): String =
        "mail:oidc:revoked:sid:${providerId.trim().lowercase()}:$sid"

    private fun revokedSubKey(providerId: String, sub: String): String =
        "mail:oidc:revoked:sub:${providerId.trim().lowercase()}:$sub"

    companion object {
        private val log = LoggerFactory.getLogger(OidcSessionRegistry::class.java)
        private val REGISTRY_TTL: Duration = Duration.ofDays(7)
    }
}
