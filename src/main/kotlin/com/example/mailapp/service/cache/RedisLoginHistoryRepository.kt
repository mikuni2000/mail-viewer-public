package com.example.mailapp.service.cache

import com.example.mailapp.dto.LoginHistoryEntry
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis Sorted Set (ZSET) を利用したログイン履歴リポジトリ。
 * キー規則: mail:login-history:{accountKey}
 * スコアにミリ秒タイムスタンプを使用し、TTL（既定 90 日）超過分および上限件数超過分を自動削除する。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisLoginHistoryRepository @Autowired constructor(
    private val stringRedisTemplate: StringRedisTemplate?,
    objectMapper: ObjectMapper?,
    @Value("\${cache.login-history.ttl:90d}") defaultTtl: Duration? = null,
    @Value("\${cache.login-history.max-entries:100}") maxEntries: Int = DEFAULT_MAX_ENTRIES
) : LoginHistoryRepository {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()
    private val ttl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofDays(DEFAULT_TTL_DAYS))
    private val maxEntries: Int = maxEntries.coerceAtLeast(1)

    private fun buildKey(accountKey: String): String = "$KEY_PREFIX$accountKey"

    override fun record(accountKey: String, entry: LoginHistoryEntry) {
        if (accountKey.isBlank() || stringRedisTemplate == null) return
        val key = buildKey(accountKey)
        try {
            val json = objectMapper.writeValueAsString(entry)
            val zSetOps = stringRedisTemplate.opsForZSet()
            zSetOps.add(key, json, entry.timestamp.toDouble())
            val cutoff = entry.timestamp - ttl.toMillis()
            zSetOps.removeRangeByScore(key, Double.NEGATIVE_INFINITY, cutoff.toDouble())
            val size = zSetOps.zCard(key) ?: 0L
            if (size > maxEntries) {
                zSetOps.removeRange(key, 0L, size - maxEntries - 1L)
            }
            stringRedisTemplate.expire(key, ttl)
        } catch (e: Exception) {
            log.warn("Redis record failed for login history key [{}]: {}", key, e.message)
        }
    }

    override fun findRecent(accountKey: String, limit: Int): List<LoginHistoryEntry> {
        if (accountKey.isBlank() || stringRedisTemplate == null) return emptyList()
        val effectiveLimit = limit.coerceIn(1, maxEntries)
        val key = buildKey(accountKey)
        return try {
            val cutoff = System.currentTimeMillis() - ttl.toMillis()
            val rawSet = stringRedisTemplate.opsForZSet().reverseRangeByScore(
                key,
                cutoff.toDouble(),
                Double.POSITIVE_INFINITY,
                0L,
                effectiveLimit.toLong()
            ) ?: return emptyList()

            rawSet.mapNotNull { json ->
                try {
                    objectMapper.readValue(json, LoginHistoryEntry::class.java)
                } catch (e: Exception) {
                    log.warn("Failed to deserialize login history entry for key [{}]: {}", key, e.message)
                    null
                }
            }
        } catch (e: Exception) {
            log.warn("Redis findRecent failed for login history key [{}]: {}", key, e.message)
            emptyList()
        }
    }

    override fun ttlDays(): Long = ttl.toDays().coerceAtLeast(1L)

    override fun storageType(): String = "redis"

    companion object {
        private val log = LoggerFactory.getLogger(RedisLoginHistoryRepository::class.java)
        private const val KEY_PREFIX = "mail:login-history:"
        private const val DEFAULT_TTL_DAYS = 90L
        private const val DEFAULT_MAX_ENTRIES = 100
    }
}
