package com.example.mailapp.service.cache

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用した OIDC セッション対応付け・失効マーク保管実装（cache.type=redis 時）。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisOidcSessionStore @Autowired constructor(
    private val stringRedisTemplate: StringRedisTemplate?
) : OidcSessionStore {

    private val localRevokedFallback = InMemoryOidcSessionStore()

    override fun addMapping(key: String, sessionId: String, ttl: Duration) {
        if (key.isBlank() || sessionId.isBlank() || stringRedisTemplate == null) return
        try {
            stringRedisTemplate.opsForSet().add(key, sessionId)
            if (!ttl.isZero && !ttl.isNegative) {
                stringRedisTemplate.expire(key, ttl)
            }
        } catch (e: Exception) {
            log.warn("Redis set add failed for key [{}]: {}", key, e.message)
        }
    }

    override fun popMappings(key: String): Set<String> {
        if (key.isBlank() || stringRedisTemplate == null) return emptySet()
        val members = try {
            stringRedisTemplate.opsForSet().members(key).orEmpty()
        } catch (e: Exception) {
            log.warn("Redis set read failed for key [{}]: {}", key, e.message)
            return emptySet()
        }
        try {
            stringRedisTemplate.delete(key)
        } catch (e: Exception) {
            log.warn("Redis set delete failed for key [{}]: {}", key, e.message)
        }
        return members.toSet()
    }

    override fun markRevoked(key: String, timestamp: Long, ttl: Duration) {
        if (key.isBlank()) return
        if (stringRedisTemplate == null) {
            log.warn("StringRedisTemplate is unavailable; storing OIDC revocation mark in-memory for key [{}]", key)
            localRevokedFallback.markRevoked(key, timestamp, ttl)
            return
        }
        try {
            if (!ttl.isZero && !ttl.isNegative) {
                stringRedisTemplate.opsForValue().set(key, timestamp.toString(), ttl)
            } else {
                stringRedisTemplate.opsForValue().set(key, timestamp.toString())
            }
        } catch (e: Exception) {
            log.warn(
                "Redis revocation mark failed for key [{}]; falling back to in-memory revocation store: {}",
                key,
                e.message
            )
            localRevokedFallback.markRevoked(key, timestamp, ttl)
        }
    }

    override fun getRevokedAt(key: String): Long? {
        if (key.isBlank()) return null
        val redisTs = if (stringRedisTemplate != null) {
            try {
                stringRedisTemplate.opsForValue().get(key)?.toLongOrNull()
            } catch (e: Exception) {
                log.warn("Redis revocation lookup failed for key [{}]: {}", key, e.message)
                null
            }
        } else {
            null
        }
        val localTs = localRevokedFallback.getRevokedAt(key)
        return when {
            redisTs == null -> localTs
            localTs == null -> redisTs
            else -> maxOf(redisTs, localTs)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisOidcSessionStore::class.java)
    }
}
