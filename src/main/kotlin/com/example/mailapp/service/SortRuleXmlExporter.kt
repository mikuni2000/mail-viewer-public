package com.example.mailapp.service

import com.example.mailapp.dto.SortRuleDto
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * 振り分け設定を XML（UTF-8）で書き出す。[SortRuleXmlParser] でそのまま読み込める。
 */
object SortRuleXmlExporter {

    fun export(rules: List<SortRuleDto>): ByteArray {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument().apply {
            xmlStandalone = true
        }
        val root = doc.createElement(SortRuleXmlParser.ROOT_TAG)
        doc.appendChild(root)

        for (rule in rules) {
            val elem = doc.createElement(SortRuleXmlParser.RULE_TAG)
            elem.setAttribute("value", rule.value)
            elem.setAttribute("folder", rule.targetFolder)
            root.appendChild(elem)
        }

        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name())
            setOutputProperty(OutputKeys.STANDALONE, "yes")
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }
}
