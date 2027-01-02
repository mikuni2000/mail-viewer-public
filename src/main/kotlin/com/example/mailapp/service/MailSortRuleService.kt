package com.example.mailapp.service

import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.SortRuleDto

/**
 * メールの振り分け先を判定するサービス。
 */
interface MailSortRuleService {

    /**
     * 指定ユーザーの振り分け設定を取得する。
     */
    fun getRules(userKey: String): List<SortRuleDto> = emptyList()

    /**
     * 差出人の組織ドメイン → フルドメイン → フルアドレスの順に設定をたどり、振り分け先が決まっている設定を返す。
     * まだ決めていない差出人は null。
     */
    fun matchRule(rules: List<SortRuleDto>, header: CachedHeaderDto): SortRuleDto? = null

    /**
     * アーカイブフォルダーの名前を決定する。
     */
    fun resolveArchiveFolder(folders: List<FolderDto>): String
}
