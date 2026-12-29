package com.example.mailapp.service.cache

import com.example.mailapp.dto.AiMailAnalysisResponse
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
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * Redis を利用したメール AI 診断結果キャッシュ実装。
 * キー構造: mail:ai-analysis:{userKey}:{folderHash}:{uid}
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisAiAnalysisCacheService(
    private val redisTemplate: RedisTemplate<String, Any>?,
    objectMapper: ObjectMapper?,
    @Value("\${cache.ai-analysis.ttl:14d}") defaultTtl: Duration?
) : AiAnalysisCacheService {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()
    private val defaultTtl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofDays(14))

    private fun shortHash(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        return HexFormat.of().formatHex(digest).substring(0, 16)
    }

    private fun buildFolderPrefix(userKey: String, folder: String): String =
        "$KEY_PREFIX$userKey:${shortHash(folder)}:"

    private fun buildKey(userKey: String, folder: String, uid: Long): String =
        "${buildFolderPrefix(userKey, folder)}$uid"

    override fun get(
        userKey: String,
        folder: String,
        uid: Long
    ): AiMailAnalysisResponse? {
        val key = buildKey(userKey, folder, uid)
        return RedisCacheSupport.getValue(
            redisTemplate,
            key,
            null,
            AiMailAnalysisResponse::class.java,
            objectMapper,
            log
        )
    }

    override fun getBatch(
        userKey: String,
        folder: String,
        uids: Collection<Long>
    ): Map<Long, AiMailAnalysisResponse> {
        if (redisTemplate == null || uids.isEmpty()) {
            return emptyMap()
        }
        val uidList = ArrayList(uids)
        val results: List<Any?>? = try {
            redisTemplate.executePipelined(object : SessionCallback<Any?> {
                @Suppress("UNCHECKED_CAST")
                @Throws(DataAccessException::class)
                override fun <K : Any, V : Any> execute(operations: RedisOperations<K, V>): Any? {
                    val valueOps = operations.opsForValue() as org.springframework.data.redis.core.ValueOperations<String, Any>
                    for (uid in uidList) {
                        valueOps.get(buildKey(userKey, folder, uid))
                    }
                    return null
                }
            })
        } catch (e: Exception) {
            log.warn("RedisAiAnalysisCache getBatch failed for [{}] folder:{}: {}", userKey, folder, e.message)
            return emptyMap()
        }

        if (results == null) {
            return emptyMap()
        }
        val map = HashMap<Long, AiMailAnalysisResponse>()
        for (i in uidList.indices) {
            if (i >= results.size) break
            val raw = results[i] ?: continue
            val dto = RedisCacheSupport.convertValue(raw, AiMailAnalysisResponse::class.java, objectMapper, log)
            if (dto != null) {
                map[uidList[i]] = dto
            }
        }
        return map
    }

    override fun put(
        userKey: String,
        folder: String,
        uid: Long,
        result: AiMailAnalysisResponse,
        ttl: Duration?
    ) {
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        val key = buildKey(userKey, folder, uid)
        RedisCacheSupport.setValue(redisTemplate, key, result, effectiveTtl, log)
    }

    override fun evictBatch(userKey: String, folder: String, uids: Collection<Long>) {
        if (redisTemplate == null || uids.isEmpty()) return
        try {
            val keys = uids.map { buildKey(userKey, folder, it) }
            redisTemplate.delete(keys)
        } catch (e: Exception) {
            log.warn("RedisAiAnalysisCache evictBatch failed for [{}] folder:{}: {}", userKey, folder, e.message)
        }
    }

    override fun evictFolder(userKey: String, folder: String) {
        if (redisTemplate == null) return
        RedisCacheSupport.unlinkByPattern(redisTemplate, "${buildFolderPrefix(userKey, folder)}*", log)
    }

    override fun transferBatch(
        userKey: String,
        sourceFolder: String,
        targetFolder: String,
        sourceUids: List<Long>,
        destUids: List<Long>
    ) {
        if (redisTemplate == null) return
        val limit = min(sourceUids.size, destUids.size)
        if (limit <= 0) return

        for (i in 0 until limit) {
            val srcUid = sourceUids[i]
            val destUid = destUids[i]
            if (destUid <= 0) continue

            try {
                val srcKey = buildKey(userKey, sourceFolder, srcUid)
                val value = redisTemplate.opsForValue().get(srcKey) ?: continue
                val ttlSeconds = redisTemplate.getExpire(srcKey, TimeUnit.SECONDS)
                val ttl = if (ttlSeconds > 0) {
                    Duration.ofSeconds(ttlSeconds)
                } else {
                    defaultTtl
                }
                val destKey = buildKey(userKey, targetFolder, destUid)
                RedisCacheSupport.setValue(redisTemplate, destKey, value, ttl, log)
                redisTemplate.delete(srcKey)
            } catch (e: Exception) {
                log.warn("RedisAiAnalysisCache transfer failed for uid [{}] -> [{}]: {}", srcUid, destUid, e.message)
            }
        }
    }

    override fun clear() {
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX*", log)
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisAiAnalysisCacheService::class.java)
        private const val KEY_PREFIX = "mail:ai-analysis:"
    }
}
