package com.example.mailapp.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

internal class SecurityFiltersTest {

    companion object {
        private const val ALLOWED = "http://localhost:3000,capacitor://localhost,https://*.example.org"
    }

    private fun run(
        f: SameOriginRequestFilter,
        method: String,
        uri: String,
        origin: String?,
        host: String?
    ): MockHttpServletResponse {
        val req = MockHttpServletRequest(method, uri)
        if (origin != null) req.addHeader("Origin", origin)
        if (host != null) req.addHeader("Host", host)
        val res = MockHttpServletResponse()
        val chain = MockFilterChain()
        f.doFilter(req, res, chain)
        if (res.status == 200 && chain.request == null) fail<Unit>("chain not invoked but status 200")
        return res
    }

    @Test
    fun originCheckAllowsSameOriginAllowedPatternsAndNoOrigin() {
        val f = SameOriginRequestFilter(true, ALLOWED)
        assertEquals(200, run(f, "POST", "/api/login", null, "app.test").status)
        assertEquals(200, run(f, "POST", "/api/login", "https://app.test", "app.test").status)
        assertEquals(200, run(f, "POST", "/api/login", "http://app.test:8080", "app.test:8080").status)
        assertEquals(200, run(f, "POST", "/api/login", "capacitor://localhost", "app.test").status)
        assertEquals(200, run(f, "DELETE", "/api/folders", "https://mail.example.org", "app.test").status)
    }

    @Test
    fun originCheckRejectsForeignAndNullOrigins() {
        val f = SameOriginRequestFilter(true, ALLOWED)
        assertEquals(403, run(f, "POST", "/api/login", "https://evil.test", "app.test").status)
        assertEquals(403, run(f, "PUT", "/api/x", "null", "app.test").status)
        assertEquals(403, run(f, "POST", "/api/login", "https://evil.example.org.attacker.test", "app.test").status)
    }

    @Test
    fun originCheckIgnoresSafeMethodsNonApiAndDisabled() {
        val f = SameOriginRequestFilter(true, ALLOWED)
        assertEquals(200, run(f, "GET", "/api/messages", "https://evil.test", "app.test").status)
        assertEquals(200, run(f, "POST", "/other", "https://evil.test", "app.test").status)
        val off = SameOriginRequestFilter(false, ALLOWED)
        assertEquals(200, run(off, "POST", "/api/login", "https://evil.test", "app.test").status)
    }

    @Test
    fun securityHeadersAreAddedAndApiIsNoStore() {
        val f = SecurityHeadersFilter()
        val res = MockHttpServletResponse()
        f.doFilter(MockHttpServletRequest("GET", "/api/folders"), res, MockFilterChain())
        assertEquals("nosniff", res.getHeader("X-Content-Type-Options"))
        assertEquals("DENY", res.getHeader("X-Frame-Options"))
        assertEquals("no-store", res.getHeader("Cache-Control"))
        assertNull(res.getHeader("Strict-Transport-Security"))

        val res2 = MockHttpServletResponse()
        val page = MockHttpServletRequest("GET", "/index.html")
        page.isSecure = true
        f.doFilter(page, res2, MockFilterChain())
        assertEquals("no-cache", res2.getHeader("Cache-Control"))
        assertNotNull(res2.getHeader("Strict-Transport-Security"))

        val rootRes = MockHttpServletResponse()
        f.doFilter(MockHttpServletRequest("GET", "/"), rootRes, MockFilterChain())
        assertEquals("no-cache", rootRes.getHeader("Cache-Control"))

        val assetRes = MockHttpServletResponse()
        f.doFilter(MockHttpServletRequest("GET", "/_next/static/chunks/app.js"), assetRes, MockFilterChain())
        assertNull(assetRes.getHeader("Cache-Control"))

        val swRes = MockHttpServletResponse()
        f.doFilter(MockHttpServletRequest("GET", "/sw.js"), swRes, MockFilterChain())
        assertEquals("no-cache", swRes.getHeader("Cache-Control"))
    }
}
