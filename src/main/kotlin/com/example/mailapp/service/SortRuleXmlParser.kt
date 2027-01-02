package com.example.mailapp.service

import com.example.mailapp.dto.SortRuleDto
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.InputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * [SortRuleXmlExporter] が書き出した振り分け設定の XML を読む。値の検証は [SortRuleManagementService] が行う。
 */
object SortRuleXmlParser {

    const val ROOT_TAG = "sort-rules"
    const val RULE_TAG = "rule"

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
        if (root?.tagName != ROOT_TAG) {
            throw IllegalArgumentException("この画面から書き出した振り分け設定のXMLではありません")
        }

        val children = root.childNodes
        return (0 until children.length).map { children.item(it) }
            .filter { it.nodeType == Node.ELEMENT_NODE }
            .map { parseRule(it as Element) }
    }

    private fun parseRule(elem: Element): SortRuleDto {
        if (elem.tagName != RULE_TAG) {
            throw IllegalArgumentException("サポート対象外の要素 <${elem.tagName}> が含まれています")
        }
        return SortRuleDto(value = elem.getAttribute("value"), targetFolder = elem.getAttribute("folder"))
    }
}
