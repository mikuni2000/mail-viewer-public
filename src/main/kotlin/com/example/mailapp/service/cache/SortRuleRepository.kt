package com.example.mailapp.service.cache

import com.example.mailapp.dto.SortRuleDto

/**
 * アカウントごとの振り分けルール永続化リポジトリ。
 * cache.type（in-memory / redis）に応じて実装が切り替わります。
 */
interface SortRuleRepository {

    fun getRules(userKey: String): List<SortRuleDto>

    fun saveRules(userKey: String, rules: List<SortRuleDto>)
}
