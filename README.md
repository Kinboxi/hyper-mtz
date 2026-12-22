# HyperMTZ

**Clean, reliable `.mtz` theme manager for Xiaomi HyperOS 3.0 (Android 15)** — built with Kotlin, Jetpack Compose, Magisk root, and a silent built-in Vector/LSPosed DRM guard.

No Shizuku. No ThemeManager APK replacement. No spam notifications. No leftover `mtzstudio-*.mtz` copies.

---

## Український огляд

**HyperMTZ** — власний менеджер `.mtz` тем для HyperOS 3.0 (`OS3.0.5.0+`, Android 15), який дозволяє:

- **Відкривати й переглядати `.mtz` теми** прямо з `/sdcard/MIUI/theme/` або через системний вибір файлів (Telegram / Downloads) без створення сміттєвих копій.
- **Застосовувати теми цілком або вибірково**: іконки, статус-бар і шторка, екран блокування, шрифти (з автогенерацією HyperOS симлінків), шпалери, бут-анімація, AOD, лаунчер і системні додатки.
- **Живе оновлення без перезавантаження**: нативний виклик `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)` через `app_process`.
- **Автоматичні бекапи й відкат в 1 клік**: захищений `initial_baseline.tar` + ротація останніх 5 автобекапів у `/data/adb/hypermtz-backups/` + чистий скид на стандартну тему HyperOS.
- **Тихий вбудований захист у Vector (LSPosed)**: один APK містить і додаток, і мінімальний Xposed-хук (тільки `android` та `com.android.thememanager`), який блокує DRM-скидання тем через 24 години — без жодних сповіщень у шторці.

---

## Architecture

```mermaid
flowchart TD
    UI["Jetpack Compose UI (Material 3)<br/>Themes · Backups · System"]
    Parser["MtzParser & Validator<br/>ZIP integrity · Zip-Slip guard · description.xml · lazy previews"]
    Engine["RootThemeEngine (su)<br/>Atomic staging · Selective copy · Font symlinks · chown/chcon"]
    Backup["BackupManager<br/>/data/adb/hypermtz-backups/*.tar (baseline + auto + manual)"]
    Reload["ThemeReloadMain (app_process + root)<br/>MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)"]
    Xposed["HyperMtzXposedEntry (Vector, 2 scopes)<br/>android + com.android.thememanager<br/>DrmManager -> DRM_SUCCESS"]

    UI --> Parser
    UI --> Engine
    UI --> Backup
    Engine --> Backup
    Engine --> Reload
    Engine -. ".hypermtz_active marker" .-> Xposed
```

## Features

- **Safe `.mtz` parsing**: ZIP magic validation, strict Zip-Slip protection (`..`, leading `/`, NUL bytes), CDATA/localized `description.xml` parsing, `uiVersion` compatibility warnings.
- **Selective component application**: choose exactly which modules to apply (`icons`, `statusbar`, `lockscreen`, `fonts`, `wallpaper`, `bootanimation`, `aod`, `launcher`, `system_apps`).
- **Atomic staging & rollback**: extracts only selected entries to `/data/local/tmp/hypermtz_stage/` (always cleaned up in `finally`), validates nested ZIP overlays, fixes exact `system_theme:system_theme` ownership and `u:object_r:theme_data_file:s0` SELinux context.
- **Silent DRM guard**: hooks `miui.drm.DrmManager` (`isLegal`, `isPermanentRights`, `isRightsFileLegal`) and prevents background `ThemeRuntimeManager.restoreDefault/resetDefault` rollbacks while a HyperMTZ theme is active.
- **1-tap Vector integration**: detects and configures Vector (`zygisk_vector`) via `/data/adb/lspd/cli` with exact scopes `android/0` and `com.android.thememanager/0`.

## Requirements

- Xiaomi / POCO device running **HyperOS 3.0** (Android 15 / SDK 35; `minSdk = 31` for older HyperOS/MIUI builds).
- **Magisk** (or compatible `su` root manager).
- **Vector (JingMatrix)** / **LSPosed** (API 82+ compatible) for the silent 24-hour DRM guard.

## Build

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Requirements for building locally:
- JDK 21 (configured via `JAVA_HOME` or `org.gradle.java.home`)
- Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`)

## Installation

1. Install the APK (`app-debug.apk` or signed release APK).
2. Grant root access when prompted.
3. Open **System** (or the status card on **Themes**) and tap **«Увімкнути захист у Vector»** — this enables the built-in module for `android` and `com.android.thememanager`.
4. Reboot **once** so Vector loads the DRM guard hooks into `system_server`.
5. Place `.mtz` files in `/sdcard/MIUI/theme/` or open any `.mtz` via the **«Відкрити .mtz»** button.

## Support the Project

If HyperMTZ saved you time or made your HyperOS setup cleaner, you can support future development:

- **Buy Me a Coffee:** _coming soon — link will be added here_
- **Star this repo** and open an issue with your HyperOS version if you find a bug!

## License

[MIT License](LICENSE) © 2026 KinoResh
