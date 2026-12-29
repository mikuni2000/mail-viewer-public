package com.example.mailapp.service.cache

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用したメールアカウント Vault 保存実装（cache.type=redis 時）。
 * キー規則: mail:vault:{appUserId}
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisMailAccountVaultRepository @Autowired constructor(
    private val stringRedisTemplate: StringRedisTemplate?,
    @Value("\${app.vault.ttl:30d}") private val vaultTtl: Duration = Duration.ofDays(30)
) : MailAccountVaultRepository {

    private fun buildKey(appUserId: String): String = "$KEY_PREFIX$appUserId"

    override fun get(appUserId: String): String? {
        if (appUserId.isBlank() || stringRedisTemplate == null) return null
        val key = buildKey(appUserId)
        return try {
            stringRedisTemplate.opsForValue().get(key)
        } catch (e: Exception) {
            log.warn("Redis vault read failed for key [{}]: {}", key, e.message)
            null
        }
    }

    override fun put(appUserId: String, encryptedBlob: String) {
        if (appUserId.isBlank() || stringRedisTemplate == null) return
        val key = buildKey(appUserId)
        try {
            if (!vaultTtl.isZero && !vaultTtl.isNegative) {
                stringRedisTemplate.opsForValue().set(key, encryptedBlob, vaultTtl)
            } else {
                stringRedisTemplate.opsForValue().set(key, encryptedBlob)
            }
        } catch (e: Exception) {
            log.warn("Redis vault write failed for key [{}]: {}", key, e.message)
        }
    }

    override fun refreshTtl(appUserId: String) {
        if (appUserId.isBlank() || stringRedisTemplate == null || vaultTtl.isZero || vaultTtl.isNegative) return
        val key = buildKey(appUserId)
        try {
            stringRedisTemplate.expire(key, vaultTtl)
        } catch (e: Exception) {
            log.debug("Ignored vault TTL refresh failure for key [{}]: {}", key, e.message)
        }
    }

    override fun delete(appUserId: String) {
        if (appUserId.isBlank() || stringRedisTemplate == null) return
        val key = buildKey(appUserId)
        try {
            stringRedisTemplate.delete(key)
        } catch (e: Exception) {
            log.warn("Redis vault delete failed for key [{}]: {}", key, e.message)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisMailAccountVaultRepository::class.java)
        private const val KEY_PREFIX = "mail:vault:"
    }
}
