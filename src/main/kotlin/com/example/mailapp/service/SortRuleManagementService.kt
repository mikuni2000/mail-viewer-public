package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleImportResponse
import com.example.mailapp.service.cache.SortRuleRepository
import org.springframework.stereotype.Service
import java.io.InputStream

/**
 * 振り分け設定の取得・検証・保存・XML の読み取りを統括するサービス。
 */
@Service
class SortRuleManagementService(
    private val repository: SortRuleRepository
) {

    fun getRules(userKey: String): List<SortRuleDto> = repository.getRules(userKey)

    fun saveRules(
        userKey: String,
        rules: List<SortRuleDto>,
        folders: List<FolderDto> = emptyList()
    ): List<SortRuleDto> {
        val normalized = validateAndNormalize(rules, folders)
        repository.saveRules(userKey, normalized)
        return normalized
    }

    /**
     * XML を検証・正規化して返す。保存はしない（利用者が内容を確認し、[saveRules] で確定する）。
     * 振り分け先のフォルダーを使えない設定は取り込まず、差出人を知らせる。
     */
    fun parseXml(inputStream: InputStream, folders: List<FolderDto> = emptyList()): SortRuleImportResponse {
        val (usable, skipped) = SortRuleXmlParser.parse(inputStream)
            .partition { resolveTargetFolder(it.targetFolder, folders) != null }
        return SortRuleImportResponse(
            rules = validateAndNormalize(usable, folders),
            skippedValues = skipped.map { it.value }
        )
    }

    fun validateAndNormalize(rules: List<SortRuleDto>, folders: List<FolderDto> = emptyList()): List<SortRuleDto> {
        val normalized = rules.map { normalize(it, folders) }

        val seen = HashSet<String>()
        for (rule in normalized) {
            if (!seen.add(rule.value)) {
                throw IllegalArgumentException("「${rule.value}」の設定が重複しています")
            }
        }
        if (normalized.size > MAX_SORT_RULES) {
            throw IllegalArgumentException("振り分け設定は最大${MAX_SORT_RULES}件までです（現在 ${normalized.size} 件）")
        }
        return normalized
    }

    private fun normalize(rule: SortRuleDto, folders: List<FolderDto>): SortRuleDto {
        val raw = rule.value.trim().lowercase()
        val value = (if ('@' in raw) SenderIdentity.ofAddress(raw)?.address else raw.takeIf(SenderIdentity::isDomain))
            ?: throw IllegalArgumentException("差出人（${rule.value}）が正しくありません")
        val targetFolder = resolveTargetFolder(rule.targetFolder, folders)
            ?: throw IllegalArgumentException("「$value」の振り分け先フォルダー（${rule.targetFolder}）は指定できません")
        return SortRuleDto(value, targetFolder)
    }

    /**
     * 振り分け先にできるフォルダーの正式な名前を返す。できなければ null。
     * フォルダー一覧を取得できなかったときは、名前が入っていることだけを確かめる。
     */
    private fun resolveTargetFolder(raw: String, folders: List<FolderDto>): String? {
        val name = raw.trim()
        if (name.isEmpty()) return null
        if (folders.isEmpty()) return name
        return folders.find {
            it.holdsMessages && !it.role.isSortTargetRestricted() && name.equals(it.fullName, ignoreCase = true)
        }?.fullName
    }

    /**
     * フォルダー名変更に伴い、振り分け先フォルダー名を追従更新する。
     * @return 更新された設定の件数
     */
    fun renameTargetFolder(userKey: String, oldFolder: String, newFolder: String): Int {
        val trimmedOld = oldFolder.trim()
        val trimmedNew = newFolder.trim()
        if (trimmedOld.isEmpty() || trimmedNew.isEmpty() || trimmedOld.equals(trimmedNew, ignoreCase = true)) {
            return 0
        }
        val rules = repository.getRules(userKey)
        var updatedCount = 0
        val updatedRules = rules.map { rule ->
            val current = rule.targetFolder
            val followsRename = current.equals(trimmedOld, ignoreCase = true) ||
                current.startsWith("$trimmedOld/", ignoreCase = true) ||
                current.startsWith("$trimmedOld.", ignoreCase = true)
            if (followsRename) {
                updatedCount++
                rule.copy(targetFolder = trimmedNew + current.substring(trimmedOld.length))
            } else {
                rule
            }
        }
        if (updatedCount > 0) {
            repository.saveRules(userKey, updatedRules)
        }
        return updatedCount
    }
}
