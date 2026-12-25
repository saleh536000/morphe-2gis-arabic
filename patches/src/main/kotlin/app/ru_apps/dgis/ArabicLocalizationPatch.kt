package app.ru_apps.dgis

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Element

private object BundledArabicResources

@Suppress("unused")
val arabicLocalizationPatch = resourcePatch(
    name = "Arabic localization",
    description = "Full Arabic localization for 2GIS engine (Qt QM + embedded resources + Android strings).",
    default = true,
) {
    compatibleWith("ru.dublgis.dgismobile")

    execute {
        val res = get("res")
        if (!res.isDirectory) throw PatchException("No decoded res directory to patch.")
        val rootDir = res.parentFile

        // 1. Patch Android strings.xml
        val xmlStream = BundledArabicResources::class.java.getResourceAsStream("/dgis/values-ar/strings.xml")
            ?: throw PatchException("Bundled Arabic strings.xml not found.")

        val dbf = DocumentBuilderFactory.newInstance()
        val arDoc = dbf.newDocumentBuilder().parse(xmlStream)
        val arMap = mutableMapOf<String, String>()
        val arNodes = arDoc.getElementsByTagName("string")
        for (i in 0 until arNodes.length) {
            val el = arNodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotEmpty() && el.textContent != null) arMap[name] = el.textContent
        }

        val valuesArDir = File(res, "values-ar").apply { mkdirs() }
        BundledArabicResources::class.java.getResourceAsStream("/dgis/values-ar/strings.xml")!!.use { inp ->
            File(valuesArDir, "strings.xml").outputStream().use { out -> inp.copyTo(out) }
        }

        val defaultStrings = File(res, "values/strings.xml")
        if (defaultStrings.exists()) {
            val defDoc = dbf.newDocumentBuilder().parse(defaultStrings)
            val defNodes = defDoc.getElementsByTagName("string")
            for (i in 0 until defNodes.length) {
                val el = defNodes.item(i) as? Element ?: continue
                val arText = arMap[el.getAttribute("name")]
                if (arText != null) el.textContent = arText
            }
            TransformerFactory.newInstance().newTransformer()
                .transform(DOMSource(defDoc), StreamResult(defaultStrings))
        }

        // 2. Patch libv4android.so (Qt QM dictionary + embedded resources/en -> resources/ar)
        val arQmBytes = BundledArabicResources::class.java.getResourceAsStream("/dgis/ar.qm")?.readBytes()
            ?: throw PatchException("Bundled ar.qm not found.")

        val soFiles = rootDir.walkTopDown().filter { it.isFile && it.name == "libv4android.so" }.toList()
        if (soFiles.isEmpty()) throw PatchException("libv4android.so not found in decoded APK.")

        val qmMagic = byteArrayOf(
            0x3c, 0xb8.toByte(), 0x64, 0x18, 0xca.toByte(), 0xef.toByte(), 0x9c.toByte(), 0x95.toByte(),
            0xcd.toByte(), 0x21, 0x1c, 0xbf.toByte(), 0x60, 0xa1.toByte(), 0xbd.toByte(), 0xdd.toByte()
        )

        for (soFile in soFiles) {
            val bytes = soFile.readBytes()
            var patchedEngine = false

            // A) Inject ar.qm at first QM magic occurrence
            val qmIdx = indexOf(bytes, qmMagic, 0)
            if (qmIdx != -1 && qmIdx + arQmBytes.size <= bytes.size) {
                System.arraycopy(arQmBytes, 0, bytes, qmIdx, arQmBytes.size)
                patchedEngine = true
                println("[INFO] Injected Arabic QM dictionary (5,308 strings) at offset $qmIdx")
            }

            // B) Swap embedded ZIP resources/en/* with resources/ar/*
            val zipEntries = scanEmbeddedZipEntries(bytes)
            val targets = listOf("routing/strings.json", "common_strings.json", "share_url.json")
            var swappedFiles = 0
            for (rel in targets) {
                val arEntry = zipEntries["resources/ar/$rel"] ?: continue
                val enEntry = zipEntries["resources/en/$rel"] ?: continue
                if (arEntry.size <= enEntry.size && arEntry.compMethod == 0 && enEntry.compMethod == 0) {
                    val arContent = bytes.copyOfRange(arEntry.dataOffset, arEntry.dataOffset + arEntry.size)
                    val padded = ByteArray(enEntry.size) { ' '.code.toByte() }
                    System.arraycopy(arContent, 0, padded, 0, arContent.size)
                    System.arraycopy(padded, 0, bytes, enEntry.dataOffset, padded.size)

                    val crc = CRC32().apply { update(padded) }.value.toInt()
                    ByteBuffer.wrap(bytes, enEntry.headerOffset + 14, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
                    swappedFiles++
                }
            }
            println("[INFO] Replaced $swappedFiles embedded JSON resource bundles with official Arabic versions")

            if (patchedEngine || swappedFiles > 0) {
                soFile.writeBytes(bytes)
            }
        }
    }
}

private data class ZipEntryInfo(
    val headerOffset: Int,
    val compMethod: Int,
    val size: Int,
    val dataOffset: Int,
)

private fun scanEmbeddedZipEntries(data: ByteArray): Map<String, ZipEntryInfo> {
    val map = mutableMapOf<String, ZipEntryInfo>()
    val sig = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
    var pos = 0
    while (true) {
        val idx = indexOf(data, sig, pos)
        if (idx == -1 || idx + 30 > data.size) break
        pos = idx + 4
        val buf = ByteBuffer.wrap(data, idx, 30).order(ByteOrder.LITTLE_ENDIAN)
        val method = buf.getShort(8).toInt() and 0xffff
        val compSize = buf.getInt(18)
        val uncompSize = buf.getInt(22)
        val fnLen = buf.getShort(26).toInt() and 0xffff
        val extraLen = buf.getShort(28).toInt() and 0xffff
        if (compSize > 0 && compSize == uncompSize && idx + 30 + fnLen + extraLen + compSize <= data.size) {
            val name = String(data, idx + 30, fnLen, Charsets.UTF_8)
            if (name.startsWith("resources/ar/") || name.startsWith("resources/en/")) {
                map[name] = ZipEntryInfo(idx, method, compSize, idx + 30 + fnLen + extraLen)
            }
        }
    }
    return map
}

private fun indexOf(haystack: ByteArray, needle: ByteArray, start: Int): Int {
    outer@ for (i in start..(haystack.size - needle.size)) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}
