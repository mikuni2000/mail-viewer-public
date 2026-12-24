package com.example.mailapp.service.ai

import com.example.mailapp.client.MailMessageDetailClient
import com.example.mailapp.client.toCredentials
import com.example.mailapp.config.AiProperties
import com.example.mailapp.dto.AiMailAnalysisResponse
import com.example.mailapp.dto.AiPromptPreviewDto
import com.example.mailapp.dto.MailDetailDto
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.ImapConnectionFactory
import com.example.mailapp.service.cache.AiAnalysisCacheService
import org.jsoup.Jsoup
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * メールの AI 診断（キャッシュ確認・メタデータ抽出・プロバイダ呼び出し）を統括するサービス。
 */
@Service
class MailAiAnalysisService @Autowired constructor(
    private val aiProperties: AiProperties,
    private val providers: List<AiMailAnalysisProvider>,
    private val mailDetailClient: MailMessageDetailClient,
    private val cacheService: AiAnalysisCacheService
) {

    fun resolveActiveProvider(): AiMailAnalysisProvider? {
        val target = aiProperties.normalizedProvider()
        if (target == "none") return null
        return providers.firstOrNull { it.providerId.equals(target, ignoreCase = true) }
    }

    fun isEnabled(): Boolean {
        val provider = resolveActiveProvider() ?: return false
        return provider.isConfigured()
    }

    fun analyzeMessage(
        auth: AuthenticatedAccount,
        folder: String,
        uid: Long,
        refresh: Boolean = false
    ): AiMailAnalysisResponse {
        val provider = resolveActiveProvider()
            ?: throw AiAnalysisException("AI 診断機能は無効化されています (AI_PROVIDER=${aiProperties.normalizedProvider()})", 503)
        if (!provider.isConfigured()) {
            throw AiAnalysisException("AI プロバイダ (${provider.providerId}) の API キー等の設定が不足しています", 503)
        }

        val userKey = ImapConnectionFactory.buildUserKey(auth.serverId(), auth.username())
        val model = provider.modelName

        if (!refresh) {
            val cachedResult = cacheService.get(
                userKey = userKey,
                folder = folder,
                uid = uid
            )
            if (cachedResult != null) {
                return cachedResult.copy(cached = true)
            }
        }

        val detail = mailDetailClient.fetchMailDetailByUid(auth.toCredentials(), folder, uid)
            ?: throw NoSuchElementException("フォルダー [$folder] 内に UID $uid のメールが見つかりません")

        val input = buildAnalysisInput(detail)
        val result = provider.analyze(input)

        val response = AiMailAnalysisResponse(
            phishingScore = result.phishingScore,
            phishingRank = result.phishingRank,
            qualityScore = result.qualityScore,
            qualityRank = result.qualityRank,
            appliedMode = result.appliedMode,
            advice = result.advice,
            securityReasons = result.securityReasons,
            qualityReasons = result.qualityReasons,
            provider = provider.providerId,
            model = model,
            cached = false,
            analyzedAt = Instant.now().toString(),
            promptVersion = AiPromptConstants.PROMPT_VERSION
        )

        cacheService.put(
            userKey = userKey,
            folder = folder,
            uid = uid,
            result = response
        )

        return response
    }

    /**
     * AI API を呼び出さずに、対象メールに対して送信される System Prompt / User Prompt をプレビュー生成します。
     */
    fun previewPrompt(
        auth: AuthenticatedAccount,
        folder: String,
        uid: Long
    ): AiPromptPreviewDto {
        val detail = mailDetailClient.fetchMailDetailByUid(auth.toCredentials(), folder, uid)
            ?: throw NoSuchElementException("フォルダー [$folder] 内に UID $uid のメールが見つかりません")
        val input = buildAnalysisInput(detail)
        return AiPromptPreviewDto(
            promptVersion = AiPromptConstants.PROMPT_VERSION,
            systemPrompt = AiPromptConstants.SYSTEM_PROMPT,
            userPrompt = AiPromptConstants.buildUserPrompt(input)
        )
    }

    internal fun buildAnalysisInput(detail: MailDetailDto): AiMailAnalysisInput {
        val headers = parseUnfoldedHeaders(detail.rawAllHeaders)

        val htmlBody = detail.htmlBody?.takeIf { it.isNotBlank() }
        val textBody = detail.textBody?.takeIf { it.isNotBlank() }

        var linkCount = 0
        val links = mutableListOf<ExtractedMailLink>()
        var hasTrackingPixel = false
        var htmlPlainText = ""

        if (htmlBody != null) {
            val doc = Jsoup.parse(htmlBody)
            val anchorElements = doc.select("a[href]")
            linkCount = anchorElements.size
            for (anchor in anchorElements) {
                if (links.size >= MAX_LINKS) break
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) continue
                val text = anchor.text().trim().replace(Regex("\\s+"), " ")
                    .ifEmpty { "(画像・アイコンリンク)" }
                    .take(120)
                links.add(ExtractedMailLink(text = text, href = href.take(500)))
            }
            hasTrackingPixel = doc.select("img").any { img ->
                val w = img.attr("width").trim()
                val h = img.attr("height").trim()
                val style = img.attr("style").lowercase()
                (w == "1" && h == "1") ||
                    (w == "0" && h == "0") ||
                    (style.contains("width:1px") && style.contains("height:1px")) ||
                    (style.contains("width: 1px") && style.contains("height: 1px"))
            }
            htmlPlainText = doc.text()
        }

        val rawBody = textBody ?: htmlPlainText
        val normalizedExcerpt = rawBody
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
            .take(MAX_BODY_CHARS)

        return AiMailAnalysisInput(
            subject = detail.subject,
            from = detail.from,
            replyTo = detail.replyTo,
            returnPath = headers["return-path"],
            authenticationResults = headers["authentication-results"]?.take(1000),
            spfStatus = detail.authResult?.spf?.status,
            dkimStatus = detail.authResult?.dkim?.status,
            dmarcStatus = detail.authResult?.dmarc?.status,
            listUnsubscribe = headers["list-unsubscribe"],
            listUnsubscribePost = headers["list-unsubscribe-post"],
            hasTextPart = textBody != null,
            hasHtmlPart = htmlBody != null,
            linkCount = linkCount,
            links = links,
            hasTrackingPixel = hasTrackingPixel,
            bodyExcerpt = normalizedExcerpt
        )
    }

    internal fun parseUnfoldedHeaders(rawAllHeaders: String?): Map<String, String> {
        if (rawAllHeaders.isNullOrBlank()) return emptyMap()
        val unfoldedLines = mutableListOf<String>()
        for (line in rawAllHeaders.split(Regex("\\r?\\n"))) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfoldedLines.isNotEmpty()) {
                val lastIdx = unfoldedLines.lastIndex
                unfoldedLines[lastIdx] = unfoldedLines[lastIdx] + " " + line.trim()
            } else {
                unfoldedLines.add(line)
            }
        }
        val result = LinkedHashMap<String, String>()
        for (line in unfoldedLines) {
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val name = line.substring(0, colonIdx).trim().lowercase()
            val value = line.substring(colonIdx + 1).trim()
            if (name.isNotEmpty() && !result.containsKey(name)) {
                result[name] = value
            }
        }
        return result
    }

    companion object {
        private const val MAX_LINKS = 30
        private const val MAX_BODY_CHARS = 4000
    }
}
