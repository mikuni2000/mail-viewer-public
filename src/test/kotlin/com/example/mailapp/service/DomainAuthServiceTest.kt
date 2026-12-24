package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class DomainAuthServiceTest {

    private val service = DomainAuthService()

    @Test
    fun testTrustedServerVerifiedDmarcPass() {
        val headers = arrayOf(
            "example.com; dmarc=pass header.from=amazon.com; dkim=pass"
        )
        val auth = service.parse(headers, null, null, "auto-confirm@amazon.com")
        assertNotNull(auth)
        assertEquals("example.com", auth!!.authServId)
        assertEquals("PASS", auth.overallStatus)
        assertNotNull(auth.dmarc)
        assertEquals("pass", auth.dmarc?.status)
        assertEquals("amazon.com", auth.dmarc?.domain)
    }

    @Test
    fun testTrustedServerVerifiedDmarcNoneAndPermerror() {
        val noneHeaders = arrayOf(
            "example.com; dmarc=none header.from=unknown.org"
        )
        val authNone = service.parse(noneHeaders, null, null, "info@unknown.org")
        assertNotNull(authNone)
        assertNotNull(authNone!!.dmarc)
        assertEquals("none", authNone.dmarc?.status)
        assertEquals("unknown.org", authNone.dmarc?.domain)

        val permerrorHeaders = arrayOf(
            "example.com; dmarc=permerror header.from=broken.org"
        )
        val authPerm = service.parse(permerrorHeaders, null, null, "info@broken.org")
        assertNotNull(authPerm)
        assertNotNull(authPerm!!.dmarc)
        assertEquals("permerror", authPerm.dmarc?.status)
        assertEquals("broken.org", authPerm.dmarc?.domain)
    }

    @Test
    fun testUntrustedHeaderIgnored() {
        val spoofedHeaders = arrayOf(
            "untrusted.com; dmarc=pass header.from=attacker.com"
        )
        val auth = service.parse(spoofedHeaders, null, null, "hacker@attacker.com")
        assertNull(auth)
    }

    @Test
    fun testMultipleHeadersFindsTrustedServer() {
        val multiHeaders = arrayOf(
            "mx.untrusted.com; dmarc=pass header.from=sender.com",
            "example.com; dmarc=pass header.from=sender.com; dkim=pass"
        )
        val auth = service.parse(multiHeaders, null, null, "user@sender.com")
        assertNotNull(auth)
        assertEquals("example.com", auth!!.authServId)
    }

    @Test
    fun testSpfRemoteIpExtractionFromAuthResultsOnly() {
        // Authentication-Results に smtp.remote-ip が含まれるケース
        val authResults = arrayOf(
            "example.com; spf=pass (sender IP is 192.0.2.1) smtp.mailfrom=example.com smtp.remote-ip=192.0.2.1; dmarc=pass header.from=example.com"
        )
        val auth1 = service.parse(authResults, "user@example.com")
        assertNotNull(auth1)
        assertNotNull(auth1!!.spf)
        assertEquals("pass", auth1.spf?.status)
        assertEquals("example.com", auth1.spf?.domain)
        assertEquals("192.0.2.1", auth1.spf?.ip)

        // Received-SPF や DKIM-Signature など外部ヘッダーが存在しても Authentication-Results のみを情報ソースとする
        val authResultsNoIp = arrayOf(
            "example.com; spf=pass smtp.mailfrom=example.com; dmarc=pass header.from=example.com"
        )
        val receivedSpf = arrayOf(
            "pass (example.com: domain of user@example.com designates 198.51.100.25 as permitted sender) client-ip=198.51.100.25;"
        )
        val dkimSignatures = arrayOf(
            "v=1; a=rsa-sha256; d=example.com; s=2023;"
        )
        val auth2 = service.parse(authResultsNoIp, receivedSpf, dkimSignatures, "user@example.com")
        assertNotNull(auth2)
        assertNotNull(auth2!!.spf)
        // Authentication-Results に IP が無いため、Received-SPF から取得せず null のままとなること
        assertNull(auth2.spf?.ip)
        // Authentication-Results に DKIM が無いため、DKIM-Signature から補完せず null のままとなること
        assertNull(auth2.dkim)
    }

    @Test
    fun testBimiEligibility() {
        // 1. dkim=pass, dmarc=pass かつ bimi=pass -> 資格あり
        val authBimiPass = arrayOf(
            "example.com; dkim=pass; dmarc=pass header.from=example.com; bimi=pass"
        )
        val auth1 = service.parse(authBimiPass, "user@example.com")
        assertNotNull(auth1)
        assertTrue(auth1!!.isBimiEligible)

        // 2. bimi 句が無いが dkim=pass かつ dmarc=pass -> 資格あり (DMARC pass による BIMI 資格)
        val authDmarcOnlyPass = arrayOf(
            "example.com; dkim=pass; dmarc=pass header.from=example.com"
        )
        val auth2 = service.parse(authDmarcOnlyPass, "user@example.com")
        assertNotNull(auth2)
        assertTrue(auth2!!.isBimiEligible)

        // 3. dkim=pass, dmarc=pass だが bimi=fail -> 資格なし
        val authBimiFail = arrayOf(
            "example.com; dkim=pass; dmarc=pass header.from=example.com; bimi=fail"
        )
        val auth3 = service.parse(authBimiFail, "user@example.com")
        assertNotNull(auth3)
        assertFalse(auth3!!.isBimiEligible)

        // 4. dmarc=fail -> 資格なし (なりすまし攻撃の BIMI-Location 偽装防止)
        val authDmarcFail = arrayOf(
            "example.com; dkim=pass; dmarc=fail header.from=example.com"
        )
        val auth4 = service.parse(authDmarcFail, "user@example.com")
        assertNotNull(auth4)
        assertFalse(auth4!!.isBimiEligible)

        // 5. bimi=declined -> 資格なし
        val authBimiDeclined = arrayOf(
            "example.com; dkim=pass; dmarc=pass header.from=example.com; bimi=declined"
        )
        val auth5 = service.parse(authBimiDeclined, "user@example.com")
        assertNotNull(auth5)
        assertFalse(auth5!!.isBimiEligible)

        // 6. spf=pass かつ dmarc=pass だが dkim なし / dkim=fail -> 資格なし (DKIM必須)
        val authNoDkim = arrayOf(
            "example.com; spf=pass; dmarc=pass header.from=example.com; bimi=pass"
        )
        val auth6 = service.parse(authNoDkim, "user@example.com")
        assertNotNull(auth6)
        assertFalse(auth6!!.isBimiEligible)

        val authDkimFail = arrayOf(
            "example.com; spf=pass; dkim=fail; dmarc=pass header.from=example.com"
        )
        val auth7 = service.parse(authDkimFail, "user@example.com")
        assertNotNull(auth7)
        assertFalse(auth7!!.isBimiEligible)
    }

    @Test
    fun testExtractDomainFromEmailWithPunycode() {
        assertEquals("xn--lhr645fjve.jp", DomainAuthService.extractDomainFromEmail("user@総務省.jp"))
        assertEquals("xn--pple-43d.com", DomainAuthService.extractDomainFromEmail("user@аpple.com"))
        assertEquals("amazon.com", DomainAuthService.extractDomainFromEmail("auto-confirm@amazon.com"))

        val idnHeaders = arrayOf(
            "example.com; dmarc=pass header.from=xn--lhr645fjve.jp"
        )
        val auth = service.parse(idnHeaders, "user@総務省.jp")
        assertNotNull(auth)
        assertEquals("xn--lhr645fjve.jp", auth!!.dmarc?.domain)
    }

    @Test
    fun testMultiServerTrustedVerification() {
        val props = ImapProperties()
        props.host = "imap.primary-corp.jp"
        props.servers = listOf(
            ImapProperties.ServerConfig("primary", "imap.primary-corp.jp", 993, true, false, "INBOX"),
            ImapProperties.ServerConfig("secondary", "imap.secondary-mail.org", 993, true, false, "INBOX", "mx.custom-auth.net")
        )
        val multiService = DomainAuthService(props)

        // 1. セカンダリサーバーのホストドメイン (secondary-mail.org) で検証されたヘッダーが信頼されること
        val secHostHeaders = arrayOf(
            "mx1.secondary-mail.org; dmarc=pass header.from=github.com; spf=pass"
        )
        val authSecHost = multiService.parse(secHostHeaders, "noreply@github.com")
        assertNotNull(authSecHost)
        assertEquals("PASS", authSecHost!!.overallStatus)
        assertEquals("mx1.secondary-mail.org", authSecHost.authServId)

        // 2. セカンダリサーバー固有の authservId (mx.custom-auth.net) で検証されたヘッダーが信頼されること
        val secCustomHeaders = arrayOf(
            "mx.custom-auth.net; dmarc=pass header.from=google.com; dkim=pass"
        )
        val authSecCustom = multiService.parse(secCustomHeaders, "user@google.com")
        assertNotNull(authSecCustom)
        assertEquals("PASS", authSecCustom!!.overallStatus)
        assertEquals("mx.custom-auth.net", authSecCustom.authServId)
    }
}
