package com.example.mailapp.service.cache

import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.SortRuleStorageDto
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.kotlinModule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.Mock
import org.mockito.Mockito.`when`
import org.mockito.junit.jupiter.MockitoExtension
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.RedisTemplate
import org.springframework.data.redis.core.ValueOperations

@ExtendWith(MockitoExtension::class)
internal class RedisSortRuleRepositoryTest {

    @Mock
    private lateinit var redisTemplate: RedisTemplate<String, Any>

    @Mock
    private lateinit var values: ValueOperations<String, Any>

    private val mapper = JsonMapper.builder().addModule(kotlinModule()).build()
    private lateinit var repository: RedisSortRuleRepository

    @BeforeEach
    fun setUp() {
        `when`(redisTemplate.opsForValue()).thenReturn(values)
        repository = RedisSortRuleRepository(redisTemplate, mapper)
    }

    @Test
    fun `未保存なら空リストを返す`() {
        assertEquals(emptyList<SortRuleDto>(), repository.getRules(USER))
    }

    @Test
    fun `保存済みルールをMap形式からも復元する`() {
        val rule = SortRuleDto("r1", listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "請求", false)), "Bills", true)
        `when`(values.get(KEY)).thenReturn(mapper.convertValue(SortRuleStorageDto(listOf(rule)), Map::class.java))

        assertEquals(listOf(rule), repository.getRules(USER))
    }

    @Test
    fun `Redis障害はルールなしと区別して例外にする`() {
        `when`(values.get(KEY)).thenThrow(RedisConnectionFailureException("down"))

        assertThrows(IllegalStateException::class.java) { repository.getRules(USER) }
    }

    @Test
    fun `壊れたデータもルールなしと区別して例外にする`() {
        `when`(values.get(KEY)).thenReturn("broken")

        assertThrows(IllegalStateException::class.java) { repository.getRules(USER) }
    }

    companion object {
        private const val USER = "default:user@example.com"
        private const val KEY = "mail:sort-rules:$USER"
    }
}
