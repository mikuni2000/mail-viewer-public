package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.normalizeSortRuleDomain
import com.example.mailapp.service.cache.SortRuleRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.io.InputStream
import java.util.UUID

/**
 * 振り分けルールの取得・検証・保存・XMLインポートを統括するサービス。
 */
@Service
class SortRuleManagementService @Autowired constructor(
    private val repository: SortRuleRepository,
    @Autowired(required = false) private val imapProperties: ImapProperties? = null
) {

    fun getRules(userKey: String): List<SortRuleDto> {
        return repository.getRules(userKey)
    }

    fun saveRules(
        userKey: String,
        rules: List<SortRuleDto>,
        folders: List<FolderDto> = emptyList()
    ): List<SortRuleDto> {
        val normalized = validateAndNormalize(rules, folders, sanitizeUnknownFolders = false)
        repository.saveRules(userKey, normalized)
        return normalized
    }

    fun importXml(
        userKey: String,
        inputStream: InputStream,
        folders: List<FolderDto> = emptyList()
    ): List<SortRuleDto> {
        val parsed = SortRuleXmlParser.parse(inputStream)
        val normalized = validateAndNormalize(parsed, folders, sanitizeUnknownFolders = true)
        repository.saveRules(userKey, normalized)
        return normalized
    }

    fun validateAndNormalize(
        rules: List<SortRuleDto>,
        folders: List<FolderDto> = emptyList(),
        sanitizeUnknownFolders: Boolean = false
    ): List<SortRuleDto> {
        if (rules.size > MAX_SORT_RULES) {
            throw IllegalArgumentException("振り分けルールは最大${MAX_SORT_RULES}件までです（現在 ${rules.size} 件）")
        }

        val restrictedNames = buildRestrictedFolderNames(folders)
        val selectableFolders = buildSelectableFolderMap(folders)

        return rules.mapIndexed { index, rule ->
            val ruleNum = index + 1
            var targetFolder = rule.targetFolder.trim()
            var enabled = rule.enabled

            if (targetFolder.isNotEmpty()) {
                if (isRestrictedFolder(targetFolder, restrictedNames)) {
                    if (sanitizeUnknownFolders) {
                        targetFolder = ""
                        enabled = false
                    } else {
                        throw IllegalArgumentException("${ruleNum}件目のルールの振り分け先に送信箱・下書きフォルダー（$targetFolder）は指定できません")
                    }
                } else if (selectableFolders.isNotEmpty()) {
                    val canonical = selectableFolders[targetFolder.lowercase()]
                    if (canonical == null) {
                        if (sanitizeUnknownFolders) {
                            targetFolder = ""
                            enabled = false
                        } else if (enabled) {
                            throw IllegalArgumentException("${ruleNum}件目のルールの振り分け先フォルダー（$targetFolder）が存在しません")
                        } else {
                            targetFolder = ""
                        }
                    } else {
                        targetFolder = canonical
                    }
                }
            }

            if (targetFolder.isEmpty()) {
                if (enabled) {
                    if (sanitizeUnknownFolders) {
                        enabled = false
                    } else {
                        throw IllegalArgumentException("${ruleNum}件目のルールに振り分け先フォルダーを指定してください")
                    }
                }
            }

            if (rule.conditions.isEmpty()) {
                throw IllegalArgumentException("${ruleNum}件目のルールに少なくとも1つの条件を指定してください")
            }

            val seenKeys = mutableSetOf<String>()
            val seenFields = mutableSetOf<SortRuleField>()
            val normalizedConditions = rule.conditions.map { cond ->
                if (!seenFields.add(cond.field)) {
                    throw IllegalArgumentException(
                        "${ruleNum}件目のルール内で同じ条件項目（${SortRuleXmlParser.fieldLabel(cond.field)}）を複数指定することはできません"
                    )
                }
                if (!seenKeys.add(cond.field.exclusivityKey())) {
                    throw IllegalArgumentException(
                        "${ruleNum}件目のルール内で「差出人ドメイン」と「差出人」を同時に指定することはできません"
                    )
                }
                val normalizedValue = if (cond.field == SortRuleField.FROM_DOMAIN) {
                    normalizeSortRuleDomain(cond.value)
                } else {
                    cond.value
                }
                if (normalizedValue.isBlank()) {
                    throw IllegalArgumentException(
                        "${ruleNum}件目のルールの条件（${SortRuleXmlParser.fieldLabel(cond.field)}）に検索文字列を入力してください"
                    )
                }
                SortRuleConditionDto(
                    field = cond.field,
                    value = normalizedValue,
                    caseSensitive = if (cond.field == SortRuleField.FROM_DOMAIN) false else cond.caseSensitive
                )
            }

            SortRuleDto(
                id = rule.id.trim().ifEmpty { UUID.randomUUID().toString() },
                conditions = normalizedConditions,
                targetFolder = targetFolder,
                enabled = enabled
            )
        }
    }

    private fun buildSelectableFolderMap(folders: List<FolderDto>): Map<String, String> {
        if (folders.isEmpty()) return emptyMap()
        val map = HashMap<String, String>()
        for (f in folders) {
            if (!f.holdsMessages || f.role.isMoveRestricted()) {
                continue
            }
            val fullName = f.fullName?.trim()
            if (!fullName.isNullOrEmpty()) {
                map[fullName.lowercase()] = fullName
            }
        }
        return map
    }

    private fun buildRestrictedFolderNames(folders: List<FolderDto>): Set<String> {
        val restricted = HashSet<String>()
        for (f in folders) {
            if (f.role.isMoveRestricted()) {
                f.fullName?.trim()?.lowercase()?.let { restricted.add(it) }
                f.name?.trim()?.lowercase()?.let { restricted.add(it) }
            }
        }
        return restricted
    }

    private fun isRestrictedFolder(targetFolder: String, restrictedNames: Set<String>): Boolean {
        return restrictedNames.contains(targetFolder.trim().lowercase())
    }

    /**
     * フォルダー名変更に伴い、振り分けルールの振り分け先フォルダー名を追従更新する。
     * @return 更新されたルール件数
     */
    fun renameTargetFolder(userKey: String, oldFolder: String, newFolder: String): Int {
        val trimmedOld = oldFolder.trim()
        val trimmedNew = newFolder.trim()
        if (trimmedOld.isEmpty() || trimmedNew.isEmpty() || trimmedOld.equals(trimmedNew, ignoreCase = true)) {
            return 0
        }
        val rules = repository.getRules(userKey)
        if (rules.isEmpty()) {
            return 0
        }
        var updatedCount = 0
        val updatedRules = rules.map { rule ->
            val currentTarget = rule.targetFolder.trim()
            val nextTarget = when {
                currentTarget.equals(trimmedOld, ignoreCase = true) -> trimmedNew
                currentTarget.startsWith("$trimmedOld/", ignoreCase = true) ->
                    trimmedNew + currentTarget.substring(trimmedOld.length)
                currentTarget.startsWith("$trimmedOld.", ignoreCase = true) ->
                    trimmedNew + currentTarget.substring(trimmedOld.length)
                else -> null
            }
            if (nextTarget != null && nextTarget != rule.targetFolder) {
                updatedCount++
                rule.copy(targetFolder = nextTarget)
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
