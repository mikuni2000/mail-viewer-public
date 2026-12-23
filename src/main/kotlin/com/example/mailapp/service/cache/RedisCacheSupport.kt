package com.example.mailapp.service.cache

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.Logger
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.ScanOptions
import java.time.Duration

/**
 * Redis キャッシュサービス群（Header / DomainInfo / SortIndex）で共通利用するユーティリティ。
 * - 非ブロッキングな SCAN + UNLINK バッチ削除
 * - Jackson ObjectMapper を用いた安全な型変換
 * - Redis 一時障害・タイムアウト時の Graceful Degradation（フェイルセーフ）補助
 */
object RedisCacheSupport {

    private const val SCAN_BATCH_SIZE = 100

    /**
     * 有効な正の Duration であるかを判定し、無効な場合は fallback を返します。
     */
    fun resolveTtl(candidate: Duration?, fallback: Duration): Duration {
        if (candidate != null && !candidate.isZero && !candidate.isNegative) {
            return candidate
        }
        return fallback
    }

    /**
     * Redis から取得したオブジェクトを指定の型へ安全に変換します。
     */
    fun <T> convertValue(obj: Any?, targetType: Class<T>, objectMapper: ObjectMapper, log: Logger): T? {
        if (obj == null) {
            return null
        }
        if (targetType.isInstance(obj)) {
            return targetType.cast(obj)
        }
        return try {
            objectMapper.convertValue(obj, targetType)
        } catch (e: Exception) {
            log.warn("Failed to convert Redis cached value to {}: {}", targetType.simpleName, e.message)
            null
        }
    }

    /**
     * 単一キーから値を取得します（slidingTtl 指定時は GETEX で有効期限を延長）。
     * Redis 通信エラー時は警告ログを出力して null（キャッシュミス扱い）を返します。
     */
    fun <T> getValue(
        redisTemplate: RedisTemplate<String, Any>?,
        key: String?,
        slidingTtl: Duration?,
        targetType: Class<T>,
        objectMapper: ObjectMapper,
        log: Logger
    ): T? {
        if (redisTemplate == null || key == null) {
            return null
        }
        return try {
            val raw = if (slidingTtl != null && !slidingTtl.isZero && !slidingTtl.isNegative) {
                redisTemplate.opsForValue().getAndExpire(key, slidingTtl)
            } else {
                redisTemplate.opsForValue().get(key)
            }
            convertValue(raw, targetType, objectMapper, log)
        } catch (e: Exception) {
            log.warn("Redis get failed for key [{}] (falling back to cache miss): {}", key, e.message)
            null
        }
    }

    /**
     * 単一キーへ TTL 付きで値を保存します。
     * Redis 通信エラー時は警告ログを出力して処理を継続します。
     */
    fun setValue(
        redisTemplate: RedisTemplate<String, Any>?,
        key: String?,
        value: Any?,
        ttl: Duration,
        log: Logger
    ) {
        if (redisTemplate == null || key == null || value == null) {
            return
        }
        try {
            redisTemplate.opsForValue().set(key, value, ttl)
        } catch (e: Exception) {
            log.warn("Redis set failed for key [{}]: {}", key, e.message)
        }
    }

    /**
     * 指定パターンに一致するキーを非ブロッキング走査（SCAN）し、100件単位で非同期削除（UNLINK）します。
     */
    fun unlinkByPattern(
        redisTemplate: RedisTemplate<String, Any>?,
        pattern: String?,
        log: Logger
    ) {
        if (redisTemplate == null || pattern.isNullOrBlank()) {
            return
        }
        val options = ScanOptions.scanOptions().match(pattern).count(SCAN_BATCH_SIZE.toLong()).build()
        val keysToDelete = HashSet<String>()
        try {
            redisTemplate.scan(options).use { cursor ->
                while (cursor.hasNext()) {
                    keysToDelete.add(cursor.next())
                    if (keysToDelete.size >= SCAN_BATCH_SIZE) {
                        redisTemplate.unlink(keysToDelete)
                        keysToDelete.clear()
                    }
                }
                if (keysToDelete.isNotEmpty()) {
                    redisTemplate.unlink(keysToDelete)
                }
            }
        } catch (e: Exception) {
            log.warn("Error scanning/unlinking Redis keys for pattern [{}]: {}", pattern, e.message)
        }
    }
}
