package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.normalizeSortRuleDomain
import com.example.mailapp.service.cache.SortRuleRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.util.Optional

@Service
class DefaultMailSortRuleService @Autowired constructor(
    private val imapProperties: ImapProperties?,
    @Autowired(required = false) private val sortRuleRepository: SortRuleRepository? = null
) : MailSortRuleService {

    constructor(imapProperties: ImapProperties?) : this(imapProperties, null)

    override fun getRules(userKey: String): List<SortRuleDto> =
        sortRuleRepository?.getRules(userKey) ?: emptyList()

    override fun matchRule(rules: List<SortRuleDto>, header: CachedHeaderDto): SortRuleDto? {
        if (rules.isEmpty()) {
            return null
        }
        for (rule in rules) {
            if (!rule.enabled || rule.targetFolder.isBlank() || rule.conditions.isEmpty()) {
                continue
            }
            val allMatched = rule.conditions.all { cond -> matchesCondition(cond, header) }
            if (allMatched) {
                return rule
            }
        }
        return null
    }

    override fun matchTargetFolder(
        username: String,
        currentFolder: String,
        header: CachedHeaderDto
    ): Optional<String> {
        val rules = sortRuleRepository?.getRules(username) ?: return Optional.empty()
        val matched = matchRule(rules, header) ?: return Optional.empty()
        return Optional.of(matched.targetFolder)
    }

    private fun matchesCondition(cond: SortRuleConditionDto, header: CachedHeaderDto): Boolean {
        val query = cond.value
        if (query.isEmpty()) return false
        val ignoreCase = !cond.caseSensitive

        return when (cond.field) {
            SortRuleField.FROM_DOMAIN -> {
                val normalizedQuery = normalizeSortRuleDomain(query)
                if (normalizedQuery.isEmpty()) return false
                val senderDomain = resolveFromDomain(header) ?: return false
                senderDomain == normalizedQuery || senderDomain.endsWith(".$normalizedQuery")
            }
            SortRuleField.FROM -> {
                val fromText = resolveFromText(header)
                fromText.contains(query, ignoreCase = ignoreCase)
            }
            SortRuleField.TO_OR_CC -> {
                val toMatch = header.to?.contains(query, ignoreCase = ignoreCase) == true
                val ccMatch = header.cc?.contains(query, ignoreCase = ignoreCase) == true
                toMatch || ccMatch
            }
            SortRuleField.SUBJECT -> {
                header.subject?.contains(query, ignoreCase = ignoreCase) == true
            }
        }
    }

    private fun resolveFromDomain(header: CachedHeaderDto): String? {
        val domain = header.fromHeader?.domain?.trim()?.lowercase()
        if (!domain.isNullOrEmpty()) {
            return domain
        }
        val address = header.fromHeader?.address?.trim()
        if (!address.isNullOrEmpty()) {
            val atIdx = address.lastIndexOf('@')
            if (atIdx >= 0 && atIdx + 1 < address.length) {
                return address.substring(atIdx + 1).trim().lowercase().ifEmpty { null }
            }
        }
        val raw = header.fromHeader?.raw?.trim() ?: return null
        val angleStart = raw.lastIndexOf('<')
        val angleEnd = raw.lastIndexOf('>')
        val addrPart = if (angleStart >= 0 && angleEnd > angleStart) {
            raw.substring(angleStart + 1, angleEnd)
        } else {
            raw
        }
        val atIdx = addrPart.lastIndexOf('@')
        if (atIdx >= 0 && atIdx + 1 < addrPart.length) {
            return addrPart.substring(atIdx + 1).trim().lowercase().ifEmpty { null }
        }
        return null
    }

    private fun resolveFromText(header: CachedHeaderDto): String {
        val raw = header.fromHeader?.raw
        if (!raw.isNullOrBlank()) {
            return raw
        }
        return listOfNotNull(header.fromHeader?.name, header.fromHeader?.address)
            .joinToString(" ")
    }

    override fun resolveFallbackFolder(
        username: String,
        currentFolder: String,
        folders: List<FolderDto>
    ): String {
        for (f in folders) {
            if (f.role == FolderRole.ARCHIVE) {
                return f.fullName ?: "Archive"
            }
        }
        val patterns = imapProperties?.folderPatterns?.archivePatterns ?: "Archive"
        if (patterns.isNotBlank()) {
            val parts = patterns.split(",")
            if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                return parts[0].trim()
            }
        }
        return "Archive"
    }
}
