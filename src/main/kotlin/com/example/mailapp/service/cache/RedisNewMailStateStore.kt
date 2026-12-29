package com.example.mailapp.service.cache

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用した新着判定状態（uidNext / 移動先 UID）保管実装（cache.type=redis 時）。
 * キー規則: mail:newstate:uidnext:{accountKey}, mail:newstate:moved:{accountKey}:{folderFullName}
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisNewMailStateStore @Autowired constructor(
    private val stringRedisTemplate: StringRedisTemplate?
) : NewMailStateStore {

    override fun loadUidNextMap(accountKey: String): Map<String, Long> {
        if (accountKey.isBlank() || stringRedisTemplate == null) return emptyMap()
        return try {
            val raw = stringRedisTemplate.opsForHash<String, String>().entries(uidNextKey(accountKey))
            if (raw.isNotEmpty()) {
                raw.mapNotNull { (k, v) -> v.toLongOrNull()?.let { k to it } }.toMap()
            } else {
                emptyMap()
            }
        } catch (e: Exception) {
            log.warn("Failed to load uidNextMap from Redis: {}", e.message)
            // 読み取り失敗を初回扱いにしてベースラインを上書きしないよう例外を伝播する
            throw e
        }
    }

    override fun saveUidNextMap(accountKey: String, entries: Map<String, Long>, ttl: Duration) {
        if (accountKey.isBlank() || entries.isEmpty() || stringRedisTemplate == null) return
        try {
            val key = uidNextKey(accountKey)
            val stringEntries = entries.mapValues { (_, v) -> v.toString() }
            stringRedisTemplate.opsForHash<String, String>().putAll(key, stringEntries)
            if (!ttl.isZero && !ttl.isNegative) {
                stringRedisTemplate.expire(key, ttl)
            }
        } catch (e: Exception) {
            log.warn("Failed to save uidNextMap to Redis: {}", e.message)
        }
    }

    override fun getUidNextEntry(accountKey: String, folderFullName: String): Long? {
        if (accountKey.isBlank() || folderFullName.isBlank() || stringRedisTemplate == null) return null
        return try {
            stringRedisTemplate.opsForHash<String, String>().get(uidNextKey(accountKey), folderFullName)?.toLongOrNull()
        } catch (e: Exception) {
            log.warn("Failed to check uidNext entry from Redis: {}", e.message)
            null
        }
    }

    override fun addMovedUids(accountKey: String, folderFullName: String, uids: Collection<Long>, ttl: Duration) {
        if (accountKey.isBlank() || folderFullName.isBlank() || uids.isEmpty() || stringRedisTemplate == null) return
        try {
            val key = movedKey(accountKey, folderFullName)
            stringRedisTemplate.opsForSet().add(key, *uids.map { it.toString() }.toTypedArray())
            if (!ttl.isZero && !ttl.isNegative) {
                stringRedisTemplate.expire(key, ttl)
            }
        } catch (e: Exception) {
            log.warn("Failed to record movedDestUids in Redis: {}", e.message)
        }
    }

    override fun loadMovedUids(accountKey: String, folderFullName: String): Set<Long> {
        if (accountKey.isBlank() || folderFullName.isBlank() || stringRedisTemplate == null) return emptySet()
        return try {
            val members = stringRedisTemplate.opsForSet().members(movedKey(accountKey, folderFullName)).orEmpty()
            members.mapNotNull { it.toLongOrNull() }.toSet()
        } catch (e: Exception) {
            log.warn("Failed to load movedDestUids from Redis: {}", e.message)
            emptySet()
        }
    }

    override fun deleteMovedUids(accountKey: String, folderFullName: String) {
        if (accountKey.isBlank() || folderFullName.isBlank() || stringRedisTemplate == null) return
        try {
            stringRedisTemplate.delete(movedKey(accountKey, folderFullName))
        } catch (e: Exception) {
            log.warn("Failed to delete movedDestUids from Redis: {}", e.message)
        }
    }

    override fun pruneMovedUids(accountKey: String, folderFullName: String, currentUidNext: Long) {
        if (accountKey.isBlank() || folderFullName.isBlank() || stringRedisTemplate == null) return
        try {
            val key = movedKey(accountKey, folderFullName)
            val members = stringRedisTemplate.opsForSet().members(key).orEmpty()
            val toRemove = members.mapNotNull { it.toLongOrNull() }
                .filter { it < currentUidNext }
                .map { it.toString() }
                .toTypedArray()
            if (toRemove.isNotEmpty()) {
                stringRedisTemplate.opsForSet().remove(key, *toRemove)
            }
        } catch (e: Exception) {
            log.warn("Failed to prune movedDestUids from Redis: {}", e.message)
        }
    }

    override fun storageType(): String = "redis"

    private fun uidNextKey(accountKey: String): String = "$UID_NEXT_PREFIX$accountKey"

    private fun movedKey(accountKey: String, folderFullName: String): String =
        "$MOVED_PREFIX$accountKey:$folderFullName"

    companion object {
        private val log = LoggerFactory.getLogger(RedisNewMailStateStore::class.java)
        private const val UID_NEXT_PREFIX = "mail:newstate:uidnext:"
        private const val MOVED_PREFIX = "mail:newstate:moved:"
    }
}
