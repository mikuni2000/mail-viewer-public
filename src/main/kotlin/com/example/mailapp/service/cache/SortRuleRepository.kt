package com.example.mailapp.service.cache

import com.example.mailapp.dto.SortRuleDto

/**
 * アカウントごとの振り分けルール永続化リポジトリ。
 * cache.type（in-memory / redis）に応じて実装が切り替わります。
 */
interface SortRuleRepository {

    /**
     * 保存済みルールを返す（未保存なら空リスト）。
     * @throws IllegalStateException 読み込みに失敗した場合。ルールなしと混同すると全メールがアーカイブへ振り分けられるため、空リストで代用しないこと
     */
    fun getRules(userKey: String): List<SortRuleDto>

    fun saveRules(userKey: String, rules: List<SortRuleDto>)
}
