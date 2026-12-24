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
     * Authentication-Results ヘッダー群から送信ドメイン認証結果を解析 (後方互換用オーバーロード)
     */
    fun parse(authResultsHeaders: Array<String>?, receivedSpfHeaders: Array<String>?, fromAddress: String?): DomainAuthDto? {
        return parse(authResultsHeaders, fromAddress)
    }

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
     */
    fun parse(authResultsHeaders: Array<String>?, fromAddress: String?): DomainAuthDto? {
        if (authResultsHeaders.isNullOrEmpty()) {
            return null
        }

        // 信頼する受信サーバーが検証した Authentication-Results ヘッダーを探索
        var targetHeader: String? = null
        var authServId: String? = null
        for (h in authResultsHeaders) {
            if (isVerifiedByTrustedServer(h)) {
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

    fun isVerifiedByTrustedServer(header: String?): Boolean {
        if (header.isNullOrBlank()) return false
        val authServId = extractAuthServId(header) ?: return false
        val lower = authServId.lowercase()

        val configuredAuthServId = imapProperties.authservId.trim().lowercase()
        if (configuredAuthServId.isNotEmpty() && matchesHostOrDomain(lower, configuredAuthServId)) {
            return true
        }

        // imap.authserv-id 未指定時（または不一致時）は imap.host およびマルチサーバー設定 (imap.servers[i]) を照合
        val primaryHost = imapProperties.host.trim().lowercase()
        if (matchesTrustedServerHost(lower, primaryHost)) {
            return true
        }
        for (srv in imapProperties.servers) {
            val srvAuthServId = srv.authservId.trim().lowercase()
            if (srvAuthServId.isNotEmpty() && matchesHostOrDomain(lower, srvAuthServId)) {
                return true
            }
            val srvHost = srv.host?.trim()?.lowercase() ?: ""
            if (matchesTrustedServerHost(lower, srvHost)) {
                return true
            }
        }

        return false
    }

    private fun extractMethod(header: String?, method: String): AuthStatusDto? {
        if (header == null) return null
        val p = Pattern.compile(
            "\\b" + Pattern.quote(method) + "\\s*=\\s*([a-zA-Z0-9_-]+)([^;]*)",
            Pattern.CASE_INSENSITIVE
        )
        val m = p.matcher(header)
        if (m.find()) {
            val status = m.group(1).trim().lowercase()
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
            return AuthStatusDto(status, domain, details.replace(Regex("\\s+"), " "), ip)
        }
        return null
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
