package com.example.mailapp.service

import com.example.mailapp.dto.DomainInfoDto
import com.example.mailapp.service.cache.InMemoryDomainInfoCacheService
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

internal class RdapServiceTest {

    private lateinit var rdapService: RdapService
    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setUp() {
        objectMapper = ObjectMapper()
        rdapService = RdapService(objectMapper)
    }

    @Test
    fun testGetRegistrableDomain() {
        assertEquals("amazon.co.jp", RdapService.getRegistrableDomain("www.amazon.co.jp"))
        assertEquals("yahoo.co.jp", RdapService.getRegistrableDomain("news.yahoo.co.jp"))
        assertEquals("city.yokohama.lg.jp", RdapService.getRegistrableDomain("lib.city.yokohama.lg.jp"))
        assertEquals("city.yokohama.lg.jp", RdapService.getRegistrableDomain("www.city.yokohama.lg.jp"))
        assertEquals("city.yokohama.lg.jp", RdapService.getRegistrableDomain("city.yokohama.lg.jp"))
        assertEquals("pref.kanagawa.lg.jp", RdapService.getRegistrableDomain("www.pref.kanagawa.lg.jp"))
        assertEquals("metro.tokyo.jp", RdapService.getRegistrableDomain("www.metro.tokyo.jp"))
        assertEquals("example.com", RdapService.getRegistrableDomain("sub.deep.example.com"))
        assertEquals("github.com", RdapService.getRegistrableDomain("github.com"))
        assertEquals("bbc.co.uk", RdapService.getRegistrableDomain("www.bbc.co.uk"))
        assertEquals("localhost", RdapService.getRegistrableDomain("localhost"))
        assertEquals("", RdapService.getRegistrableDomain(""))
    }

    @Test
    fun testParseRdapResponse_Success() {
        val mockJson = """
            {
              "objectClassName": "domain",
              "handle": "2138514_DOMAIN_COM-VRSN",
              "ldhName": "EXAMPLE.COM",
              "events": [
                {
                  "eventAction": "registration",
                  "eventDate": "1995-08-14T04:00:00Z"
                },
                {
                  "eventAction": "last changed",
                  "eventDate": "2023-08-14T07:01:38Z"
                }
              ],
              "entities": [
                {
                  "roles": ["registrar"],
                  "handle": "376",
                  "vcardArray": [
                    "vcard",
                    [
                      ["version", {}, "text", "4.0"],
                      ["fn", {}, "text", "RESERVED-Internet Assigned Numbers Authority"]
                    ]
                  ]
                }
              ]
            }
        """.trimIndent()

        val info = rdapService.parseRdapResponse("sub.example.com", "example.com", mockJson)

        assertNotNull(info)
        assertEquals("sub.example.com", info.domain)
        assertEquals("example.com", info.registrableDomain)
        assertEquals("1995-08-14T04:00:00Z", info.registrationDate)
        assertNotNull(info.domainAgeDays)
        assertTrue(info.domainAgeDays!! > 365)
        assertFalse(info.isNewlyRegistered ?: true)
        assertEquals("RESERVED-Internet Assigned Numbers Authority", info.registrar)
        assertNull(info.error)
    }

    @Test
    fun testParseRdapResponse_NewlyRegistered() {
        // Registered 10 days ago
        val tenDaysAgo = Instant.now().minus(10, ChronoUnit.DAYS)
        val mockJson = """
            {
              "objectClassName": "domain",
              "events": [
                {
                  "eventAction": "registration",
                  "eventDate": "$tenDaysAgo"
                }
              ]
            }
        """.trimIndent()

        val info = rdapService.parseRdapResponse("phishing-site.xyz", "phishing-site.xyz", mockJson)

        assertNotNull(info)
        assertTrue(info.isNewlyRegistered ?: false, "Should be identified as newly registered")
        assertNotNull(info.domainAgeDays)
        assertTrue(info.domainAgeDays!! in 9..11)
    }

    @Test
    fun testLookupDomain_SpecialLocalOrIp() {
        val localhost = rdapService.lookupDomain("localhost")
        assertEquals("localhost", localhost.registrableDomain)
        assertNotNull(localhost.error)

        val ip = rdapService.lookupDomain("192.168.1.1")
        assertNotNull(ip.error)

        val injection = rdapService.lookupDomain("evil.jp\r\nHELP")
        assertNotNull(injection.error)
    }

    @Test
    fun testParseJprsWhoisResponse_CoJp() {
        val mockWhois = """
            [ JPRS database provides information on network administration. ]
            Domain Information:
            a. [Domain Name]                AMAZON.CO.JP
            g. [Organization]               Amazon Japan G.K.
            l. [Organization Type]          Foreign Company
            [Registered Date]               2000/03/03
            [State]                         Connected (2025/03/31)
        """.trimIndent()

        val info = rdapService.parseJprsWhoisResponse("www.amazon.co.jp", "amazon.co.jp", mockWhois)
        assertNotNull(info)
        assertEquals("www.amazon.co.jp", info.domain)
        assertEquals("amazon.co.jp", info.registrableDomain)
        assertEquals("2000-03-03", info.registrationDate)
        assertEquals("Amazon Japan G.K.", info.registrar)
        assertFalse(info.isNewlyRegistered ?: true)
        assertNotNull(info.domainAgeDays)
        assertTrue(info.domainAgeDays!! > 365)
        assertNull(info.error)
    }

    @Test
    fun testParseJprsWhoisResponse_GeneralJp() {
        val mockWhois = """
            [ JPRS database provides information on network administration. ]
            [Domain Name]                   EXAMPLE.JP
            [Registrant]                    Example Inc.
            [Created on]                    2021/05/10
        """.trimIndent()

        val info = rdapService.parseJprsWhoisResponse("sub.example.jp", "example.jp", mockWhois)
        assertNotNull(info)
        assertEquals("2021-05-10", info.registrationDate)
        assertEquals("Example Inc.", info.registrar)
        assertFalse(info.isNewlyRegistered ?: true)
        assertNull(info.error)
    }

    @Test
    fun testParseJprsWhoisResponse_LgJp() {
        val mockWhois = """
            [ JPRS database provides information on network administration. ]
            Domain Information:
            a. [Domain Name]                CITY.YOKOHAMA.LG.JP
            g. [Organization]               YOKOHAMA CITY
            l. [Organization Type]          Local Government
            [State]                         Registered (2026/11/30)
            [Registered Date]               2002/11/27
        """.trimIndent()

        val info = rdapService.parseJprsWhoisResponse("lib.city.yokohama.lg.jp", "city.yokohama.lg.jp", mockWhois)
        assertNotNull(info)
        assertEquals("lib.city.yokohama.lg.jp", info.domain)
        assertEquals("city.yokohama.lg.jp", info.registrableDomain)
        assertEquals("2002-11-27", info.registrationDate)
        assertEquals("YOKOHAMA CITY", info.registrar)
        assertFalse(info.isNewlyRegistered ?: true)
        assertNull(info.error)
    }

    @Test
    fun testLookupDomain_UsesCache() {
        val cache = InMemoryDomainInfoCacheService()
        val serviceWithCache = RdapService(objectMapper, cache)

        // キャッシュに事前データを注入
        val cachedDto = DomainInfoDto(
            "sub.cached-site.com",
            "cached-site.com",
            "2010-01-01",
            5000L,
            false,
            "Cached Registrar",
            null
        )
        cache.put("cached-site.com", cachedDto)

        // lookupDomain を実行すると、外部通信を行わずにキャッシュから返される
        val result = serviceWithCache.lookupDomain("sub.cached-site.com")
        assertNotNull(result)
        assertEquals("sub.cached-site.com", result.domain)
        assertEquals("cached-site.com", result.registrableDomain)
        assertEquals("2010-01-01", result.registrationDate)
        assertEquals("Cached Registrar", result.registrar)
        assertNull(result.error)
    }

    @Test
    fun testLookupDomain_BlocksSsrfAndPrivateAddresses() {
        // IPv4
        val res1 = rdapService.lookupDomain("127.0.0.1")
        assertNotNull(res1.error)
        assertTrue(res1.error!!.contains("IPアドレスまたはローカルアドレス"))

        val res2 = rdapService.lookupDomain("192.168.1.1")
        assertNotNull(res2.error)

        // IPv6
        val res3 = rdapService.lookupDomain("::1")
        assertNotNull(res3.error)

        val res4 = rdapService.lookupDomain("[fe80::1]")
        assertNotNull(res4.error)

        // 内部・予約ドメイン
        val res5 = rdapService.lookupDomain("server.internal")
        assertNotNull(res5.error)

        val res6 = rdapService.lookupDomain("router.lan")
        assertNotNull(res6.error)

        val res7 = rdapService.lookupDomain("myhost.local")
        assertNotNull(res7.error)
    }
}
