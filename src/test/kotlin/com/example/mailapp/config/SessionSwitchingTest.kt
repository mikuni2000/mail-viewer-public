package com.example.mailapp.config

import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration
import org.springframework.boot.test.context.runner.WebApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.connection.RedisConnection
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.session.SessionRepository
import org.springframework.session.data.redis.RedisSessionRepository
import org.springframework.session.web.http.SessionRepositoryFilter
import java.time.Duration

internal class SessionSwitchingTest {

    @Configuration
    open class TestConfig {
        @Bean
        open fun objectMapper(): ObjectMapper = JsonMapper.builder().findAndAddModules().build()

        @Bean
        open fun redisConnectionFactory(): RedisConnectionFactory {
            val factory = Mockito.mock(RedisConnectionFactory::class.java)
            val connection = Mockito.mock(RedisConnection::class.java)
            Mockito.lenient().`when`(factory.connection).thenReturn(connection)
            return factory
        }
    }

    private val contextRunner = WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration::class.java))
        .withUserConfiguration(
            TestConfig::class.java,
            RedisConfig::class.java,
            RedisSessionConfig::class.java
        )

    @Test
    @DisplayName("spring.session.store-type 未指定時はセッションリポジトリBeanが生成されない（インメモリ動作）こと")
    fun testDefaultToNone() {
        contextRunner.run { context ->
            assertThat(context).doesNotHaveBean(SessionRepository::class.java)
            assertThat(context).doesNotHaveBean(SessionRepositoryFilter::class.java)
        }
    }

    @Test
    @DisplayName("spring.session.store-type=none 指定時はセッションリポジトリBeanが生成されないこと")
    fun testExplicitNone() {
        contextRunner.withPropertyValues("spring.session.store-type=none").run { context ->
            assertThat(context).doesNotHaveBean(SessionRepository::class.java)
            assertThat(context).doesNotHaveBean(SessionRepositoryFilter::class.java)
        }
    }

    @Test
    @DisplayName("spring.session.store-type=redis 指定時は Redis セッションリポジトリが有効化され、タイムアウトが反映されること")
    fun testRedisSessionStore() {
        contextRunner
            .withPropertyValues(
                "spring.session.store-type=redis",
                "server.servlet.session.timeout=6h"
            )
            .run { context ->
                assertThat(context).hasSingleBean(SessionRepository::class.java)
                assertThat(context).hasSingleBean(SessionRepositoryFilter::class.java)
                val repo = context.getBean(RedisSessionRepository::class.java)
                val field = RedisSessionRepository::class.java.getDeclaredField("defaultMaxInactiveInterval")
                field.isAccessible = true
                assertThat(field.get(repo)).isEqualTo(Duration.ofHours(6))
            }
    }
}
