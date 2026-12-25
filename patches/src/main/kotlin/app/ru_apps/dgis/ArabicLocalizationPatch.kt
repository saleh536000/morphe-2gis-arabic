package app.ru_apps.dgis

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Element

private object BundledArabicStrings

@Suppress("unused")
val arabicLocalizationPatch = resourcePatch(
    name = "Arabic localization",
    description = "Replaces default strings and adds Arabic localization to 2GIS.",
    default = true,
) {
    compatibleWith("ru.dublgis.dgismobile")

    execute {
        val res = get("res")
        if (!res.isDirectory) throw PatchException("No decoded res directory to patch.")

        val stream = BundledArabicStrings::class.java.getResourceAsStream("/dgis/values-ar/strings.xml")
            ?: throw PatchException("Bundled Arabic strings.xml not found.")

        val dbf = DocumentBuilderFactory.newInstance()
        val arDoc = dbf.newDocumentBuilder().parse(stream)
        val arMap = mutableMapOf<String, String>()
        val arNodes = arDoc.getElementsByTagName("string")
        for (i in 0 until arNodes.length) {
            val el = arNodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotEmpty() && el.textContent != null) {
                arMap[name] = el.textContent
            }
        }

        // 1. Copy values-ar/strings.xml
        val valuesArDir = File(res, "values-ar").apply { mkdirs() }
        BundledArabicStrings::class.java.getResourceAsStream("/dgis/values-ar/strings.xml")!!.use { inp ->
            File(valuesArDir, "strings.xml").outputStream().use { out -> inp.copyTo(out) }
        }

        // 2. Replace matching strings directly in default values/strings.xml
        val defaultStrings = File(res, "values/strings.xml")
        if (defaultStrings.exists()) {
            val defDoc = dbf.newDocumentBuilder().parse(defaultStrings)
            val defNodes = defDoc.getElementsByTagName("string")
            var replaced = 0
            for (i in 0 until defNodes.length) {
                val el = defNodes.item(i) as? Element ?: continue
                val name = el.getAttribute("name")
                val arText = arMap[name]
                if (arText != null) {
                    el.textContent = arText
                    replaced++
                }
            }
            println("[INFO] Replaced $replaced strings in values/strings.xml")
            val transformer = TransformerFactory.newInstance().newTransformer()
            transformer.transform(DOMSource(defDoc), StreamResult(defaultStrings))
        }
    }
}
