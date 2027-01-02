package com.example.mailapp.security

import com.example.mailapp.dto.AppUserSession
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest(properties = ["spring.session.store-type=none", "cache.type=in-memory"])
@AutoConfigureMockMvc
internal class SecurityConfigTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    @DisplayName("セキュリティヘッダーが付与され、HTTPS でのみ HSTS が付くこと")
    fun securityHeadersAndConditionalHsts() {
        mockMvc.perform(get("/api/status"))
            .andExpect(status().isOk)
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
            .andExpect(header().string("Permissions-Policy", "camera=(), microphone=(), geolocation=()"))
            .andExpect(header().doesNotExist("Strict-Transport-Security"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))

        mockMvc.perform(get("/index.html").secure(true))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Strict-Transport-Security", "max-age=31536000"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
    }

    @Test
    @DisplayName("パス別 Cache-Control が API=no-store / エントリ=no-cache / 静的アセット=未設定となること")
    fun pathBasedCacheControlHeaders() {
        mockMvc.perform(get("/api/folders"))
            .andExpect(status().isUnauthorized)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))

        listOf("/", "/index.html", "/mobile/", "/sw.js", "/manifest.webmanifest").forEach { path ->
            mockMvc.perform(get(path))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-cache"))
        }

        listOf("/assets/app-123.js", "/assets/mobile-456.css").forEach { path ->
            mockMvc.perform(get(path))
                .andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL))
        }
    }

    @Test
    @DisplayName("SecurityFilterChain 経由で外部オリジンの状態変更 API リクエストが 403 JSON で拒否されること")
    fun crossOriginPostRejectedByFilterChain() {
        mockMvc.perform(
            post("/api/login")
                .header("Origin", "https://evil.test")
                .header("Host", "app.test")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"username":"u","password":"p"}""")
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.error").value("許可されていないオリジンからのリクエストです"))
    }

    @Test
    @DisplayName("Deny-by-Default: 未知および保護された /api/**・既定無効の OpenAPI パスは未ログインで 401 JSON となること")
    fun apiEndpointsAreDeniedByDefault() {
        listOf(
            "/api/non-existent",
            "/api/folders",
            "/api/debug/info",
            "/api/login-history",
            "/v3/api-docs",
            "/swagger-ui/index.html"
        ).forEach { path ->
            mockMvc.perform(get(path))
                .andExpect(status().isUnauthorized)
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.error").value("ログインが必要です"))
        }
    }

    @Test
    @DisplayName("OIDC アプリユーザーのみ (ROLE_APP_USER) では /api/debug/info と /api/login-history は 200、/api/folders は 401 となること")
    fun appUserRoleAccessBoundaries() {
        val now = System.currentTimeMillis()
        val session = MockHttpSession().apply {
            setAttribute(
                SessionAccountResolver.SESSION_APP_OIDC_USER,
                AppUserSession(
                    userId = "keycloak:sub-only-app",
                    providerId = "keycloak",
                    sub = "sub-only-app",
                    sid = "sid-only-app",
                    displayName = "App User",
                    email = "app@example.com",
                    tokenExpiresAt = now + 3_600_000L,
                    loginTime = now
                )
            )
        }

        mockMvc.perform(get("/api/debug/info").session(session))
            .andExpect(status().isOk)

        mockMvc.perform(get("/api/login-history").session(session))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.appUser.key").value("app:keycloak:sub-only-app"))

        mockMvc.perform(get("/api/folders").session(session))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").value("ログインが必要です"))
    }

    @Test
    @DisplayName("NullSecurityContextRepository により SPRING_SECURITY_CONTEXT が HttpSession に保存されないこと")
    fun securityContextIsNotPersistedToSession() {
        val session = MockHttpSession().apply {
            setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
            setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")
        }

        mockMvc.perform(get("/api/debug/info").session(session))
            .andExpect(status().isOk)

        assertNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY))
    }

    @Test
    @DisplayName("/actuator/info は 200 OK を返すが build 情報（バージョン・コミットハッシュ）は公開しないこと")
    fun actuatorInfoDoesNotExposeBuildInfo() {
        mockMvc.perform(get("/actuator/info"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.build").doesNotExist())
    }
}
