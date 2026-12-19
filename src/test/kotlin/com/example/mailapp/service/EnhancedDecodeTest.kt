package com.example.mailapp.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class EnhancedDecodeTest {

    @Test
    fun testDecodeHeaderNonStandardEncodedWords() {
        val s1 = "エバーグリーン=?utf-8?q?=E3=83=BB=E3=83=AA=E3=83=86=E3=82=A4=E3=83=AA=E3=83=B3=E3=82=B0?= <EGR_DR-Service@egmkt.co.jp>"
        val s2 = "Re: Re: Re: Re: Re: 3=?ISO-2022-JP?B?GyRCRnwkT0Z8S1wzJEImQ2Y/NCRLQmdAYyQrGyhC?="

        val d1 = ImapMailService.decodeHeader(s1)
        val d2 = ImapMailService.decodeHeader(s2)

        assertEquals("エバーグリーン・リテイリング <EGR_DR-Service@egmkt.co.jp>", d1)
        assertEquals("Re: Re: Re: Re: Re: 3日は日本海側中心に大雪か", d2)
    }

    @Test
    fun testDecodeHeaderStandardAndNullCases() {
        assertEquals("(題名なし)", ImapMailService.decodeHeader(null))
        assertEquals("(題名なし)", ImapMailService.decodeHeader("   "))
        assertEquals("テストメール", ImapMailService.decodeHeader("テストメール"))
    }

    @Test
    fun testDecodeSplitMultibyteAcrossEncodedWords() {
        val raw = "=?utf-8?Q?=E3=83=8B=E3=83=95=E3=83=86=E3=82=A3=E6=A0=AA=E5=BC?=\r\n =?utf-8?Q?=8F=E4=BC=9A=E7=A4=BE?= <auto-reply@nifty.com>"
        val addresses: Array<jakarta.mail.Address> =
            jakarta.mail.internet.InternetAddress.parseHeader(raw, false).map { it as jakarta.mail.Address }.toTypedArray()
        val decoded = ImapMessageParser.decodeOptionalAddresses(addresses)
        assertEquals("ニフティ株式会社 <auto-reply@nifty.com>", decoded)
    }
}
