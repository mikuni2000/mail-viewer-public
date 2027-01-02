package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import jakarta.mail.Folder
import org.eclipse.angus.mail.imap.IMAPFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

internal class FolderSpecialUseRoleTest {

    private lateinit var service: ImapFolderSupport
    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setUp() {
        val props = ImapProperties()
        service = ImapFolderSupport(props)
        objectMapper = JsonMapper.builder().findAndAddModules().build()
    }

    @ParameterizedTest
    @ValueSource(strings = ["INBOX", "inbox", "InBoX", "Inbox"])
    @DisplayName("予約名判定: 大文字小文字に関わらず INBOX は即座に FolderRole.INBOX")
    fun testInboxReservedName(folderName: String) {
        val folder = mock(Folder::class.java)
        `when`(folder.fullName).thenReturn(folderName)
        `when`(folder.name).thenReturn(folderName)

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.INBOX, role)
    }

    @Test
    @DisplayName("第一優先: RFC 6154 SPECIAL-USE 属性 \\Trash が付与されたフォルダーは TRASH")
    fun testSpecialUseTrash() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("Papierkorb") // ドイツ語のごみ箱名
        `when`(folder.name).thenReturn("Papierkorb")
        `when`(folder.attributes).thenReturn(arrayOf("\\HasNoChildren", "\\Trash"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.TRASH, role)
    }

    @Test
    @DisplayName("第一優先: RFC 6154 SPECIAL-USE 属性 \\Sent が付与されたフォルダーは SENT")
    fun testSpecialUseSent() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("OutboxFolder")
        `when`(folder.name).thenReturn("OutboxFolder")
        `when`(folder.attributes).thenReturn(arrayOf("\\Sent", "\\HasChildren"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.SENT, role)
    }

    @Test
    @DisplayName("第一優先: RFC 6154 SPECIAL-USE 属性 \\Drafts が付与されたフォルダーは DRAFTS")
    fun testSpecialUseDrafts() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("Brouillons") // フランス語の下書き名
        `when`(folder.name).thenReturn("Brouillons")
        `when`(folder.attributes).thenReturn(arrayOf("\\Drafts"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.DRAFTS, role)
    }

    @Test
    @DisplayName("第一優先: RFC 6154 SPECIAL-USE 属性 \\Junk が付与されたフォルダーは JUNK")
    fun testSpecialUseJunk() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("BulkMail")
        `when`(folder.name).thenReturn("BulkMail")
        `when`(folder.attributes).thenReturn(arrayOf("\\Junk"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.JUNK, role)
    }

    @Test
    @DisplayName("第一優先: RFC 6154 SPECIAL-USE 属性 \\Archive が付与されたフォルダーは ARCHIVE")
    fun testSpecialUseArchive() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("OldStorage")
        `when`(folder.name).thenReturn("OldStorage")
        `when`(folder.attributes).thenReturn(arrayOf("\\Archive"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.ARCHIVE, role)
    }

    @Test
    @DisplayName("表示用の判定は最後に取得した一覧の役割を使い、一覧にないフォルダーや別のアカウントではサーバーに確認する")
    fun testDisplayRoleUsesLastFolderList() {
        fun trash() = mock(IMAPFolder::class.java).also {
            `when`(it.fullName).thenReturn("Papierkorb")
            `when`(it.attributes).thenReturn(arrayOf("\\Trash"))
        }
        fun listed(role: FolderRole) = listOf(FolderDto("Papierkorb", "Papierkorb", true, role))
        service.rememberListedRoles("user", listed(FolderRole.TRASH))

        val folder = trash()
        assertEquals(FolderRole.TRASH, service.determineFolderRoleForDisplay("user", folder))
        verify(folder, never()).attributes

        val otherAccount = trash()
        assertEquals(FolderRole.TRASH, service.determineFolderRoleForDisplay("other", otherAccount))
        verify(otherAccount, atLeastOnce()).attributes

        // 一覧を取り直すと丸ごと入れ替わる
        service.rememberListedRoles("user", listed(FolderRole.OTHER))
        assertEquals(FolderRole.OTHER, service.determineFolderRoleForDisplay("user", trash()))
        service.rememberListedRoles("user", emptyList())
        assertEquals(FolderRole.TRASH, service.determineFolderRoleForDisplay("user", trash()))
    }

    @Test
    @DisplayName("削除・移動用の判定は、一覧の役割を使わずサーバーに確認する")
    fun testRoleIgnoresLastFolderList() {
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("Work")
        `when`(folder.attributes).thenReturn(emptyArray())
        service.rememberListedRoles("user", listOf(FolderDto("Work", "Work", true, FolderRole.TRASH)))

        assertEquals(FolderRole.OTHER, service.determineFolderRole(folder))
    }

    @Test
    @DisplayName("余分な LIST を避けるため、INBOX は名前も属性も読まず、他は名前より先に属性を読む")
    fun testAvoidsExtraListCommands() {
        val inbox = mock(IMAPFolder::class.java)
        `when`(inbox.fullName).thenReturn("INBOX")
        service.determineFolderRole(inbox)
        verify(inbox, never()).name
        verify(inbox, never()).attributes

        val other = mock(IMAPFolder::class.java)
        `when`(other.fullName).thenReturn("Work")
        service.determineFolderRole(other)
        inOrder(other).apply {
            verify(other).attributes
            verify(other).name
        }
    }

    @Test
    @DisplayName("第一優先の優位性: 名前と属性が競合した場合、SPECIAL-USE 属性を最優先する")
    fun testSpecialUseOverridesConflictingName() {
        // 名前は "Archive" だが SPECIAL-USE は "\Trash"
        val folder = mock(IMAPFolder::class.java)
        `when`(folder.fullName).thenReturn("Archive")
        `when`(folder.name).thenReturn("Archive")
        `when`(folder.attributes).thenReturn(arrayOf("\\Trash"))

        val role = service.determineFolderRole(folder)
        assertEquals(FolderRole.TRASH, role)
    }

    @Test
    @DisplayName("安全性保証: SPECIAL-USE 属性がない通常フォルダーは、アーカイブおよび INBOX 以外フォルダー名で誤判定されず OTHER となる")
    fun testFallbackToFolderNamePatterns() {
        // アーカイブはフォルダー名フォールバックが有効
        val archiveFolder = mock(Folder::class.java)
        `when`(archiveFolder.fullName).thenReturn("アーカイブ")
        `when`(archiveFolder.name).thenReturn("アーカイブ")
        assertEquals(FolderRole.ARCHIVE, service.determineFolderRole(archiveFolder))

        // 安全のため、ごみ箱・下書き・送信済み・迷惑メールは名前フォールバックを行わず OTHER
        val sentFolder = mock(Folder::class.java)
        `when`(sentFolder.fullName).thenReturn("送信済み")
        `when`(sentFolder.name).thenReturn("送信済み")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(sentFolder))

        val draftFolder = mock(Folder::class.java)
        `when`(draftFolder.fullName).thenReturn("下書き")
        `when`(draftFolder.name).thenReturn("下書き")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(draftFolder))

        val trashFolder = mock(Folder::class.java)
        `when`(trashFolder.fullName).thenReturn("ごみ箱")
        `when`(trashFolder.name).thenReturn("ごみ箱")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(trashFolder))

        val junkFolder = mock(Folder::class.java)
        `when`(junkFolder.fullName).thenReturn("迷惑メール")
        `when`(junkFolder.name).thenReturn("迷惑メール")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(junkFolder))

        // 「ごみ」「下書き」「送信」などを含む日常のカスタムフォルダーも誤判定されず OTHER
        val trashProjectFolder = mock(Folder::class.java)
        `when`(trashProjectFolder.fullName).thenReturn("ごみ処理プロジェクト")
        `when`(trashProjectFolder.name).thenReturn("ごみ処理プロジェクト")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(trashProjectFolder))

        val customFolder = mock(Folder::class.java)
        `when`(customFolder.fullName).thenReturn("重要プロジェクト/資料")
        `when`(customFolder.name).thenReturn("資料")
        assertEquals(FolderRole.OTHER, service.determineFolderRole(customFolder))
    }

    @Test
    @DisplayName("FolderDto の JSON シリアライズで role 文字列が正しく出力される")
    fun testFolderDtoJsonSerialization() {
        val dto = FolderDto("INBOX", "INBOX", true, 10, 2, 100L, FolderRole.INBOX)
        val json = objectMapper.writeValueAsString(dto)

        assertTrue(json.contains("\"role\":\"INBOX\""))
        assertTrue(json.contains("\"fullName\":\"INBOX\""))
        assertTrue(json.contains("\"messageCount\":10"))
        assertTrue(json.contains("\"unreadCount\":2"))
    }

    @Test
    @DisplayName("FolderRole ドメインモデルの各振る舞いメソッドの検証")
    fun testFolderRoleBehaviors() {
        // isDeleteRestricted
        assertTrue(FolderRole.TRASH.isDeleteRestricted())
        assertFalse(FolderRole.INBOX.isDeleteRestricted())
        assertFalse(FolderRole.OTHER.isDeleteRestricted())

        // isMoveRestricted
        assertTrue(FolderRole.SENT.isMoveRestricted())
        assertTrue(FolderRole.DRAFTS.isMoveRestricted())
        assertFalse(FolderRole.INBOX.isMoveRestricted())
        assertFalse(FolderRole.TRASH.isMoveRestricted())

        // canMoveTo（ごみ箱→送信済みの復元のみ許可）
        assertTrue(FolderRole.TRASH.canMoveTo(FolderRole.SENT))
        assertTrue(FolderRole.TRASH.canMoveTo(FolderRole.INBOX))
        assertTrue(FolderRole.INBOX.canMoveTo(FolderRole.ARCHIVE))
        assertFalse(FolderRole.INBOX.canMoveTo(FolderRole.SENT))
        assertFalse(FolderRole.TRASH.canMoveTo(FolderRole.DRAFTS))
        assertFalse(FolderRole.SENT.canMoveTo(FolderRole.INBOX))
        assertFalse(FolderRole.DRAFTS.canMoveTo(FolderRole.INBOX))

        // isDispatchRestricted
        assertTrue(FolderRole.SENT.isDispatchRestricted())
        assertTrue(FolderRole.DRAFTS.isDispatchRestricted())
        assertTrue(FolderRole.TRASH.isDispatchRestricted())
        assertFalse(FolderRole.INBOX.isDispatchRestricted())
        assertFalse(FolderRole.OTHER.isDispatchRestricted())

        // isCacheExcluded
        assertTrue(FolderRole.DRAFTS.isCacheExcluded())
        assertTrue(FolderRole.JUNK.isCacheExcluded())
        assertTrue(FolderRole.TRASH.isCacheExcluded())
        assertFalse(FolderRole.INBOX.isCacheExcluded())
        assertFalse(FolderRole.ARCHIVE.isCacheExcluded())
        assertFalse(FolderRole.OTHER.isCacheExcluded())

        // isSentOrDrafts
        assertTrue(FolderRole.SENT.isSentOrDrafts())
        assertTrue(FolderRole.DRAFTS.isSentOrDrafts())
        assertFalse(FolderRole.INBOX.isSentOrDrafts())

        // isSpam
        assertTrue(FolderRole.JUNK.isSpam())
        assertFalse(FolderRole.TRASH.isSpam())

        // isSystem
        assertTrue(FolderRole.INBOX.isSystem())
        assertTrue(FolderRole.TRASH.isSystem())
        assertTrue(FolderRole.SENT.isSystem())
        assertTrue(FolderRole.DRAFTS.isSystem())
        assertTrue(FolderRole.JUNK.isSystem())
        assertTrue(FolderRole.ARCHIVE.isSystem())
        assertFalse(FolderRole.OTHER.isSystem())
    }
}
