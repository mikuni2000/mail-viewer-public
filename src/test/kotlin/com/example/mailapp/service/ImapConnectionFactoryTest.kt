package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.MessagingException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class ImapConnectionFactoryTest {

    @Test
    fun buildUserKeyOmitsDefaultServer() {
        assertEquals("", ImapConnectionFactory.buildUserKey("x", null))
        assertEquals("u", ImapConnectionFactory.buildUserKey(null, "u"))
        assertEquals("u", ImapConnectionFactory.buildUserKey("Default", "u"))
        assertEquals("srv:u", ImapConnectionFactory.buildUserKey("SRV", "u"))
    }

    @Test
    fun wrapExceptionClassifiesAuthFailure() {
        assertInstanceOf(
            MailAuthenticationException::class.java,
            ImapConnectionFactory.wrapException(AuthenticationFailedException("bad"))
        )
        assertInstanceOf(
            MailAuthenticationException::class.java,
            ImapConnectionFactory.wrapException(MessagingException("x", AuthenticationFailedException("bad")))
        )
        val plain = ImapConnectionFactory.wrapException(RuntimeException())
        assertFalse(plain is MailAuthenticationException)
        assertEquals("メール操作エラー", plain.message)
    }

    @Test
    fun withStorePropagatesIllegalArgumentAndWrapsOthers() {
        val f = ImapConnectionFactory(ImapProperties())
        // 空ユーザー名は接続前に MessagingException → MailClientException へ変換される
        assertThrows(MailClientException::class.java) { f.withStore<Unit>(null, "", "pw") { } }
    }

    @Test
    fun connectRejectsNonSslServer() {
        val props = ImapProperties().apply {
            isSslEnable = false
        }
        val f = ImapConnectionFactory(props)
        val ex = assertThrows(MessagingException::class.java) {
            f.connect(null, "user@example.com", "pw")
        }
        assertTrue(ex.message?.contains("非SSL") == true)
    }

    @Test
    fun buildImapsPropertiesConfiguresXoauth2WhenRequested() {
        val props = ImapProperties()
        val f = ImapConnectionFactory(props)

        val oauthServer = ImapProperties.ServerConfig(
            id = "oauth:google",
            host = "imap.gmail.com",
            port = 993,
            isSslEnable = true,
            authType = "XOAUTH2"
        )
        val oauthProps = f.buildImapsProperties(oauthServer, props)
        assertEquals("true", oauthProps.getProperty("mail.imaps.sasl.enable"))
        assertEquals("XOAUTH2", oauthProps.getProperty("mail.imaps.sasl.mechanisms"))
        assertEquals("XOAUTH2", oauthProps.getProperty("mail.imaps.auth.mechanisms"))
        assertEquals("true", oauthProps.getProperty("mail.imaps.auth.plain.disable"))
        assertEquals("true", oauthProps.getProperty("mail.imaps.auth.login.disable"))

        val passwordServer = ImapProperties.ServerConfig(
            id = "default",
            host = "imap.example.com",
            port = 993,
            isSslEnable = true,
            authType = "PASSWORD"
        )
        val pwProps = f.buildImapsProperties(passwordServer, props)
        assertEquals("false", pwProps.getProperty("mail.imaps.sasl.enable"))
        assertEquals("PLAIN LOGIN", pwProps.getProperty("mail.imaps.auth.mechanisms"))
    }
}
