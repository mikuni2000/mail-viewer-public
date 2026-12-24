package com.example.mailapp.controller

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.dto.DraftSaveResultDto
import com.example.mailapp.dto.SendMailRequest
import com.example.mailapp.dto.SendMailResultDto
import com.example.mailapp.config.SecurityConfig
import com.example.mailapp.config.WebConfig
import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.service.SmtpMailService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.mock.web.MockHttpSession
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.nio.charset.StandardCharsets

@WebMvcTest(MailSendController::class)
@Import(SecurityConfig::class, WebConfig::class, SessionAccountResolver::class, CurrentMailAccountArgumentResolver::class)
internal class MailSendControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var smtpMailService: SmtpMailService

    private lateinit var loggedInSession: MockHttpSession

    @BeforeEach
    fun setUp() {
        loggedInSession = MockHttpSession()
        loggedInSession.setAttribute(SessionAccountResolver.SESSION_USER, "testuser@example.com")
        loggedInSession.setAttribute("AUTH_PASS", "testpass123")
    }

    @Test
    @DisplayName("未ログイン時は 401 を返す")
    fun sendMailRequiresAuthentication() {
        mockMvc.perform(
            post("/api/messages/send")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"to":["a@example.com"],"subject":"Hi","textBody":"Body"}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("JSON リクエストでメール送信が成功する")
    fun sendMailJsonSuccess() {
        val req = SendMailRequest(
            to = listOf("a@example.com"),
            subject = "Hello",
            textBody = "Body"
        )
        `when`(smtpMailService.sendMail("default", "testuser@example.com", "testpass123", req, emptyList()))
            .thenReturn(
                SendMailResultDto(
                    success = true,
                    messageId = "<msg-1@example.com>",
                    savedToSent = true,
                    sentFolder = "Sent",
                    sentUid = 42L
                )
            )

        mockMvc.perform(
            post("/api/messages/send")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"to":["a@example.com"],"subject":"Hello","textBody":"Body"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.messageId").value("<msg-1@example.com>"))
            .andExpect(jsonPath("$.savedToSent").value(true))
            .andExpect(jsonPath("$.sentFolder").value("Sent"))
            .andExpect(jsonPath("$.sentUid").value(42))
    }

    @Test
    @DisplayName("Multipart リクエストで添付付きメール送信が成功する")
    fun sendMailMultipartSuccess() {
        val req = SendMailRequest(
            to = listOf("a@example.com"),
            subject = "With File",
            textBody = "See attached"
        )
        val payloadPart = MockMultipartFile(
            "payload",
            "",
            MediaType.APPLICATION_JSON_VALUE,
            """{"to":["a@example.com"],"subject":"With File","textBody":"See attached"}""".toByteArray(StandardCharsets.UTF_8)
        )
        val filePart = MockMultipartFile(
            "files",
            "note.txt",
            MediaType.TEXT_PLAIN_VALUE,
            "hello".toByteArray(StandardCharsets.UTF_8)
        )

        `when`(smtpMailService.sendMail("default", "testuser@example.com", "testpass123", req, listOf(filePart)))
            .thenReturn(SendMailResultDto(success = true, messageId = "<msg-2@example.com>", savedToSent = true))

        mockMvc.perform(
            multipart("/api/messages/send")
                .file(payloadPart)
                .file(filePart)
                .session(loggedInSession)
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.messageId").value("<msg-2@example.com>"))
    }

    @Test
    @DisplayName("SMTP 認証失敗時は GlobalExceptionHandler により 401 を返す")
    fun sendMailAuthErrorReturns401() {
        val req = SendMailRequest(to = listOf("a@example.com"), subject = "Hi", textBody = "Body")
        `when`(smtpMailService.sendMail("default", "testuser@example.com", "testpass123", req, emptyList()))
            .thenThrow(MailAuthenticationException("SMTP auth failed"))

        mockMvc.perform(
            post("/api/messages/send")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"to":["a@example.com"],"subject":"Hi","textBody":"Body"}""")
        )
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error").exists())
    }

    @Test
    @DisplayName("下書き保存 API が成功する")
    fun saveDraftSuccess() {
        val req = SendMailRequest(to = listOf("a@example.com"), subject = "Draft", textBody = "WIP")
        `when`(smtpMailService.saveDraft("default", "testuser@example.com", "testpass123", req, emptyList()))
            .thenReturn(DraftSaveResultDto(success = true, folder = "Drafts", uid = 101L))

        mockMvc.perform(
            post("/api/messages/drafts")
                .session(loggedInSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"to":["a@example.com"],"subject":"Draft","textBody":"WIP"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.folder").value("Drafts"))
            .andExpect(jsonPath("$.uid").value(101))
    }
}
