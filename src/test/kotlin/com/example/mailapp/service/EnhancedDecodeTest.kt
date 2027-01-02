package com.example.mailapp.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class EnhancedDecodeTest {

    @Test
    fun testDecodeHeaderNonStandardEncodedWords() {
        val s1 = "サンプル=?utf-8?q?=E3=83=BB=E3=82=B5=E3=83=BC=E3=83=93=E3=82=B9?= <service@example.com>"
        val s2 = "Re: 3=?ISO-2022-JP?B?GyRCN24kTkRqTmMlXyE8JUYlIyVzJTAkTiQqQ04kaSQ7GyhC?="

        val d1 = ImapMessageParser.decodeHeader(s1)
        val d2 = ImapMessageParser.decodeHeader(s2)

        assertEquals("サンプル・サービス <service@example.com>", d1)
        assertEquals("Re: 3月の定例ミーティングのお知らせ", d2)
    }

    @Test
    fun testDecodeHeaderStandardAndNullCases() {
        assertEquals("(題名なし)", ImapMessageParser.decodeHeader(null))
        assertEquals("(題名なし)", ImapMessageParser.decodeHeader("   "))
        assertEquals("テストメール", ImapMessageParser.decodeHeader("テストメール"))
    }

    @Test
    fun testDecodeSplitMultibyteAcrossEncodedWords() {
        val raw = "=?utf-8?Q?=E3=82=B5=E3=83=B3=E3=83=97=E3=83=AB=E6=A0=AA=E5=BC?=\r\n =?utf-8?Q?=8F=E4=BC=9A=E7=A4=BE?= <auto-reply@example.com>"
        val addresses: Array<jakarta.mail.Address> =
            jakarta.mail.internet.InternetAddress.parseHeader(raw, false).map { it as jakarta.mail.Address }.toTypedArray()
        val decoded = ImapMessageParser.decodeOptionalAddresses(addresses)
        assertEquals("サンプル株式会社 <auto-reply@example.com>", decoded)
    }
}
