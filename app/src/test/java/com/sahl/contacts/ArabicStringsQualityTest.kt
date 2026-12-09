package com.sahl.contacts

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test

class ArabicStringsQualityTest {
    private fun strings(locale: String): Map<String, String> {
        val root = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .flatMap { sequenceOf(File(it, "src/main/res"), File(it, "app/src/main/res")) }
            .first { File(it, "values/strings.xml").isFile }
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val nodes = factory.newDocumentBuilder().parse(File(root, "$locale/strings.xml"))
            .getElementsByTagName("string")
        val result = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as org.w3c.dom.Element
            val key = node.getAttribute("name")
            check(key.isNotBlank() && key !in result) { "Duplicate or empty key: $key" }
            result[key] = node.textContent
        }
        return result
    }

    @Test
    fun parityAndArabicQuality() {
        val en = strings("values")
        val ar = strings("values-ar")
        check(en.keys == ar.keys) { "Missing Arabic: ${en.keys - ar.keys}; extra: ${ar.keys - en.keys}" }
        val placeholder = Regex("%(?:[0-9]+\\$)?[a-zA-Z%]")
        val forbidden = listOf("اعدادات", "اشعارات", "اضافة", "الغاء", "اغلاق", "انشاء", "ايقاف",
            "اظهار", "اخفاء", "اعادة", "ارسال", "اذن", "امس", "او", "اكثر", "اقل", "افضل",
            "اسبوع", "اخرى", "علي", "الي", "حتي", "متي", "قائمه", "نسخه", "مهمه", "عاده",
            "الاعدادات", "الاشعارات", "الاضافة", "الاغلاق", "الاسبوع")
        for ((key, value) in ar) {
            fun formats(s: String) = placeholder.findAll(s).map { it.value }.sorted().toList()
            check(formats(en.getValue(key)) == formats(value)) { "Format mismatch: $key" }
            check(value.isNotBlank()) { "Empty Arabic: $key" }
            val words = Regex("[\\p{IsArabic}]+").findAll(value).map { it.value }.toSet()
            check(forbidden.none { it in words }) { "Arabic spelling: $key" }
            if (Regex("[\\p{IsArabic}]").containsMatchIn(value)) {
                check(value.none { it == '?' || it == ',' || it == ';' }) { "Arabic punctuation: $key" }
            }
        }
        val canonical = mapOf("settings" to "الإعدادات", "theme" to "المظهر",
            "system" to "افتراضي النظام", "light" to "فاتح", "dark" to "داكن",
            "check_updates" to "التحقق من التحديثات", "backup" to "النسخ الاحتياطي",
            "restore" to "استعادة", "save" to "حفظ", "cancel" to "إلغاء",
            "delete" to "حذف", "union" to "اتحاد سهل")
        for ((key, value) in canonical) check(ar[key] == value) { "Sahl terminology: $key" }
    }
}
