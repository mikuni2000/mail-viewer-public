package com.example.mailapp.controller

import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.dto.DomainInfoDto
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.RdapService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@WebMvcTest(DomainInfoController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class DomainInfoControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var rdapService: RdapService

    private lateinit var loggedInSession: MockHttpSession

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_PASS, "testpass123")
    }

    @Test
    @DisplayName("GET /api/domain-info - 未ログイン時は 401 を返却する")
    fun testGetDomainInfoUnauthorized() {
        mockMvc.perform(get("/api/domain-info").param("domain", "example.com"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    @DisplayName("GET /api/domain-info - ドメイン登録日情報を返却する")
    fun testGetDomainInfoSuccess() {
        val domainInfo = DomainInfoDto(
            "example.com",
            "example.com",
            "1995-08-14",
            11400L,
            false,
            "ICANN",
            null
        )

        `when`(rdapService.lookupDomain("example.com")).thenReturn(domainInfo)

        mockMvc.perform(
            get("/api/domain-info")
                .session(loggedInSession)
                .param("domain", "example.com")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.domain").value("example.com"))
            .andExpect(jsonPath("$.registrationDate").value("1995-08-14"))
            .andExpect(jsonPath("$.isNewlyRegistered").value(false))
    }
}
