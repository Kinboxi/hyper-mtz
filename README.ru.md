[English](README.md) | [Українська](README.uk.md) | **Русский**

# HyperMTZ

[![Latest Release](https://img.shields.io/github/v/release/Kinboxi/hyper-mtz?style=flat-square&label=release)](https://github.com/Kinboxi/hyper-mtz/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Kinboxi/hyper-mtz/total?style=flat-square&color=2ea44f)](https://github.com/Kinboxi/hyper-mtz/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/Kinboxi/hyper-mtz/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/Kinboxi/hyper-mtz/actions)
[![License](https://img.shields.io/github/license/Kinboxi/hyper-mtz?style=flat-square)](LICENSE)
[![Support](https://img.shields.io/badge/Support-Monobank-black?style=flat-square)](https://send.monobank.ua/jar/AWf9tWcYMG)

Открытый менеджер `.mtz`-тем для **Xiaomi HyperOS 3.0** (Android 15) с Magisk root, нативной активацией MAML-экрана блокировки, автоматическими бэкапами и тихой встроенной DRM-защитой для Vector/LSPosed.

Без Shizuku. Без подмены APK «Тем». Без уведомлений в шторке. Без лишних копий `mtzstudio-*.mtz`.

**[Скачать последний APK →](https://github.com/Kinboxi/hyper-mtz/releases/latest)**

---

## Возможности

- **Полная или выборочная установка** — отдельно иконки, статус-бар и шторка, экран блокировки, шрифты (с симлинками HyperOS), обои, бут-анимация, AOD, рабочий стол и системные приложения.
- **MAML-экран блокировки на HyperOS 3.0** — переключает режим обоев блокировки на `maml` через `MiuiWallPaperControllerService`, чтобы кастомный локскрин реально включался вместо стандартного шаблона.
- **Тихая DRM-защита (Vector/LSPosed)** — работает только в `system` (`android`) и `com.android.thememanager`, без уведомлений и фоновых сервисов.
- **Живое обновление ресурсов** — вызывает `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)` через `app_process` от root (без `killall`).
- **Безопасные бэкапы** — хранит `initial_baseline.tar` и 5 последних автобэкапов в `/data/adb/hypermtz-backups/`, проверяет целостность архива перед откатом и сбрасывает тему в сток одним нажатием.
- **Проверка архивов** — защита от Zip-Slip, проверка заголовков вложенных ZIP-модулей и пустых файлов до записи в `/data/system/theme/`.
- **Локализация** — английский (по умолчанию), украинский и русский. Поддерживается выбор языка отдельно для приложения (Android 13+).

---

## Проверенные устройства

| Устройство | Кодовое имя | Прошивка | Android | Root / Фреймворк | Статус |
|---|---|---|---|---|---|
| POCO F5 Pro | `mondrian_global` | `OS3.0.5.0.VMNMIXM` | 15 (SDK 35) | Magisk + Vector v2.2 (API 102) | Проверено |

Если используешь HyperMTZ на другой модели Xiaomi / Redmi / POCO — оставь [отчёт о совместимости](.github/ISSUE_TEMPLATE/device_report.md).

---

## Быстрый старт

1. Скачай и установи последний `HyperMTZ-v*.apk` из [Releases](https://github.com/Kinboxi/hyper-mtz/releases/latest).
2. Выдай root-права в Magisk.
3. На вкладке **Темы** или **Система** нажми **Включить защиту в Vector**.
4. Перезагрузи устройство **один раз**, чтобы Vector загрузил хук в `system_server`.
5. Положи `.mtz` в `/sdcard/MIUI/theme/` или выбери файл через **Открыть .mtz**.

---

## Сборка из исходников

Требуются JDK 21 и Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

## Поддержка

Если HyperMTZ оказался полезен, поддержать разработку можно через **[банку Monobank](https://send.monobank.ua/jar/AWf9tWcYMG)** (Visa, Mastercard, Apple Pay, Google Pay).

## Лицензия

[MIT](LICENSE) © 2026 KinoResh
