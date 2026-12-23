package com.example.mailapp.config

import com.example.mailapp.client.MailClient
import com.example.mailapp.controller.MailController
import com.example.mailapp.service.RdapService
import com.example.mailapp.service.cache.HeaderCacheService
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(MailController::class)
@Import(WebConfig::class)
internal class WebConfigCorsTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var imapProperties: ImapProperties

    @MockitoBean
    private lateinit var mailService: MailClient

    @MockitoBean
    private lateinit var rdapService: RdapService

    @MockitoBean
    private lateinit var headerCacheService: HeaderCacheService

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
}
