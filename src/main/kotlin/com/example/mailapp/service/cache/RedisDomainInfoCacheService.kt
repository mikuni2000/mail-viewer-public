package com.example.mailapp.service.cache

import com.example.mailapp.dto.DomainInfoDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * Redis を利用したドメイン情報（RDAP/WHOIS）キャッシュ実装。
 * キー規則: domain:info:{registrableDomain}
 * スライディング有効期限（取得時のTTL延長）および Redis 一時障害時のフェイルセーフに対応。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "redis")
class RedisDomainInfoCacheService(
    private val redisTemplate: RedisTemplate<String, Any>?,
    objectMapper: ObjectMapper?,
    @Value("\${cache.domain.ttl:6h}") defaultTtl: Duration?
) : DomainInfoCacheService {

    private val objectMapper: ObjectMapper = objectMapper ?: JsonMapper.builder().findAndAddModules().build()
    private val defaultTtl: Duration = RedisCacheSupport.resolveTtl(defaultTtl, Duration.ofHours(6))

    private fun buildKey(domain: String): String = KEY_PREFIX + domain

    override fun get(domain: String?): DomainInfoDto? = get(domain, null)

    override fun get(domain: String?, slidingTtl: Duration?): DomainInfoDto? {
        if (domain == null) {
            return null
        }
        return RedisCacheSupport.getValue(
            redisTemplate,
            buildKey(domain),
            slidingTtl,
            DomainInfoDto::class.java,
            objectMapper,
            log
        )
    }

    override fun put(domain: String?, domainInfo: DomainInfoDto?) {
        put(domain, domainInfo, defaultTtl)
    }

    override fun put(domain: String?, domainInfo: DomainInfoDto?, ttl: Duration?) {
        if (domain == null || domainInfo == null) {
            return
        }
        val effectiveTtl = RedisCacheSupport.resolveTtl(ttl, defaultTtl)
        RedisCacheSupport.setValue(redisTemplate, buildKey(domain), domainInfo, effectiveTtl, log)
    }

    override fun evict(domain: String?) {
        if (redisTemplate == null || domain == null) {
            return
        }
        try {
            redisTemplate.delete(buildKey(domain))
        } catch (e: Exception) {
            log.warn("RedisDomainInfoCache delete failed for domain [{}]: {}", domain, e.message)
        }
    }

    override fun clear() {
        RedisCacheSupport.unlinkByPattern(redisTemplate, "$KEY_PREFIX*", log)
    }

    companion object {
        private val log = LoggerFactory.getLogger(RedisDomainInfoCacheService::class.java)
        private const val KEY_PREFIX = "domain:info:"
    }
}
