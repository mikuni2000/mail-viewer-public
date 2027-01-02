package com.example.mailapp.service.cache

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用した新着判定状態の保管実装（cache.type=redis 時）。
 * キー規則: mail:newstate:uidnext:{accountKey}（ハッシュの INBOX フィールド。旧版が保存した値を引き継ぐための形式）
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisNewMailStateStore @Autowired constructor(
    private val stringRedisTemplate: StringRedisTemplate
) : NewMailStateStore {

    override fun loadInboxUidNext(accountKey: String): Long? =
        stringRedisTemplate.opsForHash<String, String>().get(key(accountKey), INBOX_FIELD)?.toLongOrNull()

    override fun saveInboxUidNext(accountKey: String, uidNext: Long, ttl: Duration) {
        try {
            stringRedisTemplate.opsForHash<String, String>().put(key(accountKey), INBOX_FIELD, uidNext.toString())
            stringRedisTemplate.expire(key(accountKey), ttl)
        } catch (e: Exception) {
            log.warn("Failed to save inbox uidNext to Redis: {}", e.message)
        }
    }

    override fun storageType(): String = "redis"

    private fun key(accountKey: String): String = "$UID_NEXT_PREFIX$accountKey"

    companion object {
        private val log = LoggerFactory.getLogger(RedisNewMailStateStore::class.java)
        private const val UID_NEXT_PREFIX = "mail:newstate:uidnext:"
        private const val INBOX_FIELD = "INBOX"
    }
}
