package com.example.mailapp.controller

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.OAuthProperties
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.OAuthBffService
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.util.UriComponentsBuilder
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.Base64

internal class OAuthControllerTest {

    private lateinit var mockMvc: MockMvc
    private var nextTokenResponse: String = "{}"

    @BeforeEach
    fun setUp() {
        val oauthProps = OAuthProperties().apply {
            providers["google"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                displayName = "Google (Gmail)"
                authorizationUri = "https://accounts.google.com/o/oauth2/v2/auth"
                tokenUri = "https://oauth2.googleapis.com/token"
                clientId = "test-client-id"
                clientSecret = "test-client-secret"
                scopes = "openid email https://mail.google.com/"
                imapHost = "imap.gmail.com"
                smtpHost = "smtp.gmail.com"
            }
        }
        val resolver = SessionAccountResolver(
            SessionPasswordCrypto("test-session-encryption-key-32bytes!!"),
            Duration.ofHours(24)
        )
        val fakeHttp = object : OAuthBffService.OAuthHttpExchange {
            override fun postForm(url: String, formParams: Map<String, String>): OAuthBffService.HttpResponseData =
                OAuthBffService.HttpResponseData(200, nextTokenResponse)

            override fun getJson(url: String, bearerToken: String): OAuthBffService.HttpResponseData =
                OAuthBffService.HttpResponseData(200, "{}")
        }
        val service = OAuthBffService(oauthProps, ImapProperties(), resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)
        mockMvc = MockMvcBuilders.standaloneSetup(OAuthController(service)).build()
    }

    @Test
    @DisplayName("GET /api/oauth2/authorize/{providerId} は 302 リダイレクトと Cache-Control: no-store を返す")
    fun authorizeRedirectsToProvider() {
        mockMvc.perform(get("/api/oauth2/authorize/google").param("returnTo", "/"))
            .andExpect(status().isFound)
            .andExpect(
                header().string(
                    HttpHeaders.LOCATION,
                    allOf(
                        containsString("accounts.google.com"),
                        containsString("code_challenge_method=S256")
                    )
                )
            )
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
    }

    @Test
    @DisplayName("未設定の OAuth プロバイダーには 404 を返す")
    fun authorizeReturns404ForUnknownProvider() {
        mockMvc.perform(get("/api/oauth2/authorize/unknown"))
            .andExpect(status().isNotFound)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("GET /api/oauth2/callback/{providerId} は BFF 処理後に 302 リダイレクトを返す")
    fun callbackRedirectsToReturnTo() {
        val session = MockHttpSession()
        val authResult = mockMvc.perform(
            get("/api/oauth2/authorize/google")
                .param("returnTo", "/mobile")
                .session(session)
        )
            .andExpect(status().isFound)
            .andReturn()

        val location = authResult.response.getHeader(HttpHeaders.LOCATION)!!
        val params = UriComponentsBuilder.fromUriString(location).build().queryParams
        val state = params.getFirst("state")!!
        val nonce = params.getFirst("nonce")!!

        val headerB64 = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".toByteArray(StandardCharsets.UTF_8))
        val payloadB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"email":"user@gmail.com","nonce":"$nonce"}""".toByteArray(StandardCharsets.UTF_8)
        )
        nextTokenResponse = """{"access_token":"ya29.token","refresh_token":"1//refresh","expires_in":3600,"id_token":"$headerB64.$payloadB64.sig"}"""

        mockMvc.perform(
            get("/api/oauth2/callback/google")
                .param("code", "code-1")
                .param("state", state)
                .session(session)
        )
            .andExpect(status().isFound)
            .andExpect(header().string(HttpHeaders.LOCATION, "/mobile"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
    }

    @Test
    @DisplayName("POST /api/oauth2/backchannel-logout/{providerId} は不正または空の logout_token に 400 を返す")
    fun backChannelLogoutRejectsInvalidToken() {
        mockMvc.perform(
            post("/api/oauth2/backchannel-logout/google")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        )
            .andExpect(status().isBadRequest)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))

        mockMvc.perform(
            post("/api/oauth2/backchannel-logout/google")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("logout_token", "invalid.jwt.token")
        )
            .andExpect(status().isBadRequest)
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
    }
}
