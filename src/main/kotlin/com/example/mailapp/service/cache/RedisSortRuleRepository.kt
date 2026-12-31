package com.example.mailapp.service.cache

import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleStorageDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service

/**
 * Redis を利用したアカウント別振り分け設定永続化実装（TTLなし）。
 * キー規則: mail:sender-rules:{userKey}（以前の形式の mail:sort-rules: とは互換性がない）
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisSortRuleRepository(
    private val redisTemplate: RedisTemplate<String, Any>,
    objectMapper: ObjectMapper?
) : SortRuleRepository {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()

    private fun buildKey(userKey: String): String = "$KEY_PREFIX$userKey"

    override fun getRules(userKey: String): List<SortRuleDto> {
        if (userKey.isBlank()) return emptyList()
        val key = buildKey(userKey)
        return try {
            val raw = redisTemplate.opsForValue().get(key) ?: return emptyList()
            // 以前は「下の単位を指定する」という選択だけの行も、フォルダーを空にして保存していた
            objectMapper.convertValue(raw, SortRuleStorageDto::class.java).rules.filter { it.targetFolder.isNotBlank() }
        } catch (e: Exception) {
            log.warn("Redis get failed for sort rules key [{}]: {}", key, e.message)
            throw IllegalStateException("振り分け設定を読み込めませんでした。しばらくしてから再試行してください", e)
        }
    }

    override fun saveRules(userKey: String, rules: List<SortRuleDto>) {
        if (userKey.isBlank()) return
        val key = buildKey(userKey)
        try {
            redisTemplate.opsForValue().set(key, SortRuleStorageDto(rules.toList()))
        } catch (e: Exception) {
            log.warn("Redis set failed for sort rules key [{}]: {}", key, e.message)
            throw IllegalStateException("振り分け設定の保存に失敗しました", e)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisSortRuleRepository::class.java)
        private const val KEY_PREFIX = "mail:sender-rules:"
    }
}
