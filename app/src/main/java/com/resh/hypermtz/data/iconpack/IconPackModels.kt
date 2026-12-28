package com.resh.hypermtz.data.iconpack

import java.io.File

data class ParsedAppFilter(
    val componentToDrawable: Map<String, String> = emptyMap(),
    val packageToDrawable: Map<String, String> = emptyMap(),
    val iconBacks: List<String> = emptyList(),
    val iconMask: String? = null,
    val iconUpon: String? = null,
    val scale: Float = 1.0f,
) {
    val totalEntries: Int
        get() = componentToDrawable.size

    val supportsMasking: Boolean
        get() = iconBacks.isNotEmpty() || iconMask != null || iconUpon != null
}

data class IconPackInfo(
    val packageName: String,
    val label: String,
    val versionName: String,
    val packIconPath: String?,
    val previewIconPaths: List<String>,
    val totalMappedIcons: Int,
    val matchedInstalledCount: Int,
    val totalInstalledCount: Int,
    val supportsMasking: Boolean,
) {
    val coveragePercent: Int
        get() = if (totalInstalledCount <= 0) {
            0
        } else {
            ((matchedInstalledCount * 100f) / totalInstalledCount).toInt().coerceIn(0, 100)
        }
}

data class IconPackApplyOptions(
    val maskUnthemedApps: Boolean = false,
    val iconSizePx: Int = 256,
)

data class IconPackBuildResult(
    val iconsZipFile: File,
    val themedCount: Int,
    val maskedCount: Int,
) {
    val totalWritten: Int
        get() = themedCount + maskedCount
}
