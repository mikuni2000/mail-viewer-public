package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class FolderOrderTest {

    @Test
    fun testFolderOrderingRules() {
        val props = ImapProperties()
        props.archiveFolderPatterns = "Archive,アーカイブ,180日"
        val service = ImapMailService(props, null, null, null)

        val folders = mutableListOf(
            FolderDto("Trash", "Trash", true, FolderRole.TRASH),
            FolderDto("Work", "Work", true, FolderRole.OTHER),
            FolderDto("＃ 180日以前のメール", "＃ 180日以前のメール", true, FolderRole.ARCHIVE),
            FolderDto("Sent", "Sent", true, FolderRole.SENT),
            FolderDto("Draft", "Draft", true, FolderRole.DRAFTS),
            FolderDto("INBOX", "INBOX", true, FolderRole.INBOX),
            FolderDto("迷惑メール", "迷惑メール", true, FolderRole.JUNK),
            FolderDto("Archive", "Archive", true, FolderRole.ARCHIVE),
            FolderDto("Personal", "Personal", true, FolderRole.OTHER)
        )

        folders.sortWith { a, b ->
            val rankA = service.getFolderOrderRank(a.role)
            val rankB = service.getFolderOrderRank(b.role)
            if (rankA != rankB) {
                rankA.compareTo(rankB)
            } else {
                a.fullName.orEmpty().compareTo(b.fullName.orEmpty(), ignoreCase = true)
            }
        }

        val expected = listOf(
            "INBOX",
            "Archive",
            "＃ 180日以前のメール",
            "Sent",
            "Draft",
            "Personal",
            "Work",
            "迷惑メール",
            "Trash"
        )

        val actual = folders.map { it.fullName }
        assertEquals(expected, actual)
    }

    @Test
    fun testIsSentOrDraftsFolder() {
        // 安全性方針（案A）: フォルダー名文字列による Sent/Drafts 判定は全廃（常に false）
        assertFalse(ImapMailService.isSentOrDraftsFolder("Sent"))
        assertFalse(ImapMailService.isSentOrDraftsFolder("Draft"))
        assertFalse(ImapMailService.isSentOrDraftsFolder("送信済み"))
        assertFalse(ImapMailService.isSentOrDraftsFolder("下書き"))
    }

    @Test
    fun testIsSpamFolder() {
        val props = ImapProperties()
        val service = ImapMailService(props, null, null, null)
        // 安全性方針（案A）: フォルダー名文字列による Spam 判定は全廃（常に false）
        assertFalse(service.checkSpamFolder("迷惑メール"))
        assertFalse(service.checkSpamFolder("Junk"))
        assertFalse(ImapMailService.isSpamFolder("Junk"))
    }

    @Test
    fun testIsSystemFolder() {
        // INBOX と Archive のみフォルダー名で判定可能、その他は属性でのみ判定
        assertTrue(ImapMailService.isSystemFolder("INBOX"))
        assertTrue(ImapMailService.isSystemFolder("inbox"))
        assertTrue(ImapMailService.isSystemFolder("Archive"))
        assertTrue(ImapMailService.isSystemFolder("アーカイブ"))

        assertFalse(ImapMailService.isSystemFolder("Sent"))
        assertFalse(ImapMailService.isSystemFolder("Trash"))
        assertFalse(ImapMailService.isSystemFolder("ごみ箱"))
        assertFalse(ImapMailService.isSystemFolder("Work"))
    }

    @Test
    fun testIsCacheExcludedFolder() {
        val props = ImapProperties()
        val service = ImapMailService(props, null, null, null)

        // フォルダー名文字列のみの場合は誤判定防止のためキャッシュ除外しない（false）
        assertFalse(service.checkCacheExcludedFolder("Draft"))
        assertFalse(service.checkCacheExcludedFolder("Trash"))
        assertFalse(service.checkCacheExcludedFolder("Junk"))
        assertFalse(service.checkCacheExcludedFolder("INBOX"))
        assertFalse(service.checkCacheExcludedFolder("Work"))
        assertFalse(service.checkCacheExcludedFolder(""))
    }

    @Test
    fun testValidateFolderName() {
        val props = ImapProperties()
        val service = ImapMailService(props, null, null, null)

        // 正常系
        assertDoesNotThrow { service.validateFolderName("MyFolder") }
        assertDoesNotThrow { service.validateFolderName("重要_2026") }

        // 空文字・空白のみ
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName(null) }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("   ") }

        // 階層区切り文字（/ や \）
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Folder/SubFolder") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Folder\\SubFolder") }

        // 改行・制御文字
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Folder\nName") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Folder\rName") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Folder\tName") }

        // システム予約フォルダー
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("INBOX") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("Archive") }
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("アーカイブ") }

        // 100文字超
        assertThrows(IllegalArgumentException::class.java) { service.validateFolderName("A".repeat(101)) }
    }
}
