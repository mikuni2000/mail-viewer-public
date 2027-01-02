package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.DispatchOptions
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.service.cache.HeaderCacheService
import com.example.mailapp.service.cache.InMemoryHeaderCacheService
import com.example.mailapp.service.cache.InMemorySortRuleRepository
import com.example.mailapp.service.cache.SortRuleRepository
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Message
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.IMAPFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.invocation.InvocationOnMock
import java.time.Duration
import java.util.Properties

/** 振り分けで意図しないメールを動かさないことを保証する。 */
internal class ImapDispatchSafetyTest {

    private val movedSubjects = mutableListOf<String>()
    private val fetchedItems = mutableListOf<FetchProfile.Item>()

    private fun mail(subject: String, from: String = "a@unset.example", flagged: Boolean = false): Message =
        MimeMessage(Session.getInstance(Properties())).apply {
            this.subject = subject
            setFrom(InternetAddress(from))
            setFlag(Flags.Flag.FLAGGED, flagged)
            setText("body")
        }

    private inline fun <reified T> mockWith(crossinline answers: (InvocationOnMock) -> Any?): T =
        mock(T::class.java) { invocation -> answers(invocation) }

    private val shopRules = InMemorySortRuleRepository().apply {
        saveRules("user", listOf(SortRuleDto("shop.example", "Shopping"), SortRuleDto("spam.example", "Junk"), SortRuleDto("ads.example", "Trash")))
    }

    private fun dispatch(
        mailbox: Map<Long, Message>,
        uids: List<Long>,
        options: DispatchOptions = DispatchOptions(),
        rules: SortRuleRepository = shopRules,
        headerCache: HeaderCacheService? = null
    ): DispatchResultDto {
        val unrelated = mail("unrelated")
        val folder = mockWith<IMAPFolder> { call ->
            when (call.method.name) {
                "getMessagesByUID" -> (call.arguments[0] as LongArray).map { mailbox[it] }.toTypedArray()
                "getMessageByUID" -> mailbox[call.arguments[0] as Long]
                "getMessage" -> unrelated
                "moveUIDMessages" -> {
                    (call.arguments[0] as Array<*>).mapTo(movedSubjects) { (it as Message).subject }
                    null
                }
                "fetch" -> {
                    fetchedItems += (call.arguments[1] as FetchProfile).items
                    null
                }
                "exists", "isOpen" -> true
                else -> Mockito.RETURNS_DEFAULTS.answer(call)
            }
        }
        val store = mockWith<Store> { if (it.method.name == "getFolder") folder else Mockito.RETURNS_DEFAULTS.answer(it) }
        val connections = mockWith<ImapConnectionFactory> {
            if (it.method.name == "connect") store else Mockito.RETURNS_DEFAULTS.answer(it)
        }
        val folderSupport = mockWith<ImapFolderSupport> {
            when (it.method.name) {
                "determineFolderRole" -> FolderRole.INBOX
                "listSortedFolders" -> listOf(
                    FolderDto("Junk", "Junk", true, FolderRole.JUNK),
                    FolderDto("Trash", "Trash", true, FolderRole.TRASH)
                )
                else -> Mockito.RETURNS_DEFAULTS.answer(it)
            }
        }
        return ImapMessageCommandService(
            connections, ImapProperties(), null, headerCache, null, Duration.ofDays(1),
            DefaultMailSortRuleService(ImapProperties(), rules), folderSupport
        ).dispatchMessages("default", "user", "pass", "INBOX", uids, options)
    }

    @Test
    fun `存在しないUIDは無関係のメールを移動せずスキップする`() {
        val result = dispatch(emptyMap(), listOf(50L))

        assertEquals(emptyList<String>(), movedSubjects)
        assertEquals(0, result.movedCount)
        assertEquals(1, result.skippedCount)
    }

    @Test
    fun `存在しないUIDが混在しても残りのメールは振り分ける`() {
        val mailbox = mapOf(49L to mail("first"), 51L to mail("last"))
        val result = dispatch(mailbox, listOf(49L, 50L, 51L))

        assertEquals(listOf("first", "last"), movedSubjects)
        assertEquals(2, result.movedCount)
        assertEquals(1, result.skippedCount)
        assertEquals(listOf(49L, 51L), result.results?.map { it.uid })
    }

    @Test
    fun `ルールを読み込めないときはアーカイブへ移さず中止する`() {
        val brokenRepository = mockWith<SortRuleRepository> {
            if (it.method.name == "getRules") throw IllegalStateException("redis down") else null
        }

        assertThrows(IllegalStateException::class.java) {
            dispatch(mapOf(1L to mail("keep")), listOf(1L), rules = brokenRepository)
        }
        assertEquals(emptyList<String>(), movedSubjects)
    }

    private val mixedMailbox
        get() = mapOf(
            1L to mail("設定済み", "news@mail.shop.example"),
            2L to mail("未設定"),
            3L to mail("フラグ付き", "news@shop.example", flagged = true)
        )

    @Test
    fun `未設定は常にアーカイブへ移り、フラグ付きは選ばなければ動かさない`() {
        val result = dispatch(mixedMailbox, listOf(1L, 2L, 3L))

        assertEquals(mapOf("Shopping" to 1, "Archive" to 1), result.destinations)
        assertEquals(listOf("設定済み", "未設定"), movedSubjects)
        assertEquals(1, result.skippedCount)
        assertEquals(mapOf("FLAGGED" to 1), result.skipReasons)
    }

    @Test
    fun `フラグ付きは選んだときだけ設定どおりに動かす`() {
        val flagged = dispatch(mixedMailbox, listOf(1L, 2L, 3L), DispatchOptions(includeFlagged = true))
        assertEquals(mapOf("Shopping" to 2, "Archive" to 1), flagged.destinations)
    }

    @Test
    fun `ヘッダーがキャッシュにあるメールも、フラグ付きなら動かさない`() {
        val mailbox = mixedMailbox
        val cache = InMemoryHeaderCacheService()
        val header = ImapMessageParser.toCachedHeaderDto(mailbox.getValue(3L), 3L, null)
        cache.put("user", "INBOX", 0L, 3L, header, Duration.ofDays(1))

        dispatch(mailbox, listOf(3L), DispatchOptions(), headerCache = cache)

        assertEquals(emptyList<String>(), movedSubjects)
        assertTrue(FetchProfile.Item.FLAGS in fetchedItems)
    }

    @Test
    fun `ドメインを振り分けていても、受信箱に決めた差出人は受信箱に残す`() {
        val rules = InMemorySortRuleRepository().apply {
            saveRules("user", listOf(SortRuleDto("shop.example", "Shopping"), SortRuleDto("order@shop.example", "INBOX")))
        }
        val mailbox = mapOf(1L to mail("広告", "news@shop.example"), 2L to mail("注文", "order@shop.example"))
        val result = dispatch(mailbox, listOf(1L, 2L), rules = rules)

        assertEquals(listOf("広告"), movedSubjects)
        assertEquals(mapOf("SAME_FOLDER" to 1), result.skipReasons)
    }

    @Test
    fun `ごみ箱と迷惑メール行きも設定どおりに動かし、フラグ付きは残す`() {
        val mailbox = mapOf(
            1L to mail("迷惑", "a@spam.example"),
            2L to mail("広告", "a@ads.example"),
            3L to mail("フラグ付き", "b@ads.example", flagged = true)
        )
        val result = dispatch(mailbox, mailbox.keys.toList(), DispatchOptions())

        assertEquals(mapOf("Junk" to 1, "Trash" to 1), result.destinations)
        assertEquals(listOf("迷惑", "広告"), movedSubjects)
        assertEquals(mapOf("FLAGGED" to 1), result.skipReasons)
    }
}
