package com.example.mailapp.service

import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.SortRuleDto
import java.util.Optional

/**
 * メールの振り分け（自動整理）ルール照合サービス。
 * ルール管理画面の導入時に容易に拡張できる設計としています。
 */
interface MailSortRuleService {

    /**
     * 指定ユーザーの有効/無効を含む振り分けルール一覧を取得する。
     */
    fun getRules(userKey: String): List<SortRuleDto> = emptyList()

    /**
     * 指定されたルールリストを上から順に評価し、最初に合致したルールを返却する。
     */
    fun matchRule(rules: List<SortRuleDto>, header: CachedHeaderDto): SortRuleDto? = null

    /**
     * メールのヘッダーメタデータに基づき、合致する移動先フォルダー名を返却する。
     * ルールに合致しない場合は Optional.empty() を返却する。
     *
     * @param username      ログインユーザー名
     * @param currentFolder 現在のフォルダー名
     * @param header        メールヘッダーメタデータ
     * @return 合致した移動先フォルダー名（未合致時は empty）
     */
    fun matchTargetFolder(username: String, currentFolder: String, header: CachedHeaderDto): Optional<String>

    /**
     * ルール非合致時の退避先フォルダー名（アーカイブフォルダー）を決定する。
     *
     * @param username      ログインユーザー名
     * @param currentFolder 現在のフォルダー名
     * @param folders       ユーザーのフォルダー一覧
     * @return 退避先フォルダー名
     */
    fun resolveFallbackFolder(username: String, currentFolder: String, folders: List<FolderDto>): String
}
