package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.FromHeaderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.service.cache.InMemorySortRuleRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class SortRuleServiceAndXmlTest {

    private val repository = InMemorySortRuleRepository()
    private val management = SortRuleManagementService(repository)
    private val sorter = DefaultMailSortRuleService(ImapProperties(), repository)

    private val folders = listOf(
        FolderDto("INBOX", "INBOX", true, FolderRole.INBOX),
        FolderDto("Shopping", "Shopping", true, FolderRole.OTHER),
        FolderDto("Money", "Money", true, FolderRole.OTHER),
        FolderDto("Archive", "Archive", true, FolderRole.ARCHIVE),
        FolderDto("Trash", "Trash", true, FolderRole.TRASH),
        FolderDto("Junk", "Junk", true, FolderRole.JUNK),
        FolderDto("Sent", "Sent", true, FolderRole.SENT),
        FolderDto("Drafts", "Drafts", true, FolderRole.DRAFTS)
    )

    private fun target(address: String, rules: List<SortRuleDto>): String? {
        val header = CachedHeaderDto(
            uid = 1L, subject = "件名",
            fromHeader = FromHeaderDto("名前", address, address.substringAfterLast('@'), address),
            to = null, cc = null, bcc = null, replyTo = null, sentDate = null, internalDate = null,
            receivedDate = null, hasAttachment = false, bimiLogoUrl = null, authResult = null
        )
        return sorter.matchRule(rules, header)?.targetFolder
    }

    private fun parse(xml: String) = management.parseXml(xml.byteInputStream(), folders)

    @Test
    fun `ドメインの設定は配下のドメインにも当てはまり、似た名前の別ドメインには当てはまらない`() {
        val rules = management.saveRules("u", listOf(SortRuleDto("shop.example", "Shopping")), folders)

        assertEquals("Shopping", target("a@shop.example", rules))
        assertEquals("Shopping", target("A@Mail.SHOP.example", rules))
        assertNull(target("a@myshop.example", rules))
        assertNull(target("a@shop.example.evil.test", rules))
    }

    @Test
    fun `アドレスの設定は完全に一致するアドレスだけに当てはまる`() {
        val rules = management.saveRules(
            "u",
            listOf(
                SortRuleDto("Taro@Gmail.com", "Money")
            ),
            folders
        )

        assertEquals("Money", target("taro@gmail.com", rules))
        assertNull(target("xtaro@gmail.com", rules))
    }

    @Test
    fun `ドメインの設定はどの階層にもでき、複数に当てはまれば細かい方を使う`() {
        val rules = management.saveRules(
            "u",
            listOf(
                SortRuleDto("com.pl", "Archive"),
                SortRuleDto("shop.com.pl", "Shopping"),
                SortRuleDto("card.shop.com.pl", "Money"),
                SortRuleDto("news@card.shop.com.pl", "Archive")
            ),
            folders
        )

        assertEquals("Archive", target("a@other.com.pl", rules))
        assertEquals("Shopping", target("a@shop.com.pl", rules))
        assertEquals("Shopping", target("a@deep.mail.shop.com.pl", rules))
        assertEquals("Money", target("a@card.shop.com.pl", rules))
        assertEquals("Money", target("a@x.card.shop.com.pl", rules))
        assertEquals("Archive", target("news@card.shop.com.pl", rules))
        assertEquals(rules, management.getRules("u"))
    }

    @Test
    fun `受信箱・迷惑メール・ごみ箱も振り分け先にできる`() {
        val rules = listOf(SortRuleDto("spam.example", "Junk"), SortRuleDto("ads.example", "Trash"), SortRuleDto("family.example", "INBOX"))

        assertEquals(rules, management.saveRules("u", rules, folders))
    }

    @Test
    fun `使えない振り分け先と不正な差出人は保存しない`() {
        for (folder in listOf("", "Missing", "Sent", "Drafts")) {
            assertThrows(IllegalArgumentException::class.java, {
                management.saveRules("u", listOf(SortRuleDto("shop.example", folder)), folders)
            }, folder)
        }
        for (rule in listOf(
            SortRuleDto(" ", "Shopping"),
            SortRuleDto("shop example", "Shopping"),
            SortRuleDto("@shop.example", "Shopping")
        )) {
            assertThrows(IllegalArgumentException::class.java, { management.saveRules("u", listOf(rule), folders) }, "$rule")
        }
        assertTrue(management.getRules("u").isEmpty())
    }

    @Test
    fun `重複と上限超えは保存しない`() {
        fun rule(value: String) = SortRuleDto(value, "Shopping")

        assertThrows(IllegalArgumentException::class.java) {
            management.saveRules("u", listOf(rule("shop.example"), rule("SHOP.example")), folders)
        }
        val max = (1..MAX_SORT_RULES).map { rule("shop$it.example") }
        assertEquals(MAX_SORT_RULES, management.saveRules("u", max, folders).size)
        assertThrows(IllegalArgumentException::class.java) {
            management.saveRules("u", max + rule("over.example"), folders)
        }
    }

    @Test
    fun `書き出したXMLを読み込むと、元に戻る`() {
        val saved = management.saveRules(
            "u",
            listOf(
                SortRuleDto("shop.example", "Shopping"),
                SortRuleDto("a&b<c>@gmail.com", "Money")
            ),
            folders
        )

        val imported = parse(SortRuleXmlExporter.export(saved).toString(Charsets.UTF_8))

        assertEquals(saved, imported.rules)
        assertEquals(emptyList<String>(), imported.skippedValues)
    }

    @Test
    fun `XMLにある使えないフォルダーの設定は取り込まずに知らせ、保存もしない`() {
        val imported = parse(
            """<sort-rules>
              <rule value="shop.example" folder="Shopping"/>
              <rule value="old.example" folder="Missing"/>
              <rule value="self.example" folder="Sent"/>
            </sort-rules>"""
        )

        assertEquals(listOf("shop.example"), imported.rules.map { it.value })
        assertEquals(listOf("old.example", "self.example"), imported.skippedValues)
        assertTrue(management.getRules("u").isEmpty())
    }

    @Test
    fun `以前の形式や壊れたXML、外部実体を使うXMLは読み込まない`() {
        for (xml in listOf(
            "<wmsieve><filter active=\"true\"/></wmsieve>",
            "<sort-rules><rule",
            "<sort-rules><filter value=\"shop.example\" folder=\"Shopping\"/></sort-rules>",
            "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><sort-rules>&e;</sort-rules>"
        )) {
            assertThrows(IllegalArgumentException::class.java, { parse(xml) }, xml)
        }
    }

    @Test
    fun `フォルダー名を変えると、下のフォルダーも含めて振り分け先が追従する`() {
        fun rule(value: String, folder: String) = SortRuleDto(value, folder)
        repository.saveRules("u", listOf(rule("a.example", "Work"), rule("b.example", "Work/Sub"), rule("c.example", "Workshop")))

        assertEquals(2, management.renameTargetFolder("u", "Work", "Job"))
        assertEquals(listOf("Job", "Job/Sub", "Workshop"), management.getRules("u").map { it.targetFolder })
    }
}
