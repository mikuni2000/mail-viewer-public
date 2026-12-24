package com.example.mailapp.service

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import org.springframework.stereotype.Service
import java.util.regex.Matcher
import java.util.regex.Pattern

@Service
class HtmlSanitizerService {

    // メール表示に適したリラックスしたホワイトリストをベースにカスタマイズ
    private val safelist: Safelist = Safelist.relaxed()
        // style, class, id 属性を全許可（メールのデザイン・レイアウト崩れを防ぐ）
        .addAttributes(":all", "style", "class", "id", "dir", "lang")
        // table関連属性 (bgcolor, background, style 等を追加して背景色崩れを防止)
        .addAttributes("table", "cellspacing", "cellpadding", "border", "align", "valign", "width", "height", "bgcolor", "background")
        .addAttributes("td", "colspan", "rowspan", "align", "valign", "width", "height", "bgcolor", "background", "nowrap")
        .addAttributes("th", "colspan", "rowspan", "align", "valign", "width", "height", "bgcolor", "background", "nowrap")
        .addAttributes("tr", "align", "valign", "bgcolor")
        .addAttributes("tbody", "align", "valign")
        .addAttributes("thead", "align", "valign")
        .addAttributes("tfoot", "align", "valign")
        .addAttributes("col", "width", "span", "align", "valign")
        .addAttributes("colgroup", "width", "span", "align", "valign")
        // font, center, hr, wbr, s タグ（レガシーHTMLメールのフォント色・中央寄せを保持）
        .addTags("font", "center", "hr", "wbr", "s")
        .addAttributes("font", "color", "face", "size")
        // div, p, h1〜h6 の align 属性（<div align="center"> 等の中央寄せを保持）
        .apply {
            listOf("div", "p", "h1", "h2", "h3", "h4", "h5", "h6").forEach { tag ->
                addAttributes(tag, "align")
            }
        }
        // img関連属性
        .addAttributes("img", "src", "alt", "title", "width", "height", "border", "align", "hspace", "vspace")
        // a関連属性（target 属性は許可せず、iframe 側の <base target="_blank"> を常に適用させる）
        .addAttributes("a", "href", "title")
        // 許可プロトコル (http, https, mailto, tel, cid (インライン画像用), data)
        .addProtocols("a", "href", "http", "https", "mailto", "tel")
        .addProtocols("img", "src", "http", "https", "cid", "data")
        .addProtocols("table", "background", "http", "https", "cid", "data")
        .addProtocols("td", "background", "http", "https", "cid", "data")
        .addProtocols("th", "background", "http", "https", "cid", "data")

    /**
     * 受信したHTMLメールを安全にサニタイズし、
     * インライン画像 (cid: / Content-ID) を Base64 Data URI に置換する
     */
    fun sanitizeAndRewriteLinks(rawHtml: String?, inlineImages: Map<String, String>? = null): String {
        if (rawHtml.isNullOrBlank()) {
            return ""
        }

        // 0. インライン画像 (cid:xxx) を Base64 Data URI に事前置換 (src="cid:...", background="cid:...", url('cid:...') 等)
        val processedHtml = replaceCidReferences(rawHtml, inlineImages)

        // 1. jsoup でパース
        val dirtyDoc = Jsoup.parse(processedHtml)

        // 2. 元の head 内にある <style> タグの CSS を抽出（安全なルールのみ許可）
        val headStyles = StringBuilder()
        for (style in dirtyDoc.head().select("style")) {
            val sanitizedCss = sanitizeCssBlock(style.data())
            if (sanitizedCss.isNotBlank()) {
                headStyles.append("<style>").append(sanitizedCss).append("</style>")
            }
        }

        // 3. 元の body タグの属性（style, bgcolor, text 等）を退避
        val dirtyBody = dirtyDoc.body()
        val bodyStyle = dirtyBody.attr("style")
        val bodyBgColor = dirtyBody.attr("bgcolor")
        val bodyText = dirtyBody.attr("text")

        // 4. ホワイトリストに基づいて悪意あるタグ（<script>等）やイベント（onclick等）を除去
        val cleaner = Cleaner(safelist)
        val cleanDoc = cleaner.clean(dirtyDoc)

        // 4.5. <a> タグ外のテキストノードに含まれる生 URL (http:// / https://) を <a> タグへ自動変換
        linkifyBareUrls(cleanDoc.body())

        // 5. ボディ内部のHTML文字列を取得
        cleanDoc.outputSettings().prettyPrint(false)
        val bodyHtml = cleanDoc.body().html()

        // 6. body に指定されていたスタイル・背景色をラッパー要素で復元
        val wrapperStyle = StringBuilder()
        if (bodyBgColor.isNotBlank()) {
            wrapperStyle.append("background-color: ").append(bodyBgColor).append("; ")
        }
        if (bodyText.isNotBlank()) {
            wrapperStyle.append("color: ").append(bodyText).append("; ")
        }
        if (bodyStyle.isNotBlank()) {
            wrapperStyle.append(bodyStyle).append("; ")
        }

        val result = StringBuilder()
        if (headStyles.isNotEmpty()) {
            result.append(headStyles)
        }

        if (wrapperStyle.isNotEmpty()) {
            result.append("<div class=\"email-body-wrapper\" style=\"")
                .append(wrapperStyle.toString().replace("\"", "&quot;"))
                .append("\">")
                .append(bodyHtml)
                .append("</div>")
        } else {
            result.append(bodyHtml)
        }

        return result.toString()
    }

    companion object {
        /**
         * <style> タグ内の CSS からタグ閉じ脱出や危険なスクリプト表現・外部インポートを無害化する
         */
        private fun sanitizeCssBlock(rawCss: String?): String {
            if (rawCss.isNullOrBlank()) {
                return ""
            }
            // 1. CSSコメント (/* ... */) および HTMLコメント (<!--, -->) を除去
            var cleaned = rawCss.replace(Regex("(?s)/\\*.*?\\*/"), "")
                .replace("<!--", "")
                .replace("-->", "")
            // 2. </style> 等のタグによる要素脱出を防止（すべての < と > を無害化またはタグ除去）
            cleaned = cleaned.replace(Regex("(?i)</?\\s*style[^>]*>"), "")
                .replace("<", "")
                .replace(">", "")

            // 3. バックスラッシュエスケープや空白を正規化した文字列で危険なキーワードを検査
            val normalized = cleaned.replace(Regex("\\\\[0-9a-fA-F]{1,6}\\s?"), "")
                .replace("\\", "")
                .replace(Regex("\\s+"), "")
                .lowercase()

            if (normalized.contains("javascript:") ||
                normalized.contains("vbscript:") ||
                normalized.contains("expression(") ||
                normalized.contains("@import") ||
                normalized.contains("behavior:") ||
                normalized.contains("-moz-binding")
            ) {
                return ""
            }

            // 4. HTML メールは常にライト表示するため、@media (prefers-color-scheme: dark) ブロックを除去
            return stripDarkModeMediaQueries(cleaned)
        }

        /**
         * prefers-color-scheme: dark を含む @media ブロックを波括弧のネストを考慮して除去する
         */
        private fun stripDarkModeMediaQueries(css: String): String {
            val mediaPattern = Regex("(?i)@media[^{]*prefers-color-scheme\\s*:\\s*dark[^{]*\\{")
            var current = css
            while (true) {
                val match = mediaPattern.find(current) ?: break
                val start = match.range.first
                var depth = 1
                var idx = match.range.last + 1
                while (idx < current.length && depth > 0) {
                    when (current[idx]) {
                        '{' -> depth++
                        '}' -> depth--
                    }
                    idx++
                }
                current = current.removeRange(start, idx)
            }
            return current
        }

        /**
         * 文字列中の cid: 参照をインライン画像マップの Data URI に置換する
         */
        private fun replaceCidReferences(html: String, inlineImages: Map<String, String>?): String {
            if (inlineImages.isNullOrEmpty()) {
                return html
            }

            // cid:xxxx パターン (山括弧付き <...>, または引用符/カッコ/空白/セミコロン等で区切られる文字列)
            val pattern = Pattern.compile("(?i)cid:(<[^>]+>|[^\"'\\s\\);>]+)")
            val matcher = pattern.matcher(html)
            val sb = StringBuilder()

            while (matcher.find()) {
                val rawCid = matcher.group(1)
                val dataUri = resolveCid(rawCid, inlineImages)
                if (dataUri != null) {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(dataUri))
                } else {
                    matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group(0)))
                }
            }
            matcher.appendTail(sb)
            return sb.toString()
        }

        private fun resolveCid(cidRef: String?, inlineImages: Map<String, String>?): String? {
            if (cidRef == null || inlineImages == null) return null
            var clean = cidRef.trim()
            if (clean.lowercase().startsWith("cid:")) {
                clean = clean.substring(4).trim()
            }
            if (clean.startsWith("<")) {
                clean = clean.substring(1).trim()
            }
            if (clean.endsWith(">")) {
                clean = clean.substring(0, clean.length - 1).trim()
            }

            // 1. 完全一致
            inlineImages[clean]?.let { return it }

            // 2. 山括弧付きキーで登録されている場合
            inlineImages["<$clean>"]?.let { return it }

            // 3. 大文字小文字を無視した一致
            for ((key, value) in inlineImages) {
                var k = key.trim()
                if (k.startsWith("<") && k.endsWith(">")) {
                    k = k.substring(1, k.length - 1).trim()
                }
                if (k.equals(clean, ignoreCase = true)) {
                    return value
                }
            }
            return null
        }

        private val BARE_LINK_PATTERN = Pattern.compile(
            "(https?://[^\\s\"'<>\\u3000]+)|([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})"
        )
        private val TRAILING_PUNCT_PATTERN = Pattern.compile("([.,!?:;。、）］」』]+)$")
        private val LINKIFY_SKIP_TAGS = setOf("a", "style", "script", "textarea", "title", "head")

        /**
         * サニタイズ済み DOM 内のテキストノードを走査し、<a> タグ外の生 URL に <a> タグを付与する。
         */
        private fun linkifyBareUrls(root: Element?) {
            if (root == null) return
            val nodes = root.childNodes().toList()
            for (child in nodes) {
                when (child) {
                    is Element -> {
                        if (child.tagName().lowercase() !in LINKIFY_SKIP_TAGS) {
                            linkifyBareUrls(child)
                        }
                    }
                    is TextNode -> {
                        replaceTextNodeWithLinks(child)
                    }
                }
            }
        }

        private fun replaceTextNodeWithLinks(textNode: TextNode) {
            val text = textNode.wholeText
            if (!text.contains("http://") && !text.contains("https://") && !text.contains("@")) {
                return
            }

            val matcher = BARE_LINK_PATTERN.matcher(text)
            if (!matcher.find()) {
                return
            }

            val replacements = ArrayList<Node>()
            var lastIndex = 0
            matcher.reset()
            while (matcher.find()) {
                val start = matcher.start()
                val rawUrl = matcher.group(1)
                val rawEmail = matcher.group(2)

                if (start > lastIndex) {
                    replacements.add(TextNode(text.substring(lastIndex, start)))
                }

                if (rawUrl != null) {
                    var url = rawUrl
                    var trailing = ""
                    val trailingMatcher = TRAILING_PUNCT_PATTERN.matcher(url)
                    if (trailingMatcher.find()) {
                        trailing = trailingMatcher.group(1)
                        url = url.substring(0, url.length - trailing.length)
                    }
                    if (url.isNotEmpty()) {
                        val anchor = Element("a")
                        anchor.attr("href", url)
                        anchor.text(url)
                        replacements.add(anchor)
                    }
                    if (trailing.isNotEmpty()) {
                        replacements.add(TextNode(trailing))
                    }
                } else if (rawEmail != null) {
                    var email = rawEmail
                    var trailing = ""
                    if (email.endsWith(".")) {
                        email = email.dropLast(1)
                        trailing = "."
                    }
                    if (email.isNotEmpty()) {
                        val anchor = Element("a")
                        anchor.attr("href", "mailto:$email")
                        anchor.text(email)
                        replacements.add(anchor)
                    }
                    if (trailing.isNotEmpty()) {
                        replacements.add(TextNode(trailing))
                    }
                }
                lastIndex = matcher.end()
            }

            if (lastIndex < text.length) {
                replacements.add(TextNode(text.substring(lastIndex)))
            }

            val parent = textNode.parent() as? Element ?: return
            val index = textNode.siblingIndex()
            textNode.remove()
            parent.insertChildren(index, replacements)
        }
    }
}
