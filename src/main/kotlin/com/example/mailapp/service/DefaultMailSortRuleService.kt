package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.service.cache.SortRuleRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

@Service
class DefaultMailSortRuleService @Autowired constructor(
    private val imapProperties: ImapProperties?,
    @Autowired(required = false) private val sortRuleRepository: SortRuleRepository? = null
) : MailSortRuleService {

    constructor(imapProperties: ImapProperties?) : this(imapProperties, null)

    override fun getRules(userKey: String): List<SortRuleDto> =
        sortRuleRepository?.getRules(userKey) ?: emptyList()

    override fun matchRule(rules: List<SortRuleDto>, header: CachedHeaderDto): SortRuleDto? {
        if (rules.isEmpty()) return null
        val sender = SenderIdentity.from(header.fromHeader) ?: return null
        return sender.candidates.firstNotNullOfOrNull { value -> rules.find { it.value == value } }
    }

    override fun resolveArchiveFolder(folders: List<FolderDto>): String {
        folders.find { it.role == FolderRole.ARCHIVE }?.let { return it.fullName ?: "Archive" }
        val firstPattern = imapProperties?.folderPatterns?.archivePatterns?.split(",")?.firstOrNull()?.trim()
        return if (firstPattern.isNullOrEmpty()) "Archive" else firstPattern
    }
}
