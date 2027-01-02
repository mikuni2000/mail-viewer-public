package com.example.mailapp.service.cache

import com.example.mailapp.dto.CachedHeaderDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.dao.DataAccessException
import org.springframework.data.redis.core.RedisOperations
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.SessionCallback
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用した利用者別メールヘッダー全体キャッシュ実装。
 * キー規則: mail:header:v2:{username}:{folder}:{uidValidity}:{uid}
 * RFC 3501 仕様に準拠し、UIDVALIDITY をキーに含めることで、フォルダー再作成・リネーム時の UID 衝突を物理的に防止します。
 * スライディング有効期限（参照による有効期限の延長）および Redis 一時障害時のフェイルセーフ（Graceful Degradation）に対応。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisHeaderCacheService(
    private val redisTemplate: RedisTemplate<String, Any>?,
    objectMapper: ObjectMapper?,
    @Value("\${cache.header.ttl:14d}") defaultTtl: Duration?
) : HeaderCacheService {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()
    private val defaultTtl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofDays(14))

    private fun buildKey(username: String?, folderName: String?, uidValidity: Long, uid: Long): String =
        "$KEY_PREFIX$username:$folderName:$uidValidity:$uid"

    override fun get(username: String?, folderName: String?, uidValidity: Long, uid: Long): CachedHeaderDto? =
        get(username, folderName, uidValidity, uid, null)

    override fun get(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uid: Long,
        slidingTtl: Duration?
    ): CachedHeaderDto? {
        val key = buildKey(username, folderName, uidValidity, uid)
        return RedisCacheSupport.getValue(redisTemplate, key, slidingTtl, CachedHeaderDto::class.java, objectMapper, log)
    }

    override fun getBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?
    ): Map<Long, CachedHeaderDto> = getBatch(username, folderName, uidValidity, uids, null)

    override fun getBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uids: Collection<Long>?,
        slidingTtl: Duration?
    ): Map<Long, CachedHeaderDto> {
        if (redisTemplate == null || uids.isNullOrEmpty()) {
            return emptyMap()
        }

        val uidList = ArrayList(uids)
        val results: List<Any?>? = try {
            redisTemplate.executePipelined(object : SessionCallback<Any?> {
                @Suppress("UNCHECKED_CAST")
                @Throws(DataAccessException::class)
                override fun <K : Any, V : Any> execute(operations: RedisOperations<K, V>): Any? {
                    val ops = operations as RedisOperations<String, Any>
                    for (uid in uidList) {
                        val key = buildKey(username, folderName, uidValidity, uid)
                        if (slidingTtl != null && !slidingTtl.isZero && !slidingTtl.isNegative) {
                            ops.opsForValue().getAndExpire(key, slidingTtl)
                        } else {
                            ops.opsForValue().get(key)
                        }
                    }
                    return null
                }
            })
        } catch (e: Exception) {
            log.warn("Redis getBatch failed for [{}] folder:{} (falling back to cache miss): {}", username, folderName, e.message)
            return emptyMap()
        }

        if (results == null) {
            return emptyMap()
        }

        val map = HashMap<Long, CachedHeaderDto>()
        val count = minOf(uidList.size, results.size)
        for (i in 0 until count) {
            val dto = RedisCacheSupport.convertValue(results[i], CachedHeaderDto::class.java, objectMapper, log)
            if (dto != null) {
                map[uidList[i]] = dto
            }
        }
        return map
    }

    override fun put(username: String?, folderName: String?, uidValidity: Long, uid: Long, header: CachedHeaderDto?) {
        put(username, folderName, uidValidity, uid, header, defaultTtl)
    }

    override fun put(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        uid: Long,
        header: CachedHeaderDto?,
        ttl: Duration?
    ) {
        if (header == null) {
            return
        }
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        val key = buildKey(username, folderName, uidValidity, uid)
        RedisCacheSupport.setValue(redisTemplate, key, header, effectiveTtl, log)
    }

    override fun putBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        headers: Map<Long, CachedHeaderDto>?
    ) {
        putBatch(username, folderName, uidValidity, headers, defaultTtl)
    }

    override fun putBatch(
        username: String?,
        folderName: String?,
        uidValidity: Long,
        headers: Map<Long, CachedHeaderDto>?,
        ttl: Duration?
    ) {
        if (redisTemplate == null || headers.isNullOrEmpty()) {
            return
        }
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        try {
            redisTemplate.executePipelined(object : SessionCallback<Any?> {
                @Suppress("UNCHECKED_CAST")
                @Throws(DataAccessException::class)
                override fun <K : Any, V : Any> execute(operations: RedisOperations<K, V>): Any? {
                    val ops = operations as RedisOperations<String, Any>
                    for ((uid, value) in headers) {
                        val key = buildKey(username, folderName, uidValidity, uid)
                        ops.opsForValue().set(key, value, effectiveTtl)
                    }
                    return null
                }
            })
        } catch (e: Exception) {
            log.warn("Redis putBatch failed for [{}] folder:{}: {}", username, folderName, e.message)
        }
    }

    override fun evict(username: String?, folderName: String?, uidValidity: Long, uid: Long) {
        if (redisTemplate == null || username.isNullOrBlank()) return
        val key = buildKey(username, folderName, uidValidity, uid)
        try {
            redisTemplate.unlink(key)
            log.debug("RedisHeaderCache EVICT key: {}", key)
        } catch (e: Exception) {
            log.warn("RedisHeaderCache unlink error for key [{}]: {}", key, e.message)
        }
    }

    override fun evictBatch(username: String?, folderName: String?, uidValidity: Long, uids: Collection<Long>?) {
        if (redisTemplate == null || username.isNullOrBlank() || uids.isNullOrEmpty()) return
        val keys = uids.map { buildKey(username, folderName, uidValidity, it) }
        if (keys.isNotEmpty()) {
            try {
                redisTemplate.unlink(keys)
                log.debug("RedisHeaderCache EVICT BATCH {} keys for [{}] folder:{}", keys.size, username, folderName)
            } catch (e: Exception) {
                log.warn("RedisHeaderCache unlink error for batch keys: {}", e.message)
            }
        }
    }

    override fun evictFolder(username: String?, folderName: String?) {
        if (username.isNullOrBlank() || folderName == null) return
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX$username:$folderName:*", log)
    }

    override fun evictUser(username: String?) {
        if (username.isNullOrBlank()) return
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX$username:*", log)
    }

    override fun clear() {
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX*", log)
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisHeaderCacheService::class.java)
        // 認証判定 (authResult) を含むため、判定基準を変えたときはバージョンを上げて旧結果を使わないようにする
        private const val KEY_PREFIX = "mail:header:v2:"
    }
}
