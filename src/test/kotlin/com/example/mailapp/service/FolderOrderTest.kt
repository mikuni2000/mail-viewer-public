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
        val service = ImapFolderSupport(props)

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
        assertFalse(ImapFolderSupport().determineFolderRoleByName("Sent").isSentOrDrafts())
        assertFalse(ImapFolderSupport().determineFolderRoleByName("Draft").isSentOrDrafts())
        assertFalse(ImapFolderSupport().determineFolderRoleByName("送信済み").isSentOrDrafts())
        assertFalse(ImapFolderSupport().determineFolderRoleByName("下書き").isSentOrDrafts())
    }

    @Test
    fun testIsSpamFolder() {
        val props = ImapProperties()
        val service = ImapFolderSupport(props)
        // 安全性方針（案A）: フォルダー名文字列による Spam 判定は全廃（常に false）
        assertFalse(service.determineFolderRoleByName("迷惑メール").isSpam())
        assertFalse(service.determineFolderRoleByName("Junk").isSpam())
    }

    @Test
    fun testIsSystemFolder() {
        // INBOX と Archive のみフォルダー名で判定可能、その他は属性でのみ判定
        assertTrue(ImapFolderSupport().checkSystemFolder("INBOX"))
        assertTrue(ImapFolderSupport().checkSystemFolder("inbox"))
        assertTrue(ImapFolderSupport().checkSystemFolder("Archive"))
        assertTrue(ImapFolderSupport().checkSystemFolder("アーカイブ"))

        assertFalse(ImapFolderSupport().checkSystemFolder("Sent"))
        assertFalse(ImapFolderSupport().checkSystemFolder("Trash"))
        assertFalse(ImapFolderSupport().checkSystemFolder("ごみ箱"))
        assertFalse(ImapFolderSupport().checkSystemFolder("Work"))
    }

    @Test
    fun testIsCacheExcludedFolder() {
        val props = ImapProperties()
        val service = ImapFolderSupport(props)

        // フォルダー名文字列のみの場合は誤判定防止のためキャッシュ除外しない（false）
        assertFalse(service.determineFolderRoleByName("Draft").isCacheExcluded())
        assertFalse(service.determineFolderRoleByName("Trash").isCacheExcluded())
        assertFalse(service.determineFolderRoleByName("Junk").isCacheExcluded())
        assertFalse(service.determineFolderRoleByName("INBOX").isCacheExcluded())
        assertFalse(service.determineFolderRoleByName("Work").isCacheExcluded())
        assertFalse(service.determineFolderRoleByName("").isCacheExcluded())
    }

    @Test
    fun testValidateFolderName() {
        val props = ImapProperties()
        val service = ImapFolderSupport(props)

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
