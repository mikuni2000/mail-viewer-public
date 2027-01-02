package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.AuthStatusDto
import com.example.mailapp.dto.DomainAuthDto
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.net.IDN
import java.util.regex.Pattern

@Service
class DomainAuthService @Autowired constructor(
    imapProperties: ImapProperties?
) {
    private val imapProperties: ImapProperties = imapProperties ?: ImapProperties()

    constructor() : this(ImapProperties())

    /**
     * Authentication-Results / Received-SPF / DKIM-Signature ヘッダー群から送信ドメイン認証結果を解析 (後方互換用オーバーロード)
     */
    fun parse(
        authResultsHeaders: Array<String>?,
        receivedSpfHeaders: Array<String>?,
        dkimSignatureHeaders: Array<String>?,
        fromAddress: String?
    ): DomainAuthDto? {
        return parse(authResultsHeaders, fromAddress)
    }

    /**
     * Authentication-Results ヘッダー群から送信ドメイン認証結果を解析
     * ※ 信頼する受信側サーバー (authserv-id / host) が検証したヘッダーのみを対象とし、SPF/DKIM/DMARC の情報ソースは Authentication-Results のみとする
     *
     * @param serverHost メールを取得した IMAP サーバーのホスト（null の場合は既定サーバー）
     */
    fun parse(authResultsHeaders: Array<String>?, fromAddress: String?, serverHost: String? = null): DomainAuthDto? {
        if (authResultsHeaders.isNullOrEmpty()) {
            return null
        }

        // 信頼する受信サーバーが検証した Authentication-Results ヘッダーを探索
        var targetHeader: String? = null
        var authServId: String? = null
        for (h in authResultsHeaders) {
            if (isVerifiedByTrustedServer(h, serverHost)) {
                targetHeader = h
                authServId = extractAuthServId(h)
                break
            }
        }

        // 信頼するサーバーによる検証でない場合は、認証結果を表示しない（null を返す）
        if (targetHeader == null) {
            return null
        }

        val fromDomain = extractDomainFromEmail(fromAddress)
        val raw = targetHeader

        var spf = extractMethod(raw, "spf")
        val dkim = extractMethod(raw, "dkim")
        var dmarc = extractMethod(raw, "dmarc")
        val bimi = extractMethod(raw, "bimi")

        // DMARCの対象ドメインがヘッダー内に無ければFromヘッダーのドメインを補完
        if (dmarc != null && dmarc.domain.isNullOrBlank() && fromDomain != null) {
            dmarc = AuthStatusDto(dmarc.status, fromDomain, dmarc.details)
        }

        // SPFのリモートIP補完 (句内で取得できなかった場合、Authentication-Results全体から探索)
        if (spf != null && spf.ip == null) {
            val im = REMOTE_IP_PATTERN.matcher(raw)
            if (im.find()) {
                val foundIp = im.group(1) ?: im.group(2)
                spf = AuthStatusDto(spf.status, spf.domain, spf.details, foundIp)
            }
        }

        val hasAny = spf != null || dkim != null || dmarc != null || bimi != null
        if (!hasAny) {
            return DomainAuthDto(
                false, "NONE",
                null, null, null, null, authServId, raw
            )
        }

        val spfPass = spf != null && spf.isPass
        val dkimPass = dkim != null && dkim.isPass
        val dmarcPass = dmarc != null && dmarc.isPass

        val spfFail = spf != null && spf.isFail
        val dkimFail = dkim != null && dkim.isFail
        val dmarcFail = dmarc != null && dmarc.isFail

        val overallStatus: String
        val authenticated: Boolean

        if (dmarcFail || (spfFail && dkimFail)) {
            overallStatus = "FAIL"
            authenticated = false
        } else if (dmarcPass || spfPass || dkimPass) {
            overallStatus = "PASS"
            authenticated = true
        } else {
            overallStatus = "WARNING"
            authenticated = false
        }

        return DomainAuthDto(authenticated, overallStatus, spf, dkim, dmarc, bimi, authServId, raw)
    }

    /**
     * メールを取得したサーバー自身が付与した Authentication-Results か。
     * 別アカウントのサーバー名を名乗る偽装ヘッダーを信頼しないよう、他の設定済みサーバーとは照合しない。
     */
    fun isVerifiedByTrustedServer(header: String?, serverHost: String? = null): Boolean {
        if (header.isNullOrBlank()) return false
        val authServId = extractAuthServId(header)?.lowercase() ?: return false

        val defaultHost = imapProperties.servers.first().host?.trim()?.lowercase()
        val host = serverHost?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: defaultHost ?: return false

        val trustedIds = imapProperties.getServersByHost(host).mapTo(mutableListOf()) { it.authservId }
        // imap.authserv-id は既定サーバー向けの設定
        if (host == defaultHost || host.equals(imapProperties.host.trim(), ignoreCase = true)) {
            trustedIds.add(imapProperties.authservId)
        }
        return trustedIds.any { id ->
            id.isNotBlank() && matchesHostOrDomain(authServId, id.trim().lowercase())
        } || matchesTrustedServerHost(authServId, host)
    }

    private fun extractMethod(header: String?, method: String): AuthStatusDto? {
        if (header == null) return null
        // 送信者が制御できる値 (smtp.mailfrom 等) に含まれる "dmarc=pass" を誤認しないよう、各区間の先頭のみを判定する
        val p = Pattern.compile(
            "^\\s*" + Pattern.quote(method) + "(?:\\s*/\\s*\\d+)?\\s*=\\s*([a-zA-Z0-9_-]+)(.*)$",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        )
        val split = splitSections(header)
        var firstPass: AuthStatusDto? = null
        for (section in split.sections) {
            val m = p.matcher(section)
            if (!m.find()) continue
            val status = m.group(1).trim().lowercase()
            // 構造が壊れたヘッダーでは区間の境界を信頼できないため、pass を採用しない（fail 等の不合格のみ採用する）
            if (split.malformed && status == "pass") continue
            val details = m.group(2).trim()
            var domain: String? = null
            var ip: String? = null

            val dm = DOMAIN_PATTERN.matcher(details)
            if (dm.find()) {
                val d = dm.group(1)
                domain = try {
                    IDN.toASCII(d.trim())
                } catch (suppressed: Exception) {
                    log.debug("Ignored non-fatal exception in extractMethod: {}", suppressed.toString())
                    d
                }
            }
            val im = REMOTE_IP_PATTERN.matcher(details)
            if (im.find()) {
                ip = im.group(1) ?: im.group(2)
            }
            val result = AuthStatusDto(status, domain, details.replace(Regex("\\s+"), " "), ip)
            // DMARC の結果は本来 1 つのみ。複数ある場合は偽の pass の混入を疑い、pass 以外を優先する
            if (method != "dmarc" || status != "pass") return result
            if (firstPass == null) firstPass = result
        }
        return firstPass
    }

    companion object {
        private val log = LoggerFactory.getLogger(DomainAuthService::class.java)

        private val DOMAIN_PATTERN = Pattern.compile(
            "(?:header\\.from|smtp\\.mailfrom|header\\.d|header\\.i|dkim\\.d|domain\\s+of|\\bd)\\s*=\\s*\"?@?(?:[^@\\s;\"']+@)?([a-zA-Z0-9_.-]+)\"?",
            Pattern.CASE_INSENSITIVE
        )

        private val EMAIL_DOMAIN_PATTERN = Pattern.compile(
            "@([^\\s>\"',;]+?\\.[^\\s>\"',;]+)",
            Pattern.CASE_INSENSITIVE
        )

        private val REMOTE_IP_PATTERN = Pattern.compile(
            "(?:smtp\\.remote-ip|client-ip)\\s*=\\s*\"?([0-9a-fA-F:.]+)\"?|" +
                "(?:sender IP is|designates)\\s+([0-9a-fA-F:.]+)",
            Pattern.CASE_INSENSITIVE
        )

        /**
         * Authentication-Results を ";" で区間に分割する（引用符・コメント内の ";" は区切りとみなさない）。
         * 引用符・括弧が閉じられていない場合は、以降の結果を見落とさないよう単純な ";" 分割に切り替える。
         */
        private fun splitSections(header: String): SplitResult {
            val sections = mutableListOf<String>()
            var start = 0
            var inQuote = false
            var commentDepth = 0
            var i = 0
            while (i < header.length) {
                val c = header[i]
                when {
                    c == '\\' && (inQuote || commentDepth > 0) -> i++
                    inQuote -> if (c == '"') inQuote = false
                    c == '(' -> commentDepth++
                    commentDepth > 0 -> if (c == ')') commentDepth--
                    c == '"' -> inQuote = true
                    c == ';' -> {
                        sections.add(header.substring(start, i))
                        start = i + 1
                    }
                }
                i++
            }
            if (inQuote || commentDepth > 0) {
                return SplitResult(header.split(';'), malformed = true)
            }
            sections.add(header.substring(start))
            return SplitResult(sections, malformed = false)
        }

        private class SplitResult(val sections: List<String>, val malformed: Boolean)

        private fun matchesHostOrDomain(lowerAuthServId: String, candidate: String): Boolean {
            return lowerAuthServId == candidate || lowerAuthServId.endsWith(".$candidate")
        }

        private fun matchesTrustedServerHost(lowerAuthServId: String, host: String?): Boolean {
            if (host.isNullOrEmpty() || host == "localhost" || host == "127.0.0.1") {
                return false
            }
            val hostRegistrable = RdapService.getRegistrableDomain(host)
            if (!hostRegistrable.isNullOrEmpty() && matchesHostOrDomain(lowerAuthServId, hostRegistrable)) {
                return true
            }
            return matchesHostOrDomain(lowerAuthServId, host)
        }

        fun extractAuthServId(header: String?): String? {
            if (header == null) return null
            val semiIdx = header.indexOf(';')
            val firstPart = if (semiIdx > 0) header.substring(0, semiIdx) else header
            val tokens = firstPart.trim().split(Regex("\\s+"))
            return if (tokens.isNotEmpty()) tokens[0].trim() else null
        }

        fun extractDomainFromEmail(emailOrAddress: String?): String? {
            if (emailOrAddress.isNullOrBlank()) return null
            val m = EMAIL_DOMAIN_PATTERN.matcher(emailOrAddress)
            if (m.find()) {
                val rawDomain = m.group(1).lowercase().replace(Regex("[>\"'\\s]"), "")
                return try {
                    IDN.toASCII(rawDomain)
                } catch (e: Exception) {
                    rawDomain
                }
            }
            return null
        }
    }
}
