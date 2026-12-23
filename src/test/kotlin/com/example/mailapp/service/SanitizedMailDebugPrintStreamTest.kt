package com.example.mailapp.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets

internal class SanitizedMailDebugPrintStreamTest {

    @Test
    fun testSuppressesBodyLiteralWhilePreservingHeadersAndCommands() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs, true, false)

        debugPs.println("DEBUG IMAP: connecting to host imap.example.com, port 993")
        debugPs.println("* OK imap.example.com IMAP4rev1 service ready")
        debugPs.println("A0 CAPABILITY")
        debugPs.println("* CAPABILITY IMAP4rev1 SASL-IR")
        debugPs.println("A0 OK CAPABILITY completed")
        debugPs.println("A1 SELECT \"INBOX\"")
        debugPs.println("* FLAGS (\\Answered \\Flagged \\Deleted \\Seen \\Draft)")
        debugPs.println("* 100 EXISTS")
        debugPs.println("A1 OK [READ-WRITE] SELECT completed")

        // Envelope & Headers FETCH (should be preserved)
        debugPs.println("A2 FETCH 1023 (BODY.PEEK[HEADER.FIELDS (Subject From To)])")
        debugPs.println("* 1023 FETCH (BODY[HEADER.FIELDS (Subject From To)] {40}")
        debugPs.println("Subject: Important Notice")
        debugPs.println("From: sender@example.com")
        debugPs.println(")")
        debugPs.println("A2 OK FETCH completed")

        // Body FETCH (should be suppressed)
        debugPs.println("A3 FETCH 1023 (BODY.PEEK[1])")
        debugPs.println("* 1023 FETCH (BODY[1] {50}")
        debugPs.println("This is confidential secret body text line 1.")
        debugPs.println("This is confidential secret body text line 2.")
        debugPs.println(")")
        debugPs.println("A3 OK FETCH completed")

        // Subsequent command
        debugPs.println("A4 NOOP")
        debugPs.println("A4 OK NOOP completed")

        val result = baos.toString(StandardCharsets.UTF_8)

        // Verify protocol logs are present
        assertTrue(result.contains("DEBUG IMAP: connecting to host imap.example.com"))
        assertTrue(result.contains("A0 CAPABILITY"))
        assertTrue(result.contains("A1 SELECT \"INBOX\""))
        assertTrue(result.contains("* 100 EXISTS"))
        assertTrue(result.contains("A1 OK [READ-WRITE] SELECT completed"))

        // Verify header content is present
        assertTrue(result.contains("Subject: Important Notice"))
        assertTrue(result.contains("From: sender@example.com"))

        // Verify body announcement is logged with marker
        assertTrue(result.contains("* 1023 FETCH (BODY[1] {50} [本文省略: 50 bytes]"))

        // Verify actual body content is NOT present
        assertFalse(result.contains("This is confidential secret body text line 1."))
        assertFalse(result.contains("This is confidential secret body text line 2."))

        // Verify subsequent commands are logged
        assertTrue(result.contains("A3 OK FETCH completed"))
        assertTrue(result.contains("A4 NOOP"))
        assertTrue(result.contains("A4 OK NOOP completed"))
    }

    @Test
    fun testSuppressesFullBodyRfc822() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs, true, false)

        debugPs.println("* 50 FETCH (RFC822 {30}")
        debugPs.println("Secret raw RFC822 message body")
        debugPs.println(")")
        debugPs.println("A10 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)

        assertTrue(result.contains("* 50 FETCH (RFC822 {30} [本文省略: 30 bytes]"))
        assertFalse(result.contains("Secret raw RFC822 message body"))
        assertTrue(result.contains("A10 OK FETCH completed"))
    }

    @Test
    fun testPreservesRfc822Header() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs, true, false)

        debugPs.println("* 50 FETCH (RFC822.HEADER {25}")
        debugPs.println("Subject: Header Only Test")
        debugPs.println(")")
        debugPs.println("A11 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)

        assertTrue(result.contains("Subject: Header Only Test"))
        assertFalse(result.contains("[本文省略"))
        assertTrue(result.contains("A11 OK FETCH completed"))
    }

    @Test
    fun testDefaultSuppressesBothHeaderAndBody() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs)

        debugPs.println("* 7 FETCH (BODY[HEADER.FIELDS (Subject From)] {40}")
        debugPs.println("Subject: Secret Subject")
        debugPs.println("From: secret@example.com")
        debugPs.println(")")
        debugPs.println("A5 OK FETCH completed")
        debugPs.println("* 7 FETCH (BODY[1] {20}")
        debugPs.println("secret body content")
        debugPs.println(")")
        debugPs.println("A6 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertTrue(result.contains("[ヘッダー省略: 40 bytes]"))
        assertTrue(result.contains("[本文省略: 20 bytes]"))
        assertFalse(result.contains("Secret Subject"))
        assertFalse(result.contains("secret@example.com"))
        assertFalse(result.contains("secret body content"))
        assertTrue(result.contains("A5 OK FETCH completed"))
        assertTrue(result.contains("A6 OK FETCH completed"))
    }

    @Test
    fun testBodyLoggedWhenEnabledAndHeaderSuppressed() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs, false, true)

        debugPs.println("* 7 FETCH (BODY[HEADER] {30}")
        debugPs.println("Subject: Hidden Header Subject")
        debugPs.println(")")
        debugPs.println("A7 OK FETCH completed")
        debugPs.println("* 7 FETCH (BODY[1] {20}")
        debugPs.println("visible body content")
        debugPs.println(")")
        debugPs.println("A8 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertFalse(result.contains("Hidden Header Subject"))
        assertTrue(result.contains("[ヘッダー省略"))
        assertTrue(result.contains("visible body content"))
        assertFalse(result.contains("[本文省略"))
    }

    @Test
    fun testSuppressesHeaderEvenWithBodyStructureOnSameLine() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs)

        debugPs.println("* 12 FETCH (UID 999 BODYSTRUCTURE (\"text\" \"plain\" NIL NIL NIL \"7bit\" 10 1) BODY[HEADER.FIELDS (Subject From)] {35}")
        debugPs.println("Subject: List Fetch Header")
        debugPs.println(")")
        debugPs.println("A9 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertTrue(result.contains("[ヘッダー省略: 35 bytes]"))
        assertFalse(result.contains("Subject: List Fetch Header"))
        assertTrue(result.contains("A9 OK FETCH completed"))
    }

    @Test
    fun testSuppressesEnvelopeFetchWhenHeaderDisabled() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs)

        debugPs.println("* 1504 FETCH (ENVELOPE (\"Sat, 14 Nov 2026 12:00:00 +0900\" \"Secret Subject\" ((\"Sender\" NIL \"sender\" \"example.com\")) NIL NIL NIL NIL NIL NIL \"<id@example.com>\") UID 1504)")
        debugPs.println("A12 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertTrue(result.contains("* 1504 FETCH (ENVELOPE [ヘッダー省略])"))
        assertFalse(result.contains("Secret Subject"))
        assertFalse(result.contains("sender"))
        assertTrue(result.contains("A12 OK FETCH completed"))
    }

    @Test
    fun testSuppressesHeaderAfterEnvelopeLiteralContinuation() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs)

        debugPs.println("* 1573 FETCH (ENVELOPE (\"Tue, 3 Nov 2026 16:58:05 +0900\" {14}")
        debugPs.println("Secret Subject")
        debugPs.println(") BODY[HEADER.FIELDS (Return-Path Received)] {45}")
        debugPs.println("Return-Path: <bounce@example.com>")
        debugPs.println(")")
        debugPs.println("A13 OK FETCH completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertFalse(result.contains("Secret Subject"))
        assertFalse(result.contains("Return-Path: <bounce@example.com>"))
        assertTrue(result.contains("[ヘッダー省略:"))
        assertTrue(result.contains("A13 OK FETCH completed"))
    }

    @Test
    fun testRedactsXoauth2TokensInDebugLogs() {
        val baos = ByteArrayOutputStream()
        val rawPs = PrintStream(baos, true, StandardCharsets.UTF_8)
        val debugPs = SanitizedMailDebugPrintStream(rawPs)

        debugPs.println("A1 AUTHENTICATE XOAUTH2 dXNlcj10ZXN0QGV4YW1wbGUuY29tAWF1dGg9QmVhcmVyIHNlY3JldC10b2tlbgEB")
        debugPs.println("AUTH XOAUTH2 YW5vdGhlci1zZWNyZXQtdG9rZW4=")
        debugPs.println("A1 OK AUTHENTICATE completed")

        val result = baos.toString(StandardCharsets.UTF_8)
        assertFalse(result.contains("dXNlcj10ZXN0QGV4YW1wbGUuY29t"))
        assertFalse(result.contains("YW5vdGhlci1zZWNyZXQtdG9rZW4="))
        assertTrue(result.contains("A1 AUTHENTICATE XOAUTH2 [XOAUTH2 TOKEN REDACTED]"))
        assertTrue(result.contains("AUTH XOAUTH2 [XOAUTH2 TOKEN REDACTED]"))
        assertTrue(result.contains("A1 OK AUTHENTICATE completed"))
    }
}
