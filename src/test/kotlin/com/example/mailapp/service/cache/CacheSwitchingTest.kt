package com.example.mailapp.service.cache

import com.example.mailapp.config.RedisConfig
import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration
import org.springframework.boot.convert.ApplicationConversionService
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

internal class CacheSwitchingTest {

    @Configuration
    open class TestObjectMapperConfig {
        @Bean
        open fun objectMapper(): ObjectMapper = ObjectMapper()
    }

    private val contextRunner = ApplicationContextRunner()
        .withInitializer { context ->
            context.beanFactory.setConversionService(ApplicationConversionService.getSharedInstance())
        }
        .withConfiguration(AutoConfigurations.of(RedisAutoConfiguration::class.java))
        .withUserConfiguration(
            TestObjectMapperConfig::class.java,
            RedisConfig::class.java,
            InMemoryHeaderCacheService::class.java,
            InMemoryDomainInfoCacheService::class.java,
            InMemorySortIndexCacheService::class.java,
            RedisHeaderCacheService::class.java,
            RedisDomainInfoCacheService::class.java,
            RedisSortIndexCacheService::class.java
        )

    @Test
    @DisplayName("cache.type 未指定時はデフォルトで in-memory 実装が有効になること")
    fun testDefaultToInMemory() {
        contextRunner.run { context ->
            assertThat(context).hasSingleBean(HeaderCacheService::class.java)
            assertThat(context).hasSingleBean(DomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(SortIndexCacheService::class.java)
            assertThat(context).hasSingleBean(InMemoryHeaderCacheService::class.java)
            assertThat(context).hasSingleBean(InMemoryDomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(InMemorySortIndexCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisHeaderCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisDomainInfoCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisSortIndexCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisConfig::class.java)
        }
    }

    @Test
    @DisplayName("cache.type=in-memory 指定時は in-memory 実装が有効になること")
    fun testExplicitInMemory() {
        contextRunner.withPropertyValues("cache.type=in-memory").run { context ->
            assertThat(context).hasSingleBean(HeaderCacheService::class.java)
            assertThat(context).hasSingleBean(DomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(SortIndexCacheService::class.java)
            assertThat(context).hasSingleBean(InMemoryHeaderCacheService::class.java)
            assertThat(context).hasSingleBean(InMemoryDomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(InMemorySortIndexCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisHeaderCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisDomainInfoCacheService::class.java)
            assertThat(context).doesNotHaveBean(RedisSortIndexCacheService::class.java)
        }
    }

    @Test
    @DisplayName("cache.type=redis 指定時は redis 実装が有効になること")
    fun testRedisConfiguration() {
        contextRunner.withPropertyValues("cache.type=redis").run { context ->
            assertThat(context).hasSingleBean(HeaderCacheService::class.java)
            assertThat(context).hasSingleBean(DomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(SortIndexCacheService::class.java)
            assertThat(context).hasSingleBean(RedisHeaderCacheService::class.java)
            assertThat(context).hasSingleBean(RedisDomainInfoCacheService::class.java)
            assertThat(context).hasSingleBean(RedisSortIndexCacheService::class.java)
            assertThat(context).hasSingleBean(RedisConfig::class.java)
            assertThat(context).doesNotHaveBean(InMemoryHeaderCacheService::class.java)
            assertThat(context).doesNotHaveBean(InMemoryDomainInfoCacheService::class.java)
            assertThat(context).doesNotHaveBean(InMemorySortIndexCacheService::class.java)
        }
    }
}
