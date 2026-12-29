package com.example.mailapp.service.cache

import com.example.mailapp.dto.SortRuleDto
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * インメモリによる振り分けルール保持実装（テスト・開発用）。
 * ローカルファイルへの永続化は行いません。
 */
@Service
@ConditionalOnProperty(name = ["cache.type"], havingValue = "in-memory", matchIfMissing = true)
class InMemorySortRuleRepository : SortRuleRepository {

    private val store = ConcurrentHashMap<String, List<SortRuleDto>>()

    override fun getRules(userKey: String): List<SortRuleDto> {
        if (userKey.isBlank()) return emptyList()
        return store[userKey] ?: emptyList()
    }

    override fun saveRules(userKey: String, rules: List<SortRuleDto>) {
        if (userKey.isBlank()) return
        store[userKey] = rules.toList()
    }
}
