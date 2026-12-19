package com.example.mailapp.service

import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleField
import com.example.mailapp.dto.normalizeSortRuleDomain
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * 振り分けルール一覧を <wmsieve> 形式の XML（UTF-8）へエクスポートするシリアライザ。
 * SortRuleXmlParser でそのまま再インポート可能な形式で出力します。
 */
object SortRuleXmlExporter {

    fun export(rules: List<SortRuleDto>): ByteArray {
        val docFactory = DocumentBuilderFactory.newInstance()
        val docBuilder = docFactory.newDocumentBuilder()
        val doc = docBuilder.newDocument().apply {
            xmlStandalone = true
        }

        val root = doc.createElement("wmsieve")
        doc.appendChild(root)

        val filterElem = doc.createElement("filter")
        filterElem.setAttribute("active", "true")
        root.appendChild(filterElem)

        for (rule in rules) {
            val conditionElem = doc.createElement("condition")
            conditionElem.setAttribute("active", rule.enabled.toString())
            conditionElem.setAttribute("do", rule.targetFolder)

            for (cond in rule.conditions) {
                val termElem = doc.createElement("term")
                if (cond.field == SortRuleField.FROM_DOMAIN) {
                    termElem.setAttribute("border", "domain")
                    termElem.setAttribute("casematch", "false")
                    termElem.setAttribute("target", "from")
                    termElem.textContent = normalizeSortRuleDomain(cond.value)
                } else {
                    termElem.setAttribute("border", "include")
                    termElem.setAttribute("casematch", cond.caseSensitive.toString())
                    termElem.setAttribute("target", toXmlTarget(cond.field))
                    termElem.textContent = cond.value
                }
                conditionElem.appendChild(termElem)
            }

            filterElem.appendChild(conditionElem)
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

    private fun toXmlTarget(field: SortRuleField): String = when (field) {
        SortRuleField.FROM_DOMAIN, SortRuleField.FROM -> "from"
        SortRuleField.TO_OR_CC -> "tocc"
        SortRuleField.SUBJECT -> "subject"
    }
}
