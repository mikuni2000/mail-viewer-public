package com.example.mailapp.security

import org.junit.jupiter.api.Assertions.assertEquals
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
        val f = SameOriginRequestFilter(true, AllowedOrigins(ALLOWED))
        assertEquals(200, run(f, "POST", "/api/login", null, "app.test").status)
        assertEquals(200, run(f, "POST", "/api/login", "https://app.test", "app.test").status)
        assertEquals(200, run(f, "POST", "/api/login", "http://app.test:8080", "app.test:8080").status)
        assertEquals(200, run(f, "POST", "/api/login", "capacitor://localhost", "app.test").status)
        assertEquals(200, run(f, "DELETE", "/api/folders", "https://mail.example.org", "app.test").status)
    }

    @Test
    fun originCheckRejectsForeignAndNullOrigins() {
        val f = SameOriginRequestFilter(true, AllowedOrigins(ALLOWED))
        assertEquals(403, run(f, "POST", "/api/login", "https://evil.test", "app.test").status)
        assertEquals(403, run(f, "PUT", "/api/x", "null", "app.test").status)
        assertEquals(403, run(f, "POST", "/api/login", "https://evil.example.org.attacker.test", "app.test").status)
    }

    @Test
    fun originCheckIgnoresSafeMethodsNonApiAndDisabled() {
        val f = SameOriginRequestFilter(true, AllowedOrigins(ALLOWED))
        assertEquals(200, run(f, "GET", "/api/messages", "https://evil.test", "app.test").status)
        assertEquals(200, run(f, "POST", "/other", "https://evil.test", "app.test").status)
        val off = SameOriginRequestFilter(false, AllowedOrigins(ALLOWED))
        assertEquals(200, run(off, "POST", "/api/login", "https://evil.test", "app.test").status)
    }

    @Test
    fun `IPアドレスのワイルドカードは数字以外に一致しない`() {
        val f = SameOriginRequestFilter(true, AllowedOrigins("http://192.168.1.*:8080"))
        fun status(origin: String) = run(f, "POST", "/api/login", origin, "app.test").status

        assertEquals(200, status("http://192.168.1.25:8080"))
        assertEquals(403, status("http://192.168.1.evil.test:8080"))
        assertEquals(403, status("http://192.168.1.com:8080"))
        assertEquals(403, status("http://192.168.1.25.evil.test:8080"))
        assertEquals(403, status("http://192.168.1.25:9090"))
    }

    @Test
    fun `ワイルドカードは書かれた部分の中だけに一致する`() {
        val cases = listOf(
            Triple("http://192.168.*", "http://192.168.1.25", true),
            Triple("http://192.168.*", "http://192.168.evil.test", false),
            Triple("http://10.*:8080", "http://10.evil.test:8080", false),
            Triple("http://192.168.1.*:80*", "http://192.168.1.25:8080", true),
            Triple("http://192.168.1.*:80*", "http://192.168.1.evil.test:8080", false),
            Triple("*://192.168.1.*:8080", "https://192.168.1.25:8080", true),
            Triple("*://192.168.1.*:8080", "https://192.168.1.evil.test:8080", false),
            Triple("https://*.example.org", "https://a.b.example.org", true),
            Triple("https://*.example.org", "https://a.example.org:8443", false),
            Triple("http://localhost:*", "http://localhost:5173", true),
            Triple("http://localhost:*", "http://localhost.evil.test:5173", false),
            Triple("http://[::1]:*", "http://[::1]:8080", true),
            Triple("*", "https://any.test", true)
        )
        for ((pattern, origin, expected) in cases) {
            assertEquals(expected, AllowedOrigins(pattern).matches(origin), "$pattern <- $origin")
        }
    }
}
