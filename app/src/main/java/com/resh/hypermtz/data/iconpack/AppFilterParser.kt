package com.resh.hypermtz.data.iconpack

import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.StringReader
import java.util.Calendar
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * Parses standard Android icon pack appfilter.xml files.
 * Supports both raw XML (assets/appfilter.xml or tests) and compiled Android XmlResourceParser (res/xml/appfilter).
 */
object AppFilterParser {

    private val COMPONENT_REGEX = Regex("""^ComponentInfo\{([^/\s}]+)/([^}\s]+)\}$""")

    fun parseXmlString(xml: String, dayOfMonth: Int = currentDayOfMonth()): ParsedAppFilter {
        val cleaned = xml.trimStart('\uFEFF').trim()
        if (cleaned.isEmpty()) return ParsedAppFilter()

        val acc = Accumulator()
        runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
                runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(cleaned)))
            val root = doc.documentElement ?: return ParsedAppFilter()
            val children = root.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i)
                if (node.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
                val attrs = node.attributes
                fun attr(name: String): String? = attrs?.getNamedItem(name)?.nodeValue?.trim()?.takeIf { it.isNotEmpty() }
                fun allAttrValues(): List<String> {
                    if (attrs == null) return emptyList()
                    return (0 until attrs.length).mapNotNull { idx ->
                        attrs.item(idx)?.nodeValue?.trim()?.takeIf { it.isNotEmpty() }
                    }
                }
                acc.consumeTag(
                    tagName = node.nodeName.lowercase(),
                    component = attr("component"),
                    drawable = attr("drawable"),
                    prefix = attr("prefix"),
                    factor = attr("factor"),
                    allValues = allAttrValues(),
                    dayOfMonth = dayOfMonth,
                )
            }
        }
        return acc.build()
    }

    fun parseStream(stream: InputStream, dayOfMonth: Int = currentDayOfMonth()): ParsedAppFilter {
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseXmlString(text, dayOfMonth)
    }

    fun parsePullParser(parser: XmlPullParser, dayOfMonth: Int = currentDayOfMonth()): ParsedAppFilter {
        val acc = Accumulator()
        runCatching {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val tag = parser.name?.lowercase().orEmpty()
                    var component: String? = null
                    var drawable: String? = null
                    var prefix: String? = null
                    var factor: String? = null
                    val values = mutableListOf<String>()
                    for (i in 0 until parser.attributeCount) {
                        val name = parser.getAttributeName(i)?.lowercase().orEmpty()
                        val value = parser.getAttributeValue(i)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        values.add(value)
                        when (name) {
                            "component" -> component = value
                            "drawable" -> drawable = value
                            "prefix" -> prefix = value
                            "factor" -> factor = value
                        }
                    }
                    acc.consumeTag(
                        tagName = tag,
                        component = component,
                        drawable = drawable,
                        prefix = prefix,
                        factor = factor,
                        allValues = values,
                        dayOfMonth = dayOfMonth,
                    )
                }
                event = parser.next()
            }
        }
        return acc.build()
    }

    /**
     * Parses `ComponentInfo{pkg/activity}` into Pair(packageName, normalizedFullActivityName).
     */
    fun parseComponentInfo(raw: String?): Pair<String, String>? {
        if (raw.isNullOrBlank()) return null
        val match = COMPONENT_REGEX.matchEntire(raw.trim()) ?: return null
        val pkg = match.groupValues[1].trim()
        val rawActivity = match.groupValues[2].trim()
        if (pkg.isEmpty() || rawActivity.isEmpty()) return null
        val fullActivity = when {
            rawActivity.startsWith(".") -> "$pkg$rawActivity"
            !rawActivity.contains('.') -> "$pkg.$rawActivity"
            else -> rawActivity
        }
        return pkg to fullActivity
    }

    /**
     * Resolves the icon pack drawable name for a given installed app component.
     * Prefers an exact `pkg/fullActivity` match, falling back to `pkg`.
     */
    fun resolveDrawableName(
        filter: ParsedAppFilter,
        packageName: String,
        activityName: String?,
    ): String? {
        if (!activityName.isNullOrBlank()) {
            val normalizedActivity = when {
                activityName.startsWith(".") -> "$packageName$activityName"
                !activityName.contains('.') -> "$packageName.$activityName"
                else -> activityName
            }
            val exactKey = "$packageName/$normalizedActivity"
            filter.componentToDrawable[exactKey]?.let { return it }
        }
        return filter.packageToDrawable[packageName]
    }

    private fun currentDayOfMonth(): Int = Calendar.getInstance().get(Calendar.DAY_OF_MONTH).coerceIn(1, 31)

    private class Accumulator {
        private val componentMap = LinkedHashMap<String, String>()
        private val packageMap = LinkedHashMap<String, String>()
        private val iconBacks = mutableListOf<String>()
        private var iconMask: String? = null
        private var iconUpon: String? = null
        private var scale: Float = 1.0f

        fun consumeTag(
            tagName: String,
            component: String?,
            drawable: String?,
            prefix: String?,
            factor: String?,
            allValues: List<String>,
            dayOfMonth: Int,
        ) {
            when (tagName) {
                "item" -> {
                    val parsed = parseComponentInfo(component) ?: return
                    val cleanDrawable = drawable?.trim()?.takeIf { it.isNotEmpty() } ?: return
                    val key = "${parsed.first}/${parsed.second}"
                    componentMap[key] = cleanDrawable
                    packageMap.putIfAbsent(parsed.first, cleanDrawable)
                }
                "calendar" -> {
                    val parsed = parseComponentInfo(component) ?: return
                    val cleanPrefix = prefix?.trim()?.takeIf { it.isNotEmpty() } ?: return
                    val calDrawable = "$cleanPrefix$dayOfMonth"
                    val key = "${parsed.first}/${parsed.second}"
                    componentMap.putIfAbsent(key, calDrawable)
                    packageMap.putIfAbsent(parsed.first, calDrawable)
                }
                "iconback" -> {
                    allValues.forEach { if (it.isNotBlank()) iconBacks.add(it) }
                }
                "iconmask" -> {
                    if (iconMask == null) iconMask = allValues.firstOrNull()
                }
                "iconupon" -> {
                    if (iconUpon == null) iconUpon = allValues.firstOrNull()
                }
                "scale" -> {
                    factor?.toFloatOrNull()?.takeIf { it in 0.3f..1.5f }?.let { scale = it }
                }
            }
        }

        fun build(): ParsedAppFilter = ParsedAppFilter(
            componentToDrawable = componentMap,
            packageToDrawable = packageMap,
            iconBacks = iconBacks.distinct(),
            iconMask = iconMask,
            iconUpon = iconUpon,
            scale = scale,
        )
    }
}
