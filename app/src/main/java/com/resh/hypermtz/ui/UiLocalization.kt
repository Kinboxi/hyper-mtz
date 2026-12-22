package com.resh.hypermtz.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.resh.hypermtz.R
import com.resh.hypermtz.data.mtz.ThemeComponent

@StringRes
fun ThemeComponent.labelRes(): Int = when (this) {
    ThemeComponent.ICONS -> R.string.component_icons_name
    ThemeComponent.STATUSBAR -> R.string.component_statusbar_name
    ThemeComponent.LOCKSCREEN -> R.string.component_lockscreen_name
    ThemeComponent.FONTS -> R.string.component_fonts_name
    ThemeComponent.WALLPAPER -> R.string.component_wallpaper_name
    ThemeComponent.BOOT_ANIMATION -> R.string.component_bootanimation_name
    ThemeComponent.AOD -> R.string.component_aod_name
    ThemeComponent.LAUNCHER -> R.string.component_launcher_name
    ThemeComponent.SYSTEM_APPS -> R.string.component_system_apps_name
}

@StringRes
fun ThemeComponent.descriptionRes(): Int = when (this) {
    ThemeComponent.ICONS -> R.string.component_icons_desc
    ThemeComponent.STATUSBAR -> R.string.component_statusbar_desc
    ThemeComponent.LOCKSCREEN -> R.string.component_lockscreen_desc
    ThemeComponent.FONTS -> R.string.component_fonts_desc
    ThemeComponent.WALLPAPER -> R.string.component_wallpaper_desc
    ThemeComponent.BOOT_ANIMATION -> R.string.component_bootanimation_desc
    ThemeComponent.AOD -> R.string.component_aod_desc
    ThemeComponent.LAUNCHER -> R.string.component_launcher_desc
    ThemeComponent.SYSTEM_APPS -> R.string.component_system_apps_desc
}

@Composable
fun localizedCompatWarning(uiVersion: Int?): String? = when {
    uiVersion == null -> stringResource(R.string.compat_warning_missing_ui_version)
    uiVersion < 15 -> stringResource(R.string.compat_warning_old_ui_version, uiVersion)
    else -> null
}
