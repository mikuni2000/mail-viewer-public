package com.example.mailapp.service.cache

import com.example.mailapp.service.ImapMailService.FolderSortCache
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用したソートインデックスキャッシュ実装（cache.type=redis 時）。
 * ローカルヒープに重複保持せず Redis を単一の真実のソース（Single Source of Truth）とすることで、
 * マルチコンテナ環境で別コンテナがメール移動・削除を行った際のキャッシュ不整合を完全に防止します。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisSortIndexCacheService(
    private val redisTemplate: RedisTemplate<String, Any>?,
    objectMapper: ObjectMapper?,
    @Value("\${cache.sort.ttl:120s}") defaultTtl: Duration?
) : SortIndexCacheService {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()
    private val defaultTtl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofSeconds(120))

    private fun buildKey(userKey: String, folderName: String, sort: String?): String {
        val safeSort = if (!sort.isNullOrBlank()) sort.lowercase() else "default"
        return "$KEY_PREFIX$userKey:${folderName.lowercase()}:$safeSort"
    }

    override fun get(
        userKey: String?,
        folderName: String?,
        sort: String?,
        currentMessageCount: Int,
        uidValidity: Long,
        uidNext: Long
    ): IntArray? {
        if (redisTemplate == null || userKey == null || folderName == null) {
            return null
        }
        val key = buildKey(userKey, folderName, sort)
        val cached = RedisCacheSupport.getValue(redisTemplate, key, null, FolderSortCache::class.java, objectMapper, log)
        if (cached != null && SortIndexCacheService.isValid(cached, currentMessageCount, uidValidity, uidNext, defaultTtl, System.currentTimeMillis())) {
            return cached.sortedSeqNumbers
        }
        return null
    }

    override fun put(
        userKey: String?,
        folderName: String?,
        sort: String?,
        messageCount: Int,
        uidValidity: Long,
        uidNext: Long,
        sortedSeqNumbers: IntArray?,
        ttl: Duration?
    ) {
        if (redisTemplate == null || userKey == null || folderName == null || sortedSeqNumbers == null) {
            return
        }
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        val key = buildKey(userKey, folderName, sort)
        val entry = FolderSortCache(System.currentTimeMillis(), messageCount, uidValidity, uidNext, sort, sortedSeqNumbers)
        RedisCacheSupport.setValue(redisTemplate, key, entry, effectiveTtl, log)
    }

    override fun evictFolder(userKey: String?, folderName: String?) {
        if (redisTemplate == null || userKey == null || folderName == null) {
            return
        }
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX$userKey:${folderName.lowercase()}:*", log)
    }

    override fun clear() {
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX*", log)
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisSortIndexCacheService::class.java)
        const val KEY_PREFIX = "mail:sort:"
    }
}
