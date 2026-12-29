package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.SortRuleRepository
import jakarta.mail.Message
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.imap.IMAPFolder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.invocation.InvocationOnMock
import java.util.Optional
import java.util.Properties

/** 振り分けで意図しないメールを動かさないことを保証する。 */
internal class ImapDispatchSafetyTest {

    private val movedSubjects = mutableListOf<String>()

    private fun mail(subject: String): Message =
        MimeMessage(Session.getInstance(Properties())).apply {
            this.subject = subject
            setText("body")
        }

    private inline fun <reified T> mockWith(crossinline answers: (InvocationOnMock) -> Any?): T =
        mock(T::class.java) { invocation -> answers(invocation) }

    private val noMatchRules = mockWith<MailSortRuleService> {
        when (it.method.name) {
            "matchTargetFolder" -> Optional.empty<String>()
            "resolveFallbackFolder" -> "Archive"
            else -> Mockito.RETURNS_DEFAULTS.answer(it)
        }
    }

    private fun dispatch(
        mailbox: Map<Long, Message>,
        uids: List<Long>,
        rules: MailSortRuleService = noMatchRules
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
                "listSortedFolders" -> emptyList<FolderDto>()
                else -> Mockito.RETURNS_DEFAULTS.answer(it)
            }
        }
        return ImapMessageCommandService(connections, ImapProperties(), null, null, null, null, rules, folderSupport)
            .dispatchMessages("default", "user", "pass", "INBOX", uids)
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
        val result = dispatch(mapOf(49L to mail("first"), 51L to mail("last")), listOf(49L, 50L, 51L))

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
            dispatch(mapOf(1L to mail("keep")), listOf(1L), DefaultMailSortRuleService(ImapProperties(), brokenRepository))
        }
        assertEquals(emptyList<String>(), movedSubjects)
    }
}
