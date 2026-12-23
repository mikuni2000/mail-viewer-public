package com.example.mailapp.client

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.ImapMailService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class MailClientTest {

    @Test
    @DisplayName("ImapMailService は MailClient インターフェースを実装していること")
    fun testImapMailServiceImplementsMailClient() {
        val props = ImapProperties()
        val service = ImapMailService(props, null, null, null)
        assertTrue(MailClient::class.java.isInstance(service), "ImapMailService は MailClient の実装である必要があります")
    }

    @Test
    @DisplayName("FolderDto は MailFolder インターフェースを実装していること")
    fun testFolderDtoImplementsMailFolder() {
        val folder = FolderDto("INBOX", "INBOX", true, FolderRole.INBOX)
        assertTrue(MailFolder::class.java.isInstance(folder), "FolderDto は MailFolder を実装している必要があります")
        assertEquals("INBOX", folder.fullName)
        assertEquals("INBOX", folder.name)
        assertTrue(folder.holdsMessages)
        assertEquals(FolderRole.INBOX, folder.role)
    }

    @Test
    @DisplayName("不正なホスト/認証情報への接続時は MailClientException または MailAuthenticationException がスローされること")
    fun testConnectionThrowsMailClientException() {
        val props = ImapProperties().apply {
            host = "invalid-nonexistent-host-12345.local"
            port = 993
            isSslEnable = true
            timeout = 1000
        }

        val client: MailClient = ImapMailService(props, null, null, null)

        assertThrows(MailClientException::class.java) {
            client.testConnection("user@example.com", "password")
        }
    }

    @Test
    @DisplayName("空のユーザー名で接続テストした場合は MailClientException がスローされること")
    fun testBlankUsernameThrowsMailClientException() {
        val props = ImapProperties()
        val client: MailClient = ImapMailService(props, null, null, null)

        assertThrows(MailClientException::class.java) {
            client.testConnection("", "password")
        }
    }
}
