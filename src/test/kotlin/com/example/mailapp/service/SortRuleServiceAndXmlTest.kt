package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.CachedHeaderDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.FromHeaderDto
import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.service.cache.InMemorySortRuleRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

internal class SortRuleServiceAndXmlTest {

    private lateinit var repository: InMemorySortRuleRepository
    private lateinit var managementService: SortRuleManagementService
    private lateinit var sortRuleService: DefaultMailSortRuleService

    private val sampleFolders = listOf(
        FolderDto("INBOX", "INBOX", true, FolderRole.INBOX),
        FolderDto("Sent", "Sent", true, FolderRole.SENT),
        FolderDto("Drafts", "Drafts", true, FolderRole.DRAFTS),
        FolderDto("Shopping", "Shopping", true, FolderRole.OTHER),
        FolderDto("Shopping/Shipped", "Shipped", true, FolderRole.OTHER),
        FolderDto("Urgent", "Urgent", true, FolderRole.OTHER),
        FolderDto("Team", "Team", true, FolderRole.OTHER),
        FolderDto("123", "123", true, FolderRole.OTHER),
        FolderDto("OldFolder", "OldFolder", true, FolderRole.OTHER),
        FolderDto("KeepFolder", "KeepFolder", true, FolderRole.OTHER),
        FolderDto("OldWork", "OldWork", true, FolderRole.OTHER),
        FolderDto("OldWork/Project", "Project", true, FolderRole.OTHER),
        FolderDto("Archive", "Archive", true, FolderRole.ARCHIVE)
    )

    @BeforeEach
    fun setUp() {
        repository = InMemorySortRuleRepository()
        managementService = SortRuleManagementService(repository, ImapProperties())
        sortRuleService = DefaultMailSortRuleService(ImapProperties(), repository)
    }

    private fun header(
        fromRaw: String? = "山田 太郎 <yamada@example.com>",
        to: String? = "user@example.com",
        cc: String? = null,
        subject: String? = "お知らせ",
        fromAddress: String? = "yamada@example.com",
        fromDomain: String? = "example.com"
    ): CachedHeaderDto {
        return CachedHeaderDto(
            uid = 1L,
            subject = subject,
            fromHeader = FromHeaderDto("山田 太郎", fromAddress, fromDomain, fromRaw),
            to = to,
            cc = cc,
            bcc = null,
            replyTo = null,
            sentDate = null,
            internalDate = null,
            receivedDate = null,
            hasAttachment = false,
            bimiLogoUrl = null,
            authResult = null
        )
    }

    @Test
    @DisplayName("上から順に評価し、全AND条件に一致した最初のルールの移動先を返す")
    fun testRuleOrderAndAndConditions() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false),
                    SortRuleConditionDto(SortRuleField.SUBJECT, "発送", false)
                ),
                targetFolder = "Shopping/Shipped"
            ),
            SortRuleDto(
                id = "r2",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)
                ),
                targetFolder = "Shopping"
            )
        )
        managementService.saveRules("user1", rules, sampleFolders)

        val h1 = header(fromRaw = "Amazon <auto@amazon.co.jp>", subject = "ご注文商品の発送")
        assertEquals("Shopping/Shipped", sortRuleService.matchTargetFolder("user1", "INBOX", h1).orElse(null))

        val h2 = header(fromRaw = "Amazon <auto@amazon.co.jp>", subject = "ご注文の確認")
        assertEquals("Shopping", sortRuleService.matchTargetFolder("user1", "INBOX", h2).orElse(null))

        val h3 = header(fromRaw = "other@example.org", subject = "こんにちは")
        assertTrue(sortRuleService.matchTargetFolder("user1", "INBOX", h3).isEmpty)
    }

    @Test
    @DisplayName("大文字・小文字の区別とFrom表示名を含む照合、To/Cc照合が正しく動作する")
    fun testCaseSensitivityAndFields() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.SUBJECT, "URGENT", caseSensitive = true)
                ),
                targetFolder = "Urgent"
            ),
            SortRuleDto(
                id = "r2",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM, "山田", caseSensitive = false),
                    SortRuleConditionDto(SortRuleField.TO_OR_CC, "team-cc", caseSensitive = false)
                ),
                targetFolder = "Team"
            )
        )
        managementService.saveRules("user1", rules, sampleFolders)

        val lowerUrgent = header(subject = "urgent notice")
        assertTrue(sortRuleService.matchTargetFolder("user1", "INBOX", lowerUrgent).isEmpty)

        val exactUrgent = header(subject = "URGENT notice")
        assertEquals("Urgent", sortRuleService.matchTargetFolder("user1", "INBOX", exactUrgent).orElse(null))

        val ccMatched = header(fromRaw = "山田 太郎 <yamada@example.com>", to = "a@b.com", cc = "Team-CC <team-cc@example.com>")
        assertEquals("Team", sortRuleService.matchTargetFolder("user1", "INBOX", ccMatched).orElse(null))
    }

    @Test
    @DisplayName("50件超過・項目重複・送信箱/下書き指定は保存時にエラーとなる")
    fun testSaveValidation() {
        val tooMany = (1..MAX_SORT_RULES + 1).map { i ->
            SortRuleDto(
                id = "r$i",
                conditions = listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "s$i", false)),
                targetFolder = "Folder$i"
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", tooMany, sampleFolders)
        }

        val duplicateFields = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.SUBJECT, "a", false),
                    SortRuleConditionDto(SortRuleField.SUBJECT, "b", false)
                ),
                targetFolder = "Shopping"
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", duplicateFields, sampleFolders)
        }

        val sentTarget = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)),
                targetFolder = "Sent"
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", sentTarget, sampleFolders)
        }

        val draftsTarget = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)),
                targetFolder = "Drafts"
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", draftsTarget, sampleFolders)
        }

        // 存在しないフォルダーは有効状態では保存エラー
        val newFolderRule = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)),
                targetFolder = "NonExistentFolder",
                enabled = true
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", newFolderRule, sampleFolders)
        }

        // 無効状態のルールなら振り分け先フォルダーが空でも保存可能
        val disabledEmptyTargetRule = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)),
                targetFolder = "",
                enabled = false
            )
        )
        val saved = managementService.saveRules("user1", disabledEmptyTargetRule, sampleFolders)
        assertEquals("", saved[0].targetFolder)
        assertFalse(saved[0].enabled)

        // 有効状態で振り分け先フォルダーが空の場合はエラー
        val enabledEmptyTargetRule = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a", false)),
                targetFolder = "",
                enabled = true
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", enabledEmptyTargetRule, sampleFolders)
        }
    }

    @Test
    @DisplayName("EUC-JP エンコーディングの wmsieve XML を正しく読み取り、保存するまで既存ルールを変更しない")
    fun testImportEucJpXml() {
        // 既存ルールを1件入れておく
        managementService.saveRules(
            "user1",
            listOf(SortRuleDto("old", listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "old", false)), "OldFolder")),
            sampleFolders
        )

        val xml = """
            <?xml version="1.0" encoding="EUC-JP"?>
            <wmsieve>
            <id>ANA19523</id>
            <name>recipient@example.com</name>
            <filter active="false">
            <condition active="true" do="Shopping">
            <term border="include" casematch="false" target="from">amazon.co.jp</term>
            </condition>
            <condition active="false" do="123">
            <term border="include" casematch="true" target="tocc">uc</term>
            <term border="include" casematch="false" target="subject">ログイン</term>
            </condition>
            </filter>
            </wmsieve>
        """.trimIndent()

        val eucJpBytes = xml.toByteArray(Charset.forName("EUC-JP"))
        val imported = managementService.parseXml(ByteArrayInputStream(eucJpBytes), sampleFolders)

        assertEquals(2, imported.size)
        assertEquals("Shopping", imported[0].targetFolder)
        assertTrue(imported[0].enabled)
        assertEquals(SortRuleField.FROM, imported[0].conditions[0].field)
        assertFalse(imported[0].conditions[0].caseSensitive)

        assertEquals("123", imported[1].targetFolder)
        assertFalse(imported[1].enabled)
        assertEquals(2, imported[1].conditions.size)
        assertEquals(SortRuleField.TO_OR_CC, imported[1].conditions[0].field)
        assertTrue(imported[1].conditions[0].caseSensitive)
        assertEquals("ログイン", imported[1].conditions[1].value)

        // 読み取っただけでは既存ルールを変更せず、保存して初めて置き換わる
        assertEquals(listOf("old"), managementService.getRules("user1").map { it.id })
        managementService.saveRules("user1", imported, sampleFolders)
        assertEquals(imported, managementService.getRules("user1"))
    }

    @Test
    @DisplayName("非対応の border や項目重複、XXE を含む XML はエラーとなり既存ルールを上書きしない")
    fun testImportXmlErrorsKeepExistingRules() {
        managementService.saveRules(
            "user1",
            listOf(SortRuleDto("keep", listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "keep", false)), "KeepFolder")),
            sampleFolders
        )

        val unsupportedBorder = """
            <?xml version="1.0" encoding="UTF-8"?>
            <wmsieve>
              <filter>
                <condition active="true" do="Shopping">
                  <term border="prefix" casematch="false" target="from">amazon.co.jp</term>
                </condition>
              </filter>
            </wmsieve>
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            managementService.parseXml(ByteArrayInputStream(unsupportedBorder.toByteArray(StandardCharsets.UTF_8)), sampleFolders)
        }

        val xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <wmsieve><filter><condition do="Shopping"><term border="include" casematch="false" target="from">&xxe;</term></condition></filter></wmsieve>
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            managementService.parseXml(ByteArrayInputStream(xxeXml.toByteArray(StandardCharsets.UTF_8)), sampleFolders)
        }

        val invalidActiveXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <wmsieve><filter><condition active="yes" do="Shopping"><term border="include" casematch="false" target="from">a</term></condition></filter></wmsieve>
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            managementService.parseXml(ByteArrayInputStream(invalidActiveXml.toByteArray(StandardCharsets.UTF_8)), sampleFolders)
        }

        val remaining = managementService.getRules("user1")
        assertEquals(1, remaining.size)
        assertEquals("KeepFolder", remaining[0].targetFolder)
    }

    @Test
    @DisplayName("XMLエクスポートした内容をそのまま再インポートして復元できる")
    fun testExportXmlRoundTrip() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp & <test>", false)
                ),
                targetFolder = "Shopping"
            ),
            SortRuleDto(
                id = "r2",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.TO_OR_CC, "uc", true),
                    SortRuleConditionDto(SortRuleField.SUBJECT, "ログイン", false)
                ),
                targetFolder = "123",
                enabled = false
            )
        )

        val exportedBytes = SortRuleXmlExporter.export(rules)
        val exportedStr = String(exportedBytes, StandardCharsets.UTF_8)
        assertTrue(exportedStr.contains("standalone=\"yes\""))
        assertTrue(exportedStr.contains("active=\"false\""))
        val reparsed = SortRuleXmlParser.parse(ByteArrayInputStream(exportedBytes))

        assertEquals(2, reparsed.size)
        assertEquals("Shopping", reparsed[0].targetFolder)
        assertTrue(reparsed[0].enabled)
        assertEquals("amazon.co.jp & <test>", reparsed[0].conditions[0].value)
        assertFalse(reparsed[0].conditions[0].caseSensitive)
        assertEquals("123", reparsed[1].targetFolder)
        assertFalse(reparsed[1].enabled)
        assertEquals(2, reparsed[1].conditions.size)
        assertEquals(SortRuleField.TO_OR_CC, reparsed[1].conditions[0].field)
        assertTrue(reparsed[1].conditions[0].caseSensitive)
        assertEquals(SortRuleField.SUBJECT, reparsed[1].conditions[1].field)
        assertEquals("ログイン", reparsed[1].conditions[1].value)
    }

    @Test
    @DisplayName("フォルダー名変更時に一致するルールの振り分け先フォルダーを追従更新する")
    fun testRenameTargetFolder() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "a@example.com", false)),
                targetFolder = "OldWork"
            ),
            SortRuleDto(
                id = "r2",
                conditions = listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "sub", false)),
                targetFolder = "OldWork/Project"
            ),
            SortRuleDto(
                id = "r3",
                conditions = listOf(SortRuleConditionDto(SortRuleField.SUBJECT, "other", false)),
                targetFolder = "Shopping"
            )
        )
        managementService.saveRules("user1", rules, sampleFolders)

        val updatedCount = managementService.renameTargetFolder("user1", "OldWork", "NewWork")
        assertEquals(2, updatedCount)

        val updatedRules = managementService.getRules("user1")
        assertEquals("NewWork", updatedRules[0].targetFolder)
        assertEquals("NewWork/Project", updatedRules[1].targetFolder)
        assertEquals("Shopping", updatedRules[2].targetFolder)

        val noChangeCount = managementService.renameTargetFolder("user1", "NotExists", "Any")
        assertEquals(0, noChangeCount)
    }

    @Test
    @DisplayName("XMLインポート時に存在しないフォルダーが指定されていた場合は振り分け先を空かつ無効にする")
    fun testImportXmlWithUnknownFolderBecomesEmptyAndDisabled() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <wmsieve>
              <filter>
                <condition active="true" do="MissingFolder">
                  <term border="domain" casematch="false" target="from">example.com</term>
                </condition>
                <condition active="true" do="Shopping">
                  <term border="domain" casematch="false" target="from">amazon.co.jp</term>
                </condition>
              </filter>
            </wmsieve>
        """.trimIndent()

        val imported = managementService.parseXml(
            ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)),
            sampleFolders
        )

        assertEquals(2, imported.size)
        assertEquals("", imported[0].targetFolder)
        assertFalse(imported[0].enabled)
        assertEquals("Shopping", imported[1].targetFolder)
        assertTrue(imported[1].enabled)

        // 空かつ無効のルールを含む一覧をそのままエクスポート→再インポートしても復元できる
        val exportedBytes = SortRuleXmlExporter.export(imported)
        val reparsed = managementService.parseXml(
            ByteArrayInputStream(exportedBytes),
            sampleFolders
        )
        assertEquals(2, reparsed.size)
        assertEquals("", reparsed[0].targetFolder)
        assertFalse(reparsed[0].enabled)

        // 自動補正で無効になったルールを含んでいても、そのまま保存できる
        assertEquals(imported, managementService.saveRules("user1", imported, sampleFolders))
    }

    @Test
    @DisplayName("matchRule は渡されたルールリストを上から評価して最初に一致したルールを返す")
    fun testMatchRulePriorityAndNoMatch() {
        val rule1 = SortRuleDto(
            id = "r1",
            conditions = listOf(
                SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false),
                SortRuleConditionDto(SortRuleField.SUBJECT, "発送", false)
            ),
            targetFolder = "Shipping"
        )
        val rule2 = SortRuleDto(
            id = "r2",
            conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
            targetFolder = "Shopping"
        )
        val rule3 = SortRuleDto(
            id = "r3",
            conditions = listOf(SortRuleConditionDto(SortRuleField.TO_OR_CC, "billing@", true)),
            targetFolder = "Billing"
        )
        val rules = listOf(rule1, rule2, rule3)

        val matched1 = sortRuleService.matchRule(
            rules,
            header(fromRaw = "Amazon <auto@amazon.co.jp>", subject = "商品を発送しました")
        )
        assertEquals("r1", matched1?.id)

        val matched2 = sortRuleService.matchRule(
            rules,
            header(fromRaw = "Amazon <auto@amazon.co.jp>", subject = "セールのお知らせ")
        )
        assertEquals("r2", matched2?.id)

        val matched3 = sortRuleService.matchRule(
            rules,
            header(fromRaw = "other@example.com", to = "billing@example.com", subject = "請求書")
        )
        assertEquals("r3", matched3?.id)

        val unmatched = sortRuleService.matchRule(
            rules,
            header(fromRaw = "friend@example.com", to = "BILLING@example.com", subject = "雑談")
        )
        assertNull(unmatched)
    }

    @Test
    @DisplayName("無効化されたルールは評価からスキップされ後続の有効ルールに一致する")
    fun testDisabledRuleIsSkipped() {
        val rules = listOf(
            SortRuleDto(
                id = "r1",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "DisabledFolder",
                enabled = false
            ),
            SortRuleDto(
                id = "r2",
                conditions = listOf(SortRuleConditionDto(SortRuleField.FROM, "amazon.co.jp", false)),
                targetFolder = "Shopping",
                enabled = true
            )
        )
        managementService.saveRules("user1", rules, sampleFolders)

        val h = header(fromRaw = "Amazon <auto@amazon.co.jp>", subject = "注文確認")
        assertEquals("Shopping", sortRuleService.matchTargetFolder("user1", "INBOX", h).orElse(null))
    }

    @Test
    @DisplayName("FROM_DOMAIN は完全一致とサブドメイン後方一致のみを許可し、正規化・排他・XML入出力が正しく動作する")
    fun testFromDomainRuleMatchingNormalizationAndXml() {
        val rules = listOf(
            SortRuleDto(
                id = "d1",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM_DOMAIN, " @AAA.COM ", caseSensitive = true)
                ),
                targetFolder = "Shopping"
            )
        )
        val saved = managementService.saveRules("user1", rules, sampleFolders)
        assertEquals("aaa.com", saved[0].conditions[0].value)
        assertFalse(saved[0].conditions[0].caseSensitive)

        // 完全一致・サブドメイン一致・大文字小文字無視
        assertEquals(
            "Shopping",
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "User <user@aaa.com>", fromAddress = "user@aaa.com", fromDomain = "aaa.com")
            ).orElse(null)
        )
        assertEquals(
            "Shopping",
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "Mail <user@mail.aaa.com>", fromAddress = "user@mail.aaa.com", fromDomain = "mail.aaa.com")
            ).orElse(null)
        )
        assertEquals(
            "Shopping",
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "Sub <USER@Sub.AAA.COM>", fromAddress = "USER@Sub.AAA.COM", fromDomain = "Sub.AAA.COM")
            ).orElse(null)
        )

        // 別ドメイン・中間一致・表示名偽装は不一致
        assertNull(
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "user@myaaa.com", fromAddress = "user@myaaa.com", fromDomain = "myaaa.com")
            ).orElse(null)
        )
        assertNull(
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "user@aaa.com.evil.net", fromAddress = "user@aaa.com.evil.net", fromDomain = "aaa.com.evil.net")
            ).orElse(null)
        )
        assertNull(
            sortRuleService.matchTargetFolder(
                "user1",
                "INBOX",
                header(fromRaw = "aaa.com <evil@fake.net>", fromAddress = "evil@fake.net", fromDomain = "fake.net")
            ).orElse(null)
        )

        // FROM と FROM_DOMAIN の同時指定は保存時にエラー
        val conflictRules = listOf(
            SortRuleDto(
                id = "conflict",
                conditions = listOf(
                    SortRuleConditionDto(SortRuleField.FROM_DOMAIN, "aaa.com", false),
                    SortRuleConditionDto(SortRuleField.FROM, "aaa", false)
                ),
                targetFolder = "Shopping"
            )
        )
        assertThrows(IllegalArgumentException::class.java) {
            managementService.saveRules("user1", conflictRules, sampleFolders)
        }

        // XML エクスポート → 再インポートのラウンドトリップ
        val exportedBytes = SortRuleXmlExporter.export(saved)
        val exportedStr = String(exportedBytes, StandardCharsets.UTF_8)
        assertTrue(exportedStr.contains("border=\"domain\""))
        assertTrue(exportedStr.contains("target=\"from\""))
        assertTrue(exportedStr.contains("casematch=\"false\""))

        val reparsed = SortRuleXmlParser.parse(ByteArrayInputStream(exportedBytes))
        assertEquals(1, reparsed.size)
        assertEquals(SortRuleField.FROM_DOMAIN, reparsed[0].conditions[0].field)
        assertEquals("aaa.com", reparsed[0].conditions[0].value)
        assertFalse(reparsed[0].conditions[0].caseSensitive)

        // from 以外の border="domain" や XML 内の FROM + FROM_DOMAIN 併用はエラー
        val invalidDomainTargetXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <wmsieve><filter><condition do="Shopping"><term border="domain" casematch="false" target="subject">aaa.com</term></condition></filter></wmsieve>
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            SortRuleXmlParser.parse(ByteArrayInputStream(invalidDomainTargetXml.toByteArray(StandardCharsets.UTF_8)))
        }

        val conflictXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <wmsieve><filter><condition do="Shopping">
              <term border="domain" casematch="false" target="from">aaa.com</term>
              <term border="include" casematch="false" target="from">aaa</term>
            </condition></filter></wmsieve>
        """.trimIndent()
        assertThrows(IllegalArgumentException::class.java) {
            SortRuleXmlParser.parse(ByteArrayInputStream(conflictXml.toByteArray(StandardCharsets.UTF_8)))
        }
    }
}
