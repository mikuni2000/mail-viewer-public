package com.example.mailapp.config

import com.example.mailapp.controller.AuthController
import com.example.mailapp.dto.SessionStatusResponseDto
import com.example.mailapp.service.AccountAuthService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(AuthController::class)
@Import(SecurityConfig::class, WebConfig::class)
internal class WebConfigCorsTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var accountAuthService: AccountAuthService

    @BeforeEach
    fun setUp() {
        `when`(
            accountAuthService.getStatus(
                org.mockito.ArgumentMatchers.any() ?: org.springframework.mock.web.MockHttpSession(),
                anyBoolean()
            )
        ).thenReturn(SessionStatusResponseDto(loggedIn = false))
    }

    @Test
    @DisplayName("CORS プリフライト: localhost:3000 からの OPTIONS リクエストが許可されること")
    fun testCorsPreflightLocalhost3000() {
        mockMvc.perform(
            options("/api/status")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Content-Type")
        )
            .andExpect(status().isOk)
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
            .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS"))
    }

    @Test
    @DisplayName("CORS プリフライト: Vite 開発サーバー (localhost:5173) からの OPTIONS リクエストが許可されること")
    fun testCorsPreflightLocalhost5173() {
        mockMvc.perform(
            options("/api/status")
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Content-Type")
        )
            .andExpect(status().isOk)
            .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
            .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS"))
    }

    @Test
    @DisplayName("CORS: モバイルオリジン (capacitor://localhost) からの GET リクエストが許可されること")
    fun testCorsMobileOriginCapacitor() {
        mockMvc.perform(
            get("/api/status")
                .header("Origin", "capacitor://localhost")
        )
            .andExpect(status().isOk)
            .andExpect(header().string("Access-Control-Allow-Origin", "capacitor://localhost"))
            .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
    }

    @Test
    @DisplayName("CORS: 未許可オリジンからのリクエストには CORS 許可ヘッダーが付与されないこと")
    fun testCorsDisallowedOrigin() {
        mockMvc.perform(
            get("/api/status")
                .header("Origin", "http://evil-site.com")
        )
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
    }

    @Test
    @DisplayName("CORS: デフォルトでは任意の localhost ポート (例: http://localhost:9999) は許可されないこと")
    fun testCorsWildcardLocalhostPortNotAllowedByDefault() {
        mockMvc.perform(
            get("/api/status")
                .header("Origin", "http://localhost:9999")
        )
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
    }

    @Test
    fun `IPアドレスのワイルドカードを装ったドメインには許可を返さない`() {
        for ((origin, allowed) in listOf("http://192.168.1.25:8080" to true, "http://192.168.1.evil.test:8080" to false)) {
            val result = mockMvc.perform(get("/api/status").header("Origin", origin)).andReturn()
            assertEquals(if (allowed) origin else null, result.response.getHeader("Access-Control-Allow-Origin"))
        }
    }
}
