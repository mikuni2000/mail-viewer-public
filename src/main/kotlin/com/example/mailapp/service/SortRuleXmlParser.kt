package com.example.mailapp.service

import com.example.mailapp.dto.MAX_SORT_RULES
import com.example.mailapp.dto.SortRuleConditionDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.normalizeSortRuleDomain
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.InputStream
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 他サービスからエクスポートされた振り分けルール XML（<wmsieve> 形式）のパーサー。
 * UTF-8 / EUC-JP / Shift_JIS 等の XML 宣言エンコーディングを自動判別するため InputStream のまま解析します。
 */
object SortRuleXmlParser {

    fun parse(inputStream: InputStream): List<SortRuleDto> {
        val doc = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                isXIncludeAware = false
                isExpandEntityReferences = false
                isNamespaceAware = false
            }
            val builder = factory.newDocumentBuilder()
            // XML エラーの標準エラー出力への雑多な出力を抑制
            builder.setErrorHandler(null)
            builder.parse(InputSource(inputStream))
        } catch (e: Exception) {
            throw IllegalArgumentException("XMLファイルの解析に失敗しました: ${e.message ?: "構文が不正です"}", e)
        }

        val root = doc.documentElement
            ?: throw IllegalArgumentException("XMLのルート要素が見つかりません")

        val filterElement = when (root.tagName) {
            "wmsieve" -> findDirectChildElement(root, "filter")
                ?: throw IllegalArgumentException("<wmsieve> 内に <filter> 要素が見つかりません")
            "filter" -> root
            else -> throw IllegalArgumentException("サポート対象外のXMLルート要素です: <${root.tagName}>")
        }

        val rules = mutableListOf<SortRuleDto>()
        val filterChildren = filterElement.childNodes
        for (i in 0 until filterChildren.length) {
            val node = filterChildren.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val elem = node as Element
            if (elem.tagName != "condition") {
                throw IllegalArgumentException("<filter> 内にサポート対象外の要素 <${elem.tagName}> が含まれています")
            }

            if (rules.size >= MAX_SORT_RULES) {
                throw IllegalArgumentException("ルールは最大${MAX_SORT_RULES}件までです（ファイル内に${MAX_SORT_RULES}件を超えるルールが含まれています）")
            }

            rules.add(parseConditionElement(elem, rules.size + 1))
        }

        return rules
    }

    private fun parseConditionElement(conditionElem: Element, ruleIndex: Int): SortRuleDto {
        val targetFolder = conditionElem.getAttribute("do").trim()
        val activeRaw = conditionElem.getAttribute("active").trim()
        val enabled = when {
            activeRaw.isEmpty() || activeRaw.equals("true", ignoreCase = true) -> true
            activeRaw.equals("false", ignoreCase = true) -> false
            else -> throw IllegalArgumentException(
                "${ruleIndex}件目のルールに不正な有効/無効指定（active=\"$activeRaw\"）が含まれています"
            )
        }
        if (enabled && targetFolder.isEmpty()) {
            throw IllegalArgumentException("${ruleIndex}件目のルールに振り分け先フォルダー（do属性）が指定されていません")
        }

        val conditions = mutableListOf<SortRuleConditionDto>()
        val seenFields = mutableSetOf<SortRuleField>()
        val seenKeys = mutableSetOf<String>()
        val children = conditionElem.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val termElem = node as Element
            if (termElem.tagName != "term") {
                throw IllegalArgumentException("${ruleIndex}件目のルールにサポート対象外の要素 <${termElem.tagName}> が含まれています")
            }

            val cond = parseTermElement(termElem, ruleIndex)
            if (!seenFields.add(cond.field)) {
                throw IllegalArgumentException(
                    "${ruleIndex}件目のルール内で同じ条件項目（${fieldLabel(cond.field)}）が重複しています"
                )
            }
            if (!seenKeys.add(cond.field.exclusivityKey())) {
                throw IllegalArgumentException(
                    "${ruleIndex}件目のルール内で「差出人ドメイン」と「差出人」を同時に指定することはできません"
                )
            }
            conditions.add(cond)
        }

        if (conditions.isEmpty()) {
            throw IllegalArgumentException("${ruleIndex}件目のルールに条件（<term>）が含まれていません")
        }

        return SortRuleDto(
            id = UUID.randomUUID().toString(),
            conditions = conditions,
            targetFolder = targetFolder,
            enabled = enabled
        )
    }

    private fun parseTermElement(termElem: Element, ruleIndex: Int): SortRuleConditionDto {
        val border = termElem.getAttribute("border").trim().lowercase()
        val isDomainBorder = when (border) {
            "include" -> false
            "domain" -> true
            else -> throw IllegalArgumentException(
                "${ruleIndex}件目のルールにサポート対象外の一致条件（border=\"$border\"）が含まれています。部分一致（include）またはドメイン一致（domain）のみ対応しています"
            )
        }

        val targetRaw = termElem.getAttribute("target").trim().lowercase()
        val field = if (isDomainBorder) {
            if (targetRaw != "from") {
                throw IllegalArgumentException(
                    "${ruleIndex}件目のルールで border=\"domain\" は target=\"from\" のみ指定できます（target=\"$targetRaw\"）"
                )
            }
            SortRuleField.FROM_DOMAIN
        } else {
            when (targetRaw) {
                "from" -> SortRuleField.FROM
                "tocc" -> SortRuleField.TO_OR_CC
                "subject" -> SortRuleField.SUBJECT
                else -> throw IllegalArgumentException(
                    "${ruleIndex}件目のルールにサポート対象外の条件項目（target=\"$targetRaw\"）が含まれています"
                )
            }
        }

        val casematchRaw = termElem.getAttribute("casematch").trim().lowercase()
        val parsedCaseSensitive = when (casematchRaw) {
            "true" -> true
            "false" -> false
            else -> throw IllegalArgumentException(
                "${ruleIndex}件目のルールに不正な大文字・小文字区別指定（casematch=\"$casematchRaw\"）が含まれています"
            )
        }

        val rawValue = termElem.textContent ?: ""
        val value = if (field == SortRuleField.FROM_DOMAIN) {
            normalizeSortRuleDomain(rawValue)
        } else {
            rawValue
        }
        if (value.isBlank()) {
            throw IllegalArgumentException(
                "${ruleIndex}件目のルールの条件（${fieldLabel(field)}）に検索文字列が指定されていません"
            )
        }

        return SortRuleConditionDto(
            field = field,
            value = value,
            caseSensitive = if (field == SortRuleField.FROM_DOMAIN) false else parsedCaseSensitive
        )
    }

    private fun findDirectChildElement(parent: Element, tagName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName == tagName) {
                return node
            }
        }
        return null
    }

    fun fieldLabel(field: SortRuleField): String = when (field) {
        SortRuleField.FROM_DOMAIN -> "差出人ドメイン"
        SortRuleField.FROM -> "差出人"
        SortRuleField.TO_OR_CC -> "宛先またはCc"
        SortRuleField.SUBJECT -> "題名"
    }
}
