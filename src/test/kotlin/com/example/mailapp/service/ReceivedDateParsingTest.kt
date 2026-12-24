package com.example.mailapp.service

import jakarta.mail.Message
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.Mockito.`when`
import java.util.Date

internal class ReceivedDateParsingTest {

    @Test
    @DisplayName("INTERNALDATE (msg.getReceivedDate()) が受信日時として取得される")
    fun testGetInternalDateSafe() {
        val mockMsg = Mockito.mock(Message::class.java)
        val internalDate = Date(1700000000000L) // 固定日時
        `when`(mockMsg.receivedDate).thenReturn(internalDate)

        val m = ImapMailService.Companion::class.java.getDeclaredMethod("getInternalDateSafe", Message::class.java)
        m.isAccessible = true
        val result = m.invoke(ImapMailService.Companion, mockMsg) as Date?

        assertNotNull(result)
        assertEquals(internalDate, result)
    }
}
