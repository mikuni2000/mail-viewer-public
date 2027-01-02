package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import jakarta.mail.Folder
import jakarta.mail.Session
import jakarta.mail.Store
import jakarta.mail.URLName
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Properties

class ImapMessageParserTest {

    @Test
    fun `text_plain と text_html に Content-Id が付いていても本文として抽出される`() {
        val rawEml = """
            MIME-Version: 1.0
            Content-Type: multipart/alternative; boundary="=-test-boundary"

            --=-test-boundary
            Content-Type: text/plain; charset=utf-8
            Content-Id: <text-part-id@example.com>

            プレーンテキスト本文です。
            --=-test-boundary
            Content-Type: text/html; charset=utf-8
            Content-Id: <html-part-id@example.com>

            <html><body><p>HTML本文です。</p></body></html>
            --=-test-boundary--
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.UTF_8)))
        val extracted = ImapMessageParser.extractBody(message)

        assertTrue(extracted.textBody.contains("プレーンテキスト本文です。"), "textBody should be extracted")
        assertTrue(extracted.htmlBody.contains("HTML本文です。"), "htmlBody should be extracted")
        assertEquals(0, extracted.inlineImages.size)
    }

    @Test
    fun `表示名にアットマークを含むバウンスメールのFromヘッダーが正しく抽出される`() {
        val rawEml = """
            Return-Path: <>
            From: =?utf-8?Q?@example=E3=83=A1=E3=83=BC=E3=83=AB=E3=82=B5=E3=83=BC=E3=83=93=E3=82=B9?= <noreply@example.com>
            Subject: Delivery Status Notification
            To: user@example.com
            MIME-Version: 1.0
            Content-Type: text/plain; charset=utf-8

            Delivery failed.
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.UTF_8)))
        val addresses = ImapMessageParser.getFromSafe(message)
        val rawFrom = ImapMessageParser.decodeAddresses(addresses)
        val summaryFrom = ImapMessageParser.decodeAddressesForSummary(addresses)
        val fromHeader = ImapMessageParser.parseFromHeader(addresses, rawFrom, summaryFrom)

        assertEquals("@exampleメールサービス", fromHeader.name)
        assertEquals("noreply@example.com", fromHeader.address)
        assertEquals("example.com", fromHeader.domain)
    }

    @Test
    fun `クォートなしで表示名にアットマークを含む生Fromヘッダーもフォールバックで救済される`() {
        val rawEml = """
            From: @example Service <noreply@example.com>
            Subject: Test
            Content-Type: text/plain; charset=utf-8

            body
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.UTF_8)))
        val addresses = ImapMessageParser.getFromSafe(message)
        val rawFrom = ImapMessageParser.decodeAddresses(addresses)
        val summaryFrom = ImapMessageParser.decodeAddressesForSummary(addresses)
        val fromHeader = ImapMessageParser.parseFromHeader(addresses, rawFrom, summaryFrom)

        assertEquals("@example Service", fromHeader.name)
        assertEquals("noreply@example.com", fromHeader.address)
        assertEquals("example.com", fromHeader.domain)
    }

    @Test
    fun `バウンスメールの配信ステータスと元メールヘッダーがデコードされて本文に含まれる`() {
        val rawEml = """
            From: =?utf-8?Q?@example=E3=83=A1=E3=83=BC=E3=83=AB=E3=82=B5=E3=83=BC=E3=83=93=E3=82=B9?= <noreply@example.com>
            Subject: Delivery Status Notification
            To: user@example.com
            MIME-Version: 1.0
            Content-Type: Multipart/Report; report-type=delivery-status; boundary="====dsn-boundary===="

            --====dsn-boundary====
            Content-Type: text/plain; charset=utf-8
            Content-Transfer-Encoding: 8bit

            550 Invalid recipient: <recipient@example.com>
            --====dsn-boundary====
            Content-Type: Message/Delivery-Status

            Final-Recipient: rfc822; recipient@example.com
            Action: Failed
            Status: 5.1.1 (bad destination mailbox address)
            --====dsn-boundary====
            Content-Type: Text/RFC822-headers

            Date: Fri, 20 Nov 2026 12:00:00 +0900 (JST)
            From: user@example.com
            To: recipient@example.com
            Subject: =?UTF-8?B?44OG44K544OI6YCB5L+h44Oh44O844Or?=
            MIME-Version: 1.0
            --====dsn-boundary====--
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.UTF_8)))
        val extracted = ImapMessageParser.extractBody(message)

        assertTrue(extracted.textBody.contains("550 Invalid recipient"))
        assertTrue(extracted.textBody.contains("--- 配信ステータス ---"))
        assertTrue(extracted.textBody.contains("Status: 5.1.1"))
        assertTrue(extracted.textBody.contains("--- 元のメール情報 ---"))
        assertTrue(extracted.textBody.contains("To: recipient@example.com"))
        assertTrue(extracted.textBody.contains("Subject: テスト送信メール"))
    }

    @Test
    fun `マルチバイト文字の境界で分割されたSubjectが文字化けせずデコードされる`() {
        val rawEml = """
            From: noreply@example.com
            Subject: =?utf-8?B?44CQ77ygZXhhbXBsZeOAkTnmnIjluqbjgZToq4vmsYLpoY3n?=
             =?utf-8?B?orrlrprjga7jgYrnn6XjgonjgZs=?=
            To: user@example.com
            MIME-Version: 1.0
            Content-Type: text/plain; charset=utf-8

            body
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.UTF_8)))
        val decoded = ImapMessageParser.decodeHeader(ImapMessageParser.getSubjectSafe(message))

        assertEquals("【＠example】9月度ご請求額確定のお知らせ", decoded)
    }

    @Test
    fun `iso-2022-jp宣言で実体がShift_JIS(CP932)の本文が文字化けせずデコードされる`() {
        val rawEml = """
            From: info@example.com
            Subject: Test
            MIME-Version: 1.0
            Content-Type: text/plain; charset=iso-2022-jp
            Content-Transfer-Encoding: quoted-printable

            =82=A2=82=C2=82=E0=81=97example=82=F0=82=B2=97=98=97p=82=A2=82=BD=82=BE=82=AB
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.US_ASCII)))
        val extracted = ImapMessageParser.extractBody(message)

        assertTrue(extracted.textBody.contains("いつも＠exampleをご利用いただき"), "actual=${extracted.textBody}")
    }

    @Test
    fun `ESCが欠落したiso-2022-jp本文が復元されて文字化けせずデコードされる`() {
        val rawEml = """
            From: sender@example.com
            Subject: Test
            MIME-Version: 1.0
            Content-Type: text/plain; charset="iso-2022-jp"
            Content-Transfer-Encoding: 7bit

            ${'$'}B%5%s%W%k>&;v-j!!;3EDMM(J
            ${'$'}B!!<L!K4X78<T3F0L(J
        """.trimIndent()

        val session = Session.getInstance(Properties())
        val message = MimeMessage(session, ByteArrayInputStream(rawEml.toByteArray(StandardCharsets.US_ASCII)))
        val extracted = ImapMessageParser.extractBody(message)

        assertTrue(extracted.textBody.contains("サンプル商事㈱　山田様"), "actual=${extracted.textBody}")
        assertTrue(extracted.textBody.contains("　写）関係者各位"), "actual=${extracted.textBody}")
    }

    @Test
    fun `認証結果はメールを取得した接続先サーバーを基準に判定する`() {
        val props = ImapProperties().apply {
            servers = listOf(
                ImapProperties.ServerConfig("a", "imap.a-corp.test"),
                ImapProperties.ServerConfig("b", "imap.b-corp.test")
            )
        }
        val session = Session.getInstance(Properties())
        val store = object : Store(session, URLName("imaps", null, -1, null, null, null)) {
            override fun protocolConnect(host: String?, port: Int, user: String?, password: String?) = true
            override fun getDefaultFolder(): Folder = throw UnsupportedOperationException()
            override fun getFolder(name: String?): Folder = throw UnsupportedOperationException()
            override fun getFolder(url: URLName?): Folder = throw UnsupportedOperationException()
        }
        store.connect("imap.b-corp.test", 993, "user", "pass")
        val inbox = mock(Folder::class.java).also { `when`(it.store).thenReturn(store) }

        fun authStatus(authServId: String, source: Folder? = inbox): String? {
            val message = object : MimeMessage(session) {
                override fun getFolder(): Folder? = source
            }
            message.setHeader("Authentication-Results", "$authServId; dmarc=pass header.from=bank.test")
            message.setText("body")
            return ImapMessageParser.toCachedHeaderDto(message, 1L, DomainAuthService(props)).authResult?.overallStatus
        }

        assertEquals("PASS", authStatus("mx.b-corp.test"))
        assertEquals(null, authStatus("mx.a-corp.test"))
        assertEquals(null, authStatus("mx.a-corp.test", source = null))
    }
}
