# HyperMTZ

Minimal `.mtz` theme installer for **Xiaomi HyperOS 3.0** (Android 15) with Magisk root and a silent built-in Vector/LSPosed DRM guard.

No Shizuku. No ThemeManager APK replacement. No background notifications. No leftover `mtzstudio-*.mtz` copies.

## Download

Get the latest APK from **[GitHub Releases](https://github.com/Kinboxi/hyper-mtz/releases)**.

## Tested On

- **Poco F5 Pro (`mondrian_global`)** — HyperOS `OS3.0.5.0.VMNMIXM`, Android 15 (SDK 35), Magisk + Vector v2.2 (API 102)
- Verified with `Super27 Pro.mtz` (full apply, font symlinks, permissions/SELinux, live reload, Vector DRM guard, backups).

## What It Does

- Parses `.mtz` files directly from `/sdcard/MIUI/theme/` or via the Android file picker (Zip-Slip guard + `description.xml` parsing + lazy preview caching).
- Applies themes **in full or selectively** (icons, status bar, lockscreen, fonts with HyperOS symlinks, wallpapers, boot animation, AOD, launcher, system apps).
- Triggers **live reload** via HyperOS's native `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)` (`app_process` as root — no `killall`).
- Keeps **automatic backups** in `/data/adb/hypermtz-backups/` (`initial_baseline.tar` + last 5 auto-backups) with 1-tap restore and clean reset to stock.
- Includes a **silent Vector/LSPosed DRM guard** (~60 lines, scoped only to `system` / `android` and `com.android.thememanager`) so HyperOS does not revert applied themes after 24 hours.

## Install

1. Install the latest `HyperMTZ-v*.apk` from [Releases](https://github.com/Kinboxi/hyper-mtz/releases).
2. Grant root access in Magisk.
3. Tap **«Увімкнути захист у Vector»** on the **Themes** or **System** tab.
4. Reboot **once** so Vector loads the hook into `system_server`.
5. Put `.mtz` files in `/sdcard/MIUI/theme/` or pick any `.mtz` via **«Відкрити .mtz»**.

## Known Notes

- UI is currently in **Ukrainian** (contributions for English localization are welcome).
- Boot animation changes always require a device reboot.
- Requires Magisk (or compatible `su`). Without Vector/LSPosed, themes still apply but HyperOS may revert them after 24 hours.

## Build From Source

Requires JDK 21 and Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Optional release signing: place a local `signing.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in the project root (git-ignored).

## License

[MIT](LICENSE) © 2026 KinoResh
