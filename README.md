**English** | [Українська](README.uk.md) | [Русский](README.ru.md)

# HyperMTZ

[![Latest Release](https://img.shields.io/github/v/release/Kinboxi/hyper-mtz?style=flat-square&label=release)](https://github.com/Kinboxi/hyper-mtz/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Kinboxi/hyper-mtz/total?style=flat-square&color=2ea44f)](https://github.com/Kinboxi/hyper-mtz/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/Kinboxi/hyper-mtz/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/Kinboxi/hyper-mtz/actions)
[![License](https://img.shields.io/github/license/Kinboxi/hyper-mtz?style=flat-square)](LICENSE)
[![Support](https://img.shields.io/badge/Support-Monobank-black?style=flat-square)](https://send.monobank.ua/jar/AWf9tWcYMG)
![Android 15](https://img.shields.io/badge/Android-12--15-3ddc84?style=flat-square)
![HyperOS 3.0](https://img.shields.io/badge/HyperOS-3.0-ff6900?style=flat-square)

Open-source `.mtz` theme manager for **Xiaomi HyperOS 3.0** (Android 15) with Magisk root, proper MAML lock screen activation, automatic backups, and a silent built-in Vector/LSPosed DRM guard.

No Shizuku. No ThemeManager APK replacement. No background notifications. No leftover `mtzstudio-*.mtz` copies.

**[Download the latest APK →](https://github.com/Kinboxi/hyper-mtz/releases/latest)**

---

## Why HyperMTZ

| | HyperMTZ | Typical MTZ tools |
|---|---|---|
| Method | Atomic root staging to `/data/system/theme/` | Shizuku / patched ThemeManager APK |
| 24-hour revert guard | Silent Vector/LSPosed hook (~60 lines) | Heavy all-in-one tweak modules |
| HyperOS 3.0 MAML lockscreen | Native `MiuiWallPaperControllerService` bridge | Often stays stuck on stock template |
| Backup & rollback | Baseline + last 5 auto-backups + 1-tap stock reset | Manual cleanup |
| Leftover files | None (single temporary parse copy deleted immediately) | Temporary `.mtz` clones in `/sdcard/MIUI/theme/` |
| Languages | English, Ukrainian, Russian (Android 13+ per-app) | Usually single-language |

---

## Features

- **Google Play Icon Packs (1-tap apply)** — automatically discovers installed Play Store icon packs, previews matched app icons, optionally masks unthemed apps, builds a HyperOS `icons` module, and applies it directly to the stock HyperOS launcher without touching your lock screen, fonts, or status bar.
- **Selective or full apply** — pick icons, status bar/control center, lock screen, fonts (with HyperOS symlinks), wallpapers, boot animation, AOD, launcher, or system app overlays individually.
- **Native HyperOS 3.0 MAML lockscreen activation** — switches lock wallpaper mode to `maml` via `MiuiWallPaperControllerService` so custom lock screens actually appear instead of falling back to `classic_max`.
- **Silent DRM guard (Vector/LSPosed)** — scoped only to `system` (`android`) and `com.android.thememanager`, with zero notifications or background services.
- **Live resource reload** — calls `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)` through `app_process` as root (no `killall`).
- **Safe backups** — keeps `initial_baseline.tar` plus the 5 most recent auto-backups in `/data/adb/hypermtz-backups/`, with integrity checks before restoring and a 1-tap reset to stock.
- **Zip-Slip & validation guards** — rejects malformed archives, traversal paths, empty modules, and non-ZIP nested files before touching `/data/system/theme/`.
- **Multilingual UI** — English (default), Ukrainian, and Russian. Uses Android 13+ per-app language settings (`android:localeConfig`).

---

## Tested Devices

| Device | Codename | Firmware | Android | Root / Framework | Status |
|---|---|---|---|---|---|
| POCO F5 Pro | `mondrian_global` | `OS3.0.5.0.VMNMIXM` | 15 (SDK 35) | Magisk + Vector v2.2 (API 102) | Verified |

Using HyperMTZ on another Xiaomi, Redmi, or POCO device? Open a [device compatibility report](.github/ISSUE_TEMPLATE/device_report.md) so it can be added here.

---

## Quick Start

1. Download and install `HyperMTZ-v*.apk` from [Releases](https://github.com/Kinboxi/hyper-mtz/releases/latest).
2. Grant root access in Magisk.
3. On **Themes** or **System**, tap **Enable Vector guard** (requires Vector/LSPosed).
4. Reboot **once** so Vector loads the hook into `system_server`.
5. Put `.mtz` files in `/sdcard/MIUI/theme/` or tap **Open .mtz** to pick any archive from storage.

---

## How It Works

1. **Parse & validate** — reads `description.xml` (XXE-safe DOM parser) and caches preview thumbnails lazily under app cache.
2. **Stage** — extracts only checked components into an isolated staging directory and verifies ZIP headers for nested theme modules.
3. **Backup** — creates `initial_baseline.tar` (once) and a timestamped auto-backup before modifying `/data/system/theme/`.
4. **Install & fix context** — replaces selected entries, generates missing HyperOS font symlinks, writes `.hypermtz_active`, sets `system_theme:system_theme` ownership and `u:object_r:theme_data_file:s0` SELinux context.
5. **Activate & reload** — invokes `MiuiWallPaperControllerService` if a custom MAML lock screen is included (skipping `WallpaperManager.FLAG_LOCK`), then triggers `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)`.
6. **Prevent reversion** — inside `system_server` and `com.android.thememanager`, `HyperMtzXposedEntry` marks theme DRM checks valid and blocks automatic `ThemeRuntimeManager` resets while `.hypermtz_active` is present.

---

## FAQ

**Themes revert after ~24 hours.**
HyperOS runs periodic DRM checks on applied themes. Make sure **Vector Guard** shows OK (enabled in Vector with scope `system` + `com.android.thememanager`) and reboot once after enabling it.

**Custom lock screen stays stock after applying.**
On HyperOS 3.0, calling `WallpaperManager.setBitmap(..., FLAG_LOCK)` reverts the lock screen back to template mode. Make sure you are on **v1.0.1+** and keep the **Lock screen** component checked.

**How do I go back to stock HyperOS?**
Open **Backups** → **Reset to default HyperOS theme** (creates an auto-backup first), or restore `initial_baseline`. Reboot if a custom boot animation was applied.

**Do I need to keep Vector installed?**
Themes still apply without Vector/LSPosed, but HyperOS may automatically revert third-party `.mtz` themes after 24 hours.

---

## Build From Source

Requires JDK 21 and Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Optional release signing: place a git-ignored `signing.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) in the repository root.

## Support

If HyperMTZ is useful to you, you can support further development via **[Monobank Jar](https://send.monobank.ua/jar/AWf9tWcYMG)** (Visa, Mastercard, Apple Pay, Google Pay).

## License

[MIT](LICENSE) © 2026 KinoResh
