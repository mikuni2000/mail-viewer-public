package com.example.mailapp.config

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.convert.DurationStyle
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer
import org.springframework.data.redis.serializer.RedisSerializer
import org.springframework.session.config.SessionRepositoryCustomizer
import org.springframework.session.data.redis.RedisSessionRepository
import org.springframework.session.data.redis.config.ConfigureRedisAction
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession
import java.time.temporal.ChronoUnit

/**
 * Spring Session (Redis) 設定。
 * spring.session.store-type=redis が指定された場合のみ有効化されます。
 */
@Configuration
@ConditionalOnProperty(name = ["spring.session.store-type"], havingValue = "redis")
@EnableRedisHttpSession(redisNamespace = "\${spring.session.redis.namespace:mail:session}")
class RedisSessionConfig {

    @Bean
    @ConditionalOnMissingBean(name = ["springSessionDefaultRedisSerializer"])
    fun springSessionDefaultRedisSerializer(objectMapper: ObjectMapper): RedisSerializer<Any> =
        GenericJackson2JsonRedisSerializer(objectMapper)

    @Bean
    fun redisSessionTimeoutCustomizer(
        @Value("\${server.servlet.session.timeout:48h}") sessionTimeout: String
    ): SessionRepositoryCustomizer<RedisSessionRepository> =
        SessionRepositoryCustomizer { repository ->
            val parsed = DurationStyle.detectAndParse(sessionTimeout.trim(), ChronoUnit.SECONDS)
            repository.setDefaultMaxInactiveInterval(parsed)
        }

    companion object {
        /**
         * AWS ElastiCache 等のマネージド Redis 環境で CONFIG コマンド実行によるエラーを回避するための設定。
         */
        @Bean
        fun configureRedisAction(): ConfigureRedisAction = ConfigureRedisAction.NO_OP
    }
}
