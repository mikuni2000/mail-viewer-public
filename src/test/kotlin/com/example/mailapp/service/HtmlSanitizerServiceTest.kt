package com.example.mailapp.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

internal class HtmlSanitizerServiceTest {

    private lateinit var sanitizer: HtmlSanitizerService

    @BeforeEach
    fun setUp() {
        sanitizer = HtmlSanitizerService()
    }

    @Test
    fun testSanitizePreservesHrefAndStripsTarget() {
        val html = "<p>Hello <a href=\"https://example.com/test\" target=\"_self\">link</a></p>"
        val sanitized = sanitizer.sanitizeAndRewriteLinks(html)
        assertTrue(sanitized.contains("href=\"https://example.com/test\""))
        assertFalse(sanitized.contains("target="))
        assertFalse(sanitized.contains("/link-confirm/"))
    }

    @Test
    fun testStyleTagBreakoutAndCssInjectionBlocked() {
        val maliciousHtml = "<html><head><style>body { color: black; }</style><style>a { background: url(java/**/script:alert(1)); }</style></head><body><p>Safe</p></body></html>"
        val sanitized = sanitizer.sanitizeAndRewriteLinks(maliciousHtml)
        assertTrue(sanitized.contains("body { color: black; }"))
        assertFalse(sanitized.lowercase().contains("javascript"))
        assertFalse(sanitized.lowercase().contains("alert(1)"))
    }

    @Test
    fun testInlineImageCidReplacement() {
        val fakeDataUri = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        val inlineImages = mapOf("image001.png@01D12345.6789ABCD" to fakeDataUri)

        // 1. img src with cid
        val html1 = "<p><img src=\"cid:image001.png@01D12345.6789ABCD\" alt=\"Logo\"></p>"
        val result1 = sanitizer.sanitizeAndRewriteLinks(html1, inlineImages)
        assertTrue(result1.contains("src=\"$fakeDataUri\""), "Should replace cid: with Data URI")
        assertFalse(result1.contains("cid:image001.png"), "Should not contain raw cid reference")

        // 2. cid with angle brackets in CID map or html
        val html2 = "<p><img src=\"cid:<image001.png@01D12345.6789ABCD>\" alt=\"Logo\"></p>"
        val result2 = sanitizer.sanitizeAndRewriteLinks(html2, inlineImages)
        assertTrue(result2.contains("src=\"$fakeDataUri\""), "Should match cid even if wrapped in angle brackets in HTML")

        // 3. table / td background attribute with cid
        val html3 = "<table><tr><td background=\"cid:image001.png@01D12345.6789ABCD\">Content</td></tr></table>"
        val result3 = sanitizer.sanitizeAndRewriteLinks(html3, inlineImages)
        assertTrue(result3.contains("background=\"$fakeDataUri\""), "Should replace cid: in background attribute")

        // 4. style url('cid:...')
        val html4 = "<div style=\"background-image: url('cid:image001.png@01D12345.6789ABCD'); color: red;\">Text</div>"
        val result4 = sanitizer.sanitizeAndRewriteLinks(html4, inlineImages)
        assertTrue(result4.contains(fakeDataUri), "Should replace cid: inside style url()")
    }

    @Test
    fun testUnmatchedCidIsPreservedOrHandledGracefully() {
        val html = "<p><img src=\"cid:unknown-image-id\" alt=\"Missing\"></p>"
        val result = sanitizer.sanitizeAndRewriteLinks(html, emptyMap())
        assertTrue(result.contains("cid:unknown-image-id") || result.contains("img"), "Should handle missing cid gracefully")
    }

    @Test
    fun testLinkifiesBareUrlsWithoutDoubleWrappingExistingAnchors() {
        val html = """
            <div>
              <p>詳細はこちら: https://example.com/path?a=1&b=2。</p>
              <p>既存リンク: <a href="https://existing.example.org">https://existing.example.org</a></p>
            </div>
        """.trimIndent()
        val result = sanitizer.sanitizeAndRewriteLinks(html)

        assertTrue(
            result.contains("<a href=\"https://example.com/path?a=1&amp;b=2\">https://example.com/path?a=1&amp;b=2</a>。"),
            "Bare URL should be wrapped in <a> tag excluding trailing punctuation: $result"
        )
        assertTrue(
            result.contains("<a href=\"https://existing.example.org\">https://existing.example.org</a>"),
            "Existing <a> tag should not be double-wrapped: $result"
        )
        assertFalse(
            result.contains("<a href=\"https://existing.example.org\"><a "),
            "Existing <a> tag must not contain nested <a>: $result"
        )
    }

    @Test
    fun testStripsDarkModeMediaQueriesFromStyleTag() {
        val html = """
            <html>
              <head>
                <style>
                  .title { color: #141414; }
                  @media (prefers-color-scheme: dark) {
                    body, h1 { color: #FFFFFF !important; }
                    .btn { background-color: #000000; }
                  }
                  @media screen and (max-width: 600px) {
                    .title { font-size: 16px; }
                  }
                </style>
              </head>
              <body><h1 class="title">Hello</h1></body>
            </html>
        """.trimIndent()

        val result = sanitizer.sanitizeAndRewriteLinks(html)
        assertFalse(result.contains("prefers-color-scheme"), "Dark mode media query should be stripped: $result")
        assertFalse(result.contains("#FFFFFF !important"), "Dark mode white text override should be stripped: $result")
        assertTrue(result.contains(".title { color: #141414; }"), "Normal CSS should be preserved: $result")
        assertTrue(result.contains("@media screen and (max-width: 600px)"), "Responsive media query should be preserved: $result")
    }

    @Test
    fun testPreservesAlignAttributeOnBlockElements() {
        val html = """
            <html>
              <body>
                <div align="center">
                  <table style="width: 100%; max-width: 600px;"><tr><td>Centered</td></tr></table>
                </div>
                <p align="center">Centered paragraph</p>
              </body>
            </html>
        """.trimIndent()

        val result = sanitizer.sanitizeAndRewriteLinks(html)
        assertTrue(result.contains("""<div align="center">"""), "div align=center should be preserved: $result")
        assertTrue(result.contains("""<p align="center">"""), "p align=center should be preserved: $result")
    }

    @Test
    fun testLinkifiesBareEmailAddressesInHtmlBody() {
        val html = """
            <html>
              <body>
                <p>お問い合わせは support@example.co.jp まで。既存リンク: <a href="mailto:info@example.co.jp">info</a></p>
                <p>URL: https://example.com/@user</p>
              </body>
            </html>
        """.trimIndent()

        val result = sanitizer.sanitizeAndRewriteLinks(html)
        assertTrue(
            result.contains("""<a href="mailto:support@example.co.jp">support@example.co.jp</a>"""),
            "Bare email should become mailto link: $result"
        )
        assertTrue(
            result.contains("""<a href="mailto:info@example.co.jp">info</a>"""),
            "Existing mailto link should remain intact: $result"
        )
        assertTrue(
            result.contains("""<a href="https://example.com/@user">https://example.com/@user</a>"""),
            "URL containing @ should be linkified as URL, not email: $result"
        )
    }
}
