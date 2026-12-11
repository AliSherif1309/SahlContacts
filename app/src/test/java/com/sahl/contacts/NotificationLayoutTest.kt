package com.sahl.contacts

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test
import org.w3c.dom.Element

class NotificationLayoutTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val allowedTags = setOf("LinearLayout", "TextView", "ImageView")

    private fun resDir(): File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .flatMap { sequenceOf(File(it, "src/main/res"), File(it, "app/src/main/res")) }
            .first { File(it, "values/strings.xml").isFile }

    private fun parseXml(file: File): Element {
        check(file.isFile) { "Missing XML file: ${file.path}" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        return factory.newDocumentBuilder().parse(file).documentElement
    }

    private fun collectElements(el: Element, out: MutableList<Element>) {
        out.add(el)
        val children = el.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element) collectElements(node, out)
        }
    }

    @Test
    fun notificationLayoutsUseOnlyRemoteViewsSafeTagsAndRtlTextAttributes() {
        val res = resDir()
        val layouts = listOf(
            "layout/sahl_notif_card_collapsed.xml" to setOf("@+id/sahl_notif_pill", "@+id/sahl_notif_meta", "@+id/sahl_notif_title"),
            "layout/sahl_notif_card_expanded.xml" to setOf("@+id/sahl_notif_pill", "@+id/sahl_notif_meta", "@+id/sahl_notif_title", "@+id/sahl_notif_message")
        )
        for ((relPath, requiredIds) in layouts) {
            val root = parseXml(File(res, relPath))
            val elements = mutableListOf<Element>()
            collectElements(root, elements)
            for (el in elements) {
                check(el.tagName in allowedTags) { "Disallowed RemoteViews tag <${el.tagName}> in $relPath" }
            }
            val ids = elements.mapNotNull { it.getAttributeNS(androidNs, "id").ifEmpty { null } }.toSet()
            for (req in requiredIds) {
                check(req in ids) { "Missing $req in $relPath" }
            }
            for (el in elements) {
                val id = el.getAttributeNS(androidNs, "id")
                if (id == "@+id/sahl_notif_title" || id == "@+id/sahl_notif_message") {
                    check(el.getAttributeNS(androidNs, "textAlignment") == "viewStart") {
                        "Expected textAlignment=viewStart on $id in $relPath"
                    }
                    check(el.getAttributeNS(androidNs, "textDirection") == "firstStrong") {
                        "Expected textDirection=firstStrong on $id in $relPath"
                    }
                }
            }
        }
    }

    @Test
    fun notificationDrawablesExistAndParseCleanly() {
        val res = resDir()
        for (name in listOf("bg_sahl_notif_card.xml", "bg_sahl_notif_pill_gold.xml", "bg_sahl_notif_inner_panel.xml")) {
            val root = parseXml(File(res, "drawable/$name"))
            check(root.tagName == "shape") { "Expected <shape> root in drawable/$name" }
        }
    }
}
