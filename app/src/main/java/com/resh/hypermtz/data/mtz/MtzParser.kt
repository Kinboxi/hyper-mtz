package com.resh.hypermtz.data.mtz

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.FileInputStream
import java.io.StringReader
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class InvalidMtzException(message: String, cause: Throwable? = null) : Exception(message, cause)

object MtzParser {

    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val PREVIEW_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val FONT_EXTENSIONS = setOf("ttf", "otf")
    private val WALLPAPER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val METADATA_FILES = setOf("description.xml", "module_config.xml", "plugin_config.xml")

    /**
     * Strict Zip-Slip guard: rejects empty names, NUL bytes, backslashes,
     * absolute paths, Windows drive letters, and any ".." traversal segment.
     */
    fun validateEntryPath(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.indexOf('\u0000') >= 0) return false
        if (entryName.contains('\\')) return false
        if (entryName.startsWith("/")) return false
        if (entryName.length >= 2 && entryName[1] == ':') return false

        val normalized = entryName.trimEnd('/')
        if (normalized.isEmpty()) return false
        val segments = normalized.split('/')
        return segments.none { it == ".." || it.isEmpty() }
    }

    /**
     * Maps a validated ZIP entry name inside an .mtz archive to a ThemeComponent.
     * Returns null for directories, metadata XMLs, previews, or ignored entries.
     */
    fun classifyEntry(entryName: String): ThemeComponent? {
        if (entryName.endsWith("/")) return null
        if (!validateEntryPath(entryName)) return null

        val lower = entryName.lowercase(Locale.ROOT)
        if (lower in METADATA_FILES) return null
        if (lower.startsWith("preview/")) return null

        return when {
            lower == "icons" -> ThemeComponent.ICONS
            lower == "com.android.systemui" || lower == "miui.systemui.plugin" -> ThemeComponent.STATUSBAR
            lower == "lockscreen" || lower.startsWith("clock_") -> ThemeComponent.LOCKSCREEN
            lower.startsWith("fonts/") && hasExtension(lower, FONT_EXTENSIONS) -> ThemeComponent.FONTS
            lower == "miwallpaper" -> ThemeComponent.WALLPAPER
            lower.startsWith("wallpaper/") && hasExtension(lower, WALLPAPER_EXTENSIONS) -> ThemeComponent.WALLPAPER
            lower == "boots/bootanimation.zip" || lower == "bootanimation.zip" -> ThemeComponent.BOOT_ANIMATION
            lower == "aod" || lower == "com.miui.aod" -> ThemeComponent.AOD
            lower == "com.miui.home" || lower == "com.miui.fliphome" -> ThemeComponent.LAUNCHER
            lower == "framework-res" || lower == "framework-miui-res" -> ThemeComponent.SYSTEM_APPS
            !lower.contains('/') && (
                lower.startsWith("com.") ||
                    lower.startsWith("org.") ||
                    lower.startsWith("miui.")
                ) -> ThemeComponent.SYSTEM_APPS
            else -> null
        }
    }

    fun isPreviewEntry(entryName: String): Boolean {
        if (entryName.endsWith("/")) return false
        if (!validateEntryPath(entryName)) return false
        val lower = entryName.lowercase(Locale.ROOT)
        return lower.startsWith("preview/") && hasExtension(lower, PREVIEW_EXTENSIONS)
    }

    /**
     * Parses MIUI/HyperOS description.xml safely (XXE-disabled DOM parser).
     * Supports CDATA, top-level tags, and localized child tags inside <titles>/<authors>/<designers>/<descriptions>.
     */
    fun parseDescriptionXml(
        xml: String,
        preferredLanguage: String = Locale.getDefault().language,
    ): ThemeDescription {
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml.trimStart('\uFEFF'))))
            val root = doc.documentElement ?: return ThemeDescription()

            val title = directChildText(root, "title")
                ?: localizedFallback(root, "titles", "title", preferredLanguage)
            val author = directChildText(root, "author")
                ?: localizedFallback(root, "authors", "author", preferredLanguage)
            val designer = directChildText(root, "designer")
                ?: localizedFallback(root, "designers", "designer", preferredLanguage)
            val version = directChildText(root, "version")
            val uiVersion = directChildText(root, "uiVersion")?.trim()?.toIntOrNull()
            val description = directChildText(root, "description")
                ?: localizedFallback(root, "descriptions", "description", preferredLanguage)

            ThemeDescription(
                title = title?.trim()?.takeIf { it.isNotEmpty() },
                author = author?.trim()?.takeIf { it.isNotEmpty() },
                designer = designer?.trim()?.takeIf { it.isNotEmpty() },
                version = version?.trim()?.takeIf { it.isNotEmpty() },
                uiVersion = uiVersion,
                description = description?.trim()?.takeIf { it.isNotEmpty() },
            )
        } catch (_: Throwable) {
            ThemeDescription()
        }
    }

    fun hasZipMagic(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 4) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(4)
                val read = input.read(header)
                read == 4 && header.contentEquals(ZIP_MAGIC)
            }
        } catch (_: Throwable) {
            false
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun buildCompatibilityWarning(uiVersion: Int?): String? {
        return when {
            uiVersion == null -> "uiVersion is missing in description.xml — review components before applying."
            uiVersion < 15 -> "This theme targets an older MIUI/HyperOS version (uiVersion $uiVersion; HyperOS 3.0 uses uiVersion 17). Some SystemUI elements may differ."
            else -> null
        }
    }

    /**
     * Parses and validates an .mtz archive and lazily extracts preview images to previewCacheRoot/<sha256>/.
     * Never writes to /sdcard/MIUI/theme/.
     */
    fun parseMtzFile(
        file: File,
        previewCacheRoot: File,
        fallbackFileName: String = file.name,
    ): MtzThemeInfo {
        if (!file.exists() || !file.isFile) {
            throw InvalidMtzException("File not found: $fallbackFileName")
        }
        if (!hasZipMagic(file)) {
            throw InvalidMtzException("File “$fallbackFileName” is not a valid ZIP/MTZ archive.")
        }

        val sha256 = computeSha256(file)
        val previewDir = File(previewCacheRoot, sha256)
        val componentEntries = linkedMapOf<ThemeComponent, MutableList<String>>()
        val previewEntries = mutableListOf<String>()
        var desc = ThemeDescription()

        try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (!validateEntryPath(name)) {
                        throw InvalidMtzException("Unsafe path inside archive: $name")
                    }
                    if (entry.isDirectory) continue

                    when {
                        name.equals("description.xml", ignoreCase = true) -> {
                            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                                desc = parseDescriptionXml(reader.readText())
                            }
                        }
                        isPreviewEntry(name) -> previewEntries.add(name)
                        else -> {
                            val component = classifyEntry(name)
                            if (component != null) {
                                componentEntries.getOrPut(component) { mutableListOf() }.add(name)
                            }
                        }
                    }
                }

                if (componentEntries.isEmpty()) {
                    throw InvalidMtzException("No theme components found in “${file.name}”.")
                }

                val sortedPreviews = previewEntries.sortedWith(previewComparator)
                val extractedPreviews = extractPreviewsLazily(zip, sortedPreviews, previewDir)

                val fallbackTitle = fallbackFileName.substringBeforeLast('.').ifBlank { fallbackFileName }
                return MtzThemeInfo(
                    id = sha256.take(16),
                    filePath = file.absolutePath,
                    displayFileName = fallbackFileName,
                    title = desc.title ?: fallbackTitle,
                    author = desc.author ?: desc.designer ?: "Unknown author",
                    designer = desc.designer ?: desc.author ?: "",
                    version = desc.version ?: "—",
                    uiVersion = desc.uiVersion,
                    description = desc.description ?: "",
                    fileSizeBytes = file.length(),
                    sha256 = sha256,
                    availableComponents = componentEntries.keys.toSet(),
                    componentEntries = componentEntries.mapValues { it.value.sorted() },
                    previewPaths = extractedPreviews,
                    compatibilityWarning = buildCompatibilityWarning(desc.uiVersion),
                    lastModifiedMs = file.lastModified(),
                )
            }
        } catch (e: InvalidMtzException) {
            throw e
        } catch (t: Throwable) {
            throw InvalidMtzException("Failed to read “${file.name}”: ${t.message}", t)
        }
    }

    private fun extractPreviewsLazily(
        zip: ZipFile,
        previewEntries: List<String>,
        previewDir: File,
    ): List<String> {
        if (previewEntries.isEmpty()) return emptyList()
        if (!previewDir.exists()) previewDir.mkdirs()

        val canonicalBase = previewDir.canonicalFile.toPath()
        val result = mutableListOf<String>()

        for (entryName in previewEntries.take(16)) {
            val fileName = entryName.substringAfterLast('/')
            val outFile = File(previewDir, fileName).canonicalFile
            if (!outFile.toPath().startsWith(canonicalBase)) continue

            if (!outFile.exists() || outFile.length() == 0L) {
                val entry = zip.getEntry(entryName) ?: continue
                runCatching {
                    zip.getInputStream(entry).use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            if (outFile.exists() && outFile.length() > 0L) {
                result.add(outFile.absolutePath)
            }
        }
        return result
    }

    private val previewComparator = Comparator<String> { a, b ->
        fun rank(name: String): Int {
            val lower = name.lowercase(Locale.ROOT)
            return when {
                "lockscreen_0" in lower -> 0
                "launcher_0" in lower -> 1
                "statusbar_0" in lower -> 2
                "icons_" in lower -> 3
                "lockscreen" in lower -> 4
                "launcher" in lower -> 5
                "statusbar" in lower -> 6
                "aod" in lower -> 7
                else -> 8
            }
        }
        val r = rank(a).compareTo(rank(b))
        if (r != 0) r else a.compareTo(b, ignoreCase = true)
    }

    private fun hasExtension(lowerName: String, exts: Set<String>): Boolean {
        val dot = lowerName.lastIndexOf('.')
        return dot >= 0 && lowerName.substring(dot + 1) in exts
    }

    private fun directChildText(parent: Element, tagName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && node.nodeName == tagName) {
                return node.textContent
            }
        }
        return null
    }

    private fun localizedFallback(
        root: Element,
        containerTag: String,
        itemTag: String,
        preferredLanguage: String,
    ): String? {
        val pref = preferredLanguage.lowercase(Locale.ROOT)
        val children = root.childNodes
        for (i in 0 until children.length) {
            val container = children.item(i)
            if (container.nodeType == Node.ELEMENT_NODE && container.nodeName == containerTag) {
                var enValue: String? = null
                var firstValue: String? = null
                val items = container.childNodes
                for (j in 0 until items.length) {
                    val item = items.item(j)
                    if (item.nodeType == Node.ELEMENT_NODE && item.nodeName == itemTag) {
                        val el = item as Element
                        val text = el.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        if (firstValue == null) firstValue = text
                        val locale = el.getAttribute("locale").lowercase(Locale.ROOT)
                        if (pref.isNotEmpty() && (locale == pref || locale.startsWith("${pref}_") || locale.startsWith("${pref}-"))) {
                            return text
                        }
                        if (locale.startsWith("en") && enValue == null) {
                            enValue = text
                        }
                    }
                }
                return enValue ?: firstValue
            }
        }
        return null
    }
}
