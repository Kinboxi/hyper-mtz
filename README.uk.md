[English](README.md) | **Українська** | [Русский](README.ru.md)

# HyperMTZ

[![Latest Release](https://img.shields.io/github/v/release/Kinboxi/hyper-mtz?style=flat-square&label=release)](https://github.com/Kinboxi/hyper-mtz/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/Kinboxi/hyper-mtz/total?style=flat-square&color=2ea44f)](https://github.com/Kinboxi/hyper-mtz/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/Kinboxi/hyper-mtz/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/Kinboxi/hyper-mtz/actions)
[![License](https://img.shields.io/github/license/Kinboxi/hyper-mtz?style=flat-square)](LICENSE)
[![Support](https://img.shields.io/badge/Support-Monobank-black?style=flat-square)](https://send.monobank.ua/jar/AWf9tWcYMG)

Відкритий менеджер `.mtz`-тем для **Xiaomi HyperOS 3.0** (Android 15) із Magisk root, нативною активацією MAML-екрану блокування, автоматичними бекапами та тихим вбудованим DRM-захистом для Vector/LSPosed.

Без Shizuku. Без підміни APK «Тем». Без сповіщень у шторці. Без зайвих копій `mtzstudio-*.mtz`.

**[Завантажити останній APK →](https://github.com/Kinboxi/hyper-mtz/releases/latest)**

---

## Можливості

- **Повне або вибіркове встановлення** — окремо іконки, статус-бар і шторка, екран блокування, шрифти (із симлінками HyperOS), шпалери, бут-анімація, AOD, робочий стіл та системні додатки.
- **MAML-екран блокування на HyperOS 3.0** — перемикає режим шпалер блокування на `maml` через `MiuiWallPaperControllerService`, щоб кастомний локскрін справді вмикався замість стандартного шаблону.
- **Тихий DRM-захист (Vector/LSPosed)** — працює лише в `system` (`android`) і `com.android.thememanager`, без жодних сповіщень або фонових сервісів.
- **Живе оновлення ресурсів** — викликає `MiuiConfiguration.sendThemeConfigurationChangeMsg(flags)` через `app_process` від root (без `killall`).
- **Безпечні бекапи** — зберігає `initial_baseline.tar` і 5 останніх автобекапів у `/data/adb/hypermtz-backups/`, перевіряє архів перед відновленням і вміє скидати тему в сток одним натисканням.
- **Перевірка архівів** — захист від Zip-Slip, перевірка заголовків вкладених ZIP-модулів і порожніх файлів ще до запису в `/data/system/theme/`.
- **Локалізація** — англійська (за замовчуванням), українська та російська. Підтримується вибір мови окремо для додатка (Android 13+).

---

## Перевірені пристрої

| Пристрій | Кодове ім’я | Прошивка | Android | Root / Фреймворк | Статус |
|---|---|---|---|---|---|
| POCO F5 Pro | `mondrian_global` | `OS3.0.5.0.VMNMIXM` | 15 (SDK 35) | Magisk + Vector v2.2 (API 102) | Перевірено |

Якщо користуєшся HyperMTZ на іншій моделі Xiaomi / Redmi / POCO — залиш [звіт про сумісність](.github/ISSUE_TEMPLATE/device_report.md).

---

## Швидкий старт

1. Завантаж та встанови останній `HyperMTZ-v*.apk` із [Releases](https://github.com/Kinboxi/hyper-mtz/releases/latest).
2. Надай root-права в Magisk.
3. На вкладці **Теми** або **Система** натисни **Увімкнути захист у Vector**.
4. Перезавантаж пристрій **один раз**, щоб Vector підвантажив хук у `system_server`.
5. Поклади `.mtz` у `/sdcard/MIUI/theme/` або обери файл через **Відкрити .mtz**.

---

## Збірка з вихідного коду

Потрібні JDK 21 і Android SDK 35 (`platforms;android-35`, `build-tools;35.0.0`).

```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

## Підтримка

Якщо HyperMTZ став у пригоді, підтримати розробку можна через **[банку Monobank](https://send.monobank.ua/jar/AWf9tWcYMG)** (Visa, Mastercard, Apple Pay, Google Pay).

## Ліцензія

[MIT](LICENSE) © 2026 KinoResh
