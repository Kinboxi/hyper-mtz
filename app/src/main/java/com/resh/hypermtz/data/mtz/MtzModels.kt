package com.resh.hypermtz.data.mtz

import org.json.JSONArray
import org.json.JSONObject

enum class ThemeComponent(
    val id: String,
    val displayName: String,
    val description: String,
    val miuiFlagNames: List<String>,
) {
    ICONS(
        id = "icons",
        displayName = "Icons",
        description = "App icons and dynamic masks",
        miuiFlagNames = listOf("THEME_FLAG_ICON"),
    ),
    STATUSBAR(
        id = "statusbar",
        displayName = "Status bar & Shade",
        description = "Quick settings, battery, signal, SystemUI plugin",
        miuiFlagNames = listOf("THEME_FLAG_STATUSBAR"),
    ),
    LOCKSCREEN(
        id = "lockscreen",
        displayName = "Lock screen",
        description = "Lockscreen layout and clock widgets",
        miuiFlagNames = listOf("THEME_FLAG_LOCKSCREEN", "THEME_FLAG_LOCKSTYLE", "THEME_FLAG_CLOCK"),
    ),
    FONTS(
        id = "fonts",
        displayName = "Fonts",
        description = "System TTF/OTF fonts with HyperOS symlinks",
        miuiFlagNames = listOf("THEME_FLAG_FONT"),
    ),
    WALLPAPER(
        id = "wallpaper",
        displayName = "Wallpapers",
        description = "Home screen, lock screen, and miwallpaper",
        miuiFlagNames = listOf("THEME_FLAG_WALLPAPER", "THEME_FLAG_MIWALLPAPER"),
    ),
    BOOT_ANIMATION(
        id = "bootanimation",
        displayName = "Boot animation",
        description = "Startup animation (requires reboot)",
        miuiFlagNames = listOf("THEME_FLAG_BOOT_ANIMATION"),
    ),
    AOD(
        id = "aod",
        displayName = "Always-On Display",
        description = "AOD styling and resources",
        miuiFlagNames = listOf("THEME_FLAG_LOCKSCREEN"),
    ),
    LAUNCHER(
        id = "launcher",
        displayName = "Home screen",
        description = "MIUI/POCO launcher (com.miui.home)",
        miuiFlagNames = listOf("THEME_FLAG_LAUNCHER"),
    ),
    SYSTEM_APPS(
        id = "system_apps",
        displayName = "System UI & Apps",
        description = "Settings, dialer, messages, and framework overlays",
        miuiFlagNames = listOf(
            "THEME_FLAG_FRAMEWORK",
            "THEME_FLAG_THIRD_APP",
            "THEME_FLAG_CONTACT",
            "THEME_FLAG_MMS",
        ),
    );

    companion object {
        fun collectMiuiFlagNames(components: Set<ThemeComponent>): List<String> {
            return components
                .flatMap { it.miuiFlagNames }
                .distinct()
                .sorted()
        }
    }
}

data class ThemeDescription(
    val title: String? = null,
    val author: String? = null,
    val designer: String? = null,
    val version: String? = null,
    val uiVersion: Int? = null,
    val description: String? = null,
)

data class MtzThemeInfo(
    val id: String,
    val filePath: String,
    val displayFileName: String,
    val title: String,
    val author: String,
    val designer: String,
    val version: String,
    val uiVersion: Int?,
    val description: String,
    val fileSizeBytes: Long,
    val sha256: String,
    val availableComponents: Set<ThemeComponent>,
    val componentEntries: Map<ThemeComponent, List<String>>,
    val previewPaths: List<String>,
    val compatibilityWarning: String?,
    val lastModifiedMs: Long,
) {
    val isImportedCache: Boolean
        get() = !filePath.startsWith("/sdcard/MIUI/theme/") &&
            !filePath.startsWith("/storage/emulated/0/MIUI/theme/")
}

data class ActiveThemeMarker(
    val title: String,
    val author: String,
    val version: String,
    val sha256: String,
    val appliedAtMs: Long,
    val components: List<String>,
    val iconPackPackage: String? = null,
    val iconPackTitle: String? = null,
) {
    fun toJson(): String {
        val obj = JSONObject()
        obj.put("title", title)
        obj.put("author", author)
        obj.put("version", version)
        obj.put("sha256", sha256)
        obj.put("appliedAtMs", appliedAtMs)
        val arr = JSONArray()
        components.forEach { arr.put(it) }
        obj.put("components", arr)
        if (!iconPackPackage.isNullOrBlank()) obj.put("iconPackPackage", iconPackPackage)
        if (!iconPackTitle.isNullOrBlank()) obj.put("iconPackTitle", iconPackTitle)
        return obj.toString(2)
    }

    companion object {
        fun fromJson(raw: String): ActiveThemeMarker? {
            return try {
                val obj = JSONObject(raw)
                val arr = obj.optJSONArray("components") ?: JSONArray()
                val components = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                ActiveThemeMarker(
                    title = obj.optString("title", "Unknown theme"),
                    author = obj.optString("author", ""),
                    version = obj.optString("version", ""),
                    sha256 = obj.optString("sha256", ""),
                    appliedAtMs = obj.optLong("appliedAtMs", 0L),
                    components = components,
                    iconPackPackage = obj.optString("iconPackPackage", "").takeIf { it.isNotBlank() },
                    iconPackTitle = obj.optString("iconPackTitle", "").takeIf { it.isNotBlank() },
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}
