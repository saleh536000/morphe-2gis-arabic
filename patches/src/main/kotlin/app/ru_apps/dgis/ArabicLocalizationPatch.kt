package app.ru_apps.dgis

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import java.io.File

private object BundledArabicStrings

@Suppress("unused")
val arabicLocalizationPatch = resourcePatch(
    name = "Arabic localization",
    description = "Adds Arabic language strings to 2GIS.",
    default = true,
) {
    compatibleWith("ru.dublgis.dgismobile")

    execute {
        val res = get("res")
        if (!res.isDirectory) throw PatchException("No decoded res directory to patch.")

        val stream = BundledArabicStrings::class.java.getResourceAsStream("/dgis/values-ar/strings.xml")
            ?: throw PatchException("Bundled Arabic strings.xml not found.")

        val valuesArDir = File(res, "values-ar")
        if (!valuesArDir.exists()) valuesArDir.mkdirs()

        val targetFile = File(valuesArDir, "strings.xml")
        stream.use { input ->
            targetFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }
}
