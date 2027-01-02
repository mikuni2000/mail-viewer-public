package com.example.mailapp.service

import com.example.mailapp.config.AiProperties
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.service.cache.InMemoryAiAnalysisCacheService
import com.example.mailapp.service.cache.InMemoryHeaderCacheService
import com.example.mailapp.service.cache.InMemorySortIndexCacheService

/** Spring を使わない単体テスト用に、インメモリ実装で [ImapMailService] を組み立てる。 */
internal fun createImapMailService(
    props: ImapProperties = ImapProperties()
) = ImapMailService(
    imapProperties = props,
    connections = ImapConnectionFactory(props),
    folderSupport = ImapFolderSupport(props),
    htmlSanitizerService = HtmlSanitizerService(),
    domainAuthService = DomainAuthService(props),
    mailSortRuleService = DefaultMailSortRuleService(props),
    headerCacheService = InMemoryHeaderCacheService(),
    sortIndexCacheService = InMemorySortIndexCacheService(),
    aiAnalysisCacheService = InMemoryAiAnalysisCacheService(),
    aiProperties = AiProperties()
)
