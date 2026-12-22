package com.resh.hypermtz.data.root

import android.app.WallpaperManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import com.resh.hypermtz.data.mtz.ActiveThemeMarker
import com.resh.hypermtz.data.mtz.MtzLibraryRepository
import com.resh.hypermtz.data.mtz.MtzParser
import com.resh.hypermtz.data.mtz.MtzThemeInfo
import com.resh.hypermtz.data.mtz.ThemeComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

data class ApplyProgress(
    val stepIndex: Int,
    val totalSteps: Int,
    val stepTitle: String,
    val logLine: String? = null,
)

data class SystemHealth(
    val deviceModel: String,
    val productName: String,
    val androidVersion: String,
    val sdkInt: Int,
    val hyperOsVersion: String,
    val hasRoot: Boolean,
    val themeDirSelinux: String,
    val activeTheme: ActiveThemeMarker?,
    val backupCount: Int,
)

class RootThemeEngine(
    private val context: Context,
    private val repository: MtzLibraryRepository,
) {
    private val appStageDir = File(context.cacheDir, "stage")
    private val rootStageDir = "/data/local/tmp/hypermtz_stage"

    suspend fun applyTheme(
        theme: MtzThemeInfo,
        selectedComponents: Set<ThemeComponent>,
        apkPath: String,
        onProgress: (ApplyProgress) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val totalSteps = 6
        fun report(step: Int, title: String, line: String? = null) {
            onProgress(ApplyProgress(step, totalSteps, title, line))
        }

        runCatching {
            require(selectedComponents.isNotEmpty()) { "Оберіть хоча б один компонент для застосування." }

            if (!RootShell.hasRoot()) {
                throw IllegalStateException("Немає root-доступу (Magisk). Надайте права суперкористувача.")
            }

            // Step 1: Safety backups
            report(1, "Резервне копіювання", "Перевірка базового бекапу...")
            BackupManager.ensureBaselineBackup { report(1, "Резервне копіювання", it) }.getOrThrow()
            BackupManager.createBackup(
                label = "Перед «${theme.title}»",
                isAuto = true,
                onLog = { report(1, "Резервне копіювання", it) },
            ).getOrThrow()

            // Step 2: Extract & validate only selected entries
            report(2, "Розпакування та перевірка", "Витягування обраних компонентів (${selectedComponents.size})...")
            val stagedEntries = mutableListOf<String>()
            val fontFileNames = mutableListOf<String>()
            val extractedWallpapers = mutableMapOf<String, File>()

            try {
                appStageDir.deleteRecursively()
                appStageDir.mkdirs()

                repository.withReadableFile(File(theme.filePath)) { readableMtz ->
                    ZipFile(readableMtz).use { zip ->
                        val allowedEntries = selectedComponents
                            .flatMap { theme.componentEntries[it].orEmpty() }
                            .toMutableSet()

                        if (ThemeComponent.SYSTEM_APPS in selectedComponents) {
                            listOf("description.xml", "module_config.xml", "plugin_config.xml").forEach { meta ->
                                if (zip.getEntry(meta) != null) allowedEntries.add(meta)
                            }
                        }

                        val canonicalBase = appStageDir.canonicalFile.toPath()
                        for (entryName in allowedEntries.sorted()) {
                            if (!MtzParser.validateEntryPath(entryName)) {
                                throw IllegalStateException("Небезпечний шлях у темі: $entryName")
                            }
                            val entry = zip.getEntry(entryName) ?: continue
                            if (entry.isDirectory) continue

                            val outFile = File(appStageDir, entryName).canonicalFile
                            if (!outFile.toPath().startsWith(canonicalBase)) {
                                throw IllegalStateException("Вихід за межі staging-папки: $entryName")
                            }
                            outFile.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                outFile.outputStream().use { output -> input.copyTo(output) }
                            }

                            if (outFile.length() == 0L) {
                                throw IllegalStateException("Порожній файл у темі: $entryName")
                            }
                            if (shouldBeNestedZip(entryName) && !hasZipMagic(outFile)) {
                                throw IllegalStateException("Пошкоджений модуль (не ZIP): $entryName")
                            }

                            stagedEntries.add(entryName)
                            if (entryName.lowercase().startsWith("fonts/")) {
                                fontFileNames.add(entryName.substringAfterLast('/'))
                            }
                            if (entryName.lowercase().startsWith("wallpaper/")) {
                                extractedWallpapers[entryName.lowercase()] = outFile
                            }
                        }
                    }
                }

                if (stagedEntries.isEmpty()) {
                    throw IllegalStateException("Жодного файлу для обраних компонентів не знайдено.")
                }

                report(2, "Розпакування та перевірка", "Перевірено файлів: ${stagedEntries.size}")

                // Copy app stage to root staging directory
                val copyStageCmd = buildString {
                    append("set -e; ")
                    append("rm -rf $rootStageDir; ")
                    append("mkdir -p $rootStageDir; ")
                    append("cp -r ${RootShell.shellQuote(appStageDir.absolutePath)}/. $rootStageDir/")
                }
                val stageRes = RootShell.execBlocking(copyStageCmd, timeoutSec = 60)
                if (!stageRes.isSuccess) {
                    throw IllegalStateException("Помилка staging: ${stageRes.stderr.ifBlank { stageRes.stdout }}")
                }

                // Step 3: Replace only selected component categories in /data/system/theme/
                report(3, "Встановлення компонентів", "Оновлення /data/system/theme/...")
                val installCmd = buildInstallCommand(selectedComponents, stagedEntries)
                val installRes = RootShell.execBlocking(
                    installCmd,
                    timeoutSec = 60,
                    onLine = { report(3, "Встановлення компонентів", it) },
                )
                if (!installRes.isSuccess) {
                    throw IllegalStateException("Помилка копіювання: ${installRes.stderr.ifBlank { installRes.stdout }}")
                }

                // Step 4: Font symlinks if FONTS selected
                if (ThemeComponent.FONTS in selectedComponents && fontFileNames.isNotEmpty()) {
                    report(4, "Налаштування шрифтів", "Генерація симлінків HyperOS...")
                    val primaryFont = fontFileNames.firstOrNull { it.equals("Roboto-Regular.ttf", ignoreCase = true) }
                        ?: fontFileNames.first()
                    val symlinkCmd = buildFontSymlinkCommand(primaryFont)
                    val symRes = RootShell.execBlocking(symlinkCmd, timeoutSec = 20)
                    if (!symRes.isSuccess) {
                        throw IllegalStateException("Помилка симлінків шрифтів: ${symRes.stderr}")
                    }
                    report(4, "Налаштування шрифтів", "Базовий шрифт: $primaryFont")
                } else {
                    report(4, "Налаштування шрифтів", "Пропущено (компонент не обрано)")
                }

                // Step 5: Wallpapers (skip FLAG_LOCK when theme provides a custom MAML lockscreen,
                // because WallpaperManager.FLAG_LOCK switches HyperOS 3.0 back to template mode)
                val hasCustomLockscreen = ThemeComponent.LOCKSCREEN in selectedComponents &&
                    stagedEntries.any { it.equals("lockscreen", ignoreCase = true) }

                if (ThemeComponent.WALLPAPER in selectedComponents && extractedWallpapers.isNotEmpty()) {
                    report(5, "Застосування шпалер", "Встановлення шпалер системи...")
                    applyWallpapers(extractedWallpapers, hasCustomLockscreen) { report(5, "Застосування шпалер", it) }
                } else {
                    report(5, "Застосування шпалер", "Пропущено (компонент не обрано)")
                }

                // Step 6: Permissions, SELinux, active marker, MAML lockscreen activation, native live reload
                report(6, "Фіналізація та оновлення", "Виставлення прав і SELinux...")
                val marker = ActiveThemeMarker(
                    title = theme.title,
                    author = theme.author,
                    version = theme.version,
                    sha256 = theme.sha256,
                    appliedAtMs = System.currentTimeMillis(),
                    components = selectedComponents.map { it.id }.sorted(),
                )
                val finalizeCmd = buildString {
                    append("set -e; ")
                    append("printf '%s' ${RootShell.shellQuote(marker.toJson())} > ${BackupManager.ACTIVE_MARKER}; ")
                    append(BackupManager.fixPermissionsAndSelinuxCommand())
                }
                val finRes = RootShell.execBlocking(finalizeCmd, timeoutSec = 30)
                if (!finRes.isSuccess) {
                    throw IllegalStateException("Помилка прав/SELinux: ${finRes.stderr.ifBlank { finRes.stdout }}")
                }

                if (hasCustomLockscreen) {
                    report(6, "Фіналізація та оновлення", "Активація MAML екрану блокування...")
                    MiuiLockscreenBridge.activateMamlLockscreen(
                        context = context,
                        lockWallpaperSourcePath = "${BackupManager.THEME_DIR}/lock_wallpaper",
                    )
                        .onSuccess { report(6, "Фіналізація та оновлення", it) }
                        .onFailure { report(6, "Фіналізація та оновлення", "MAML bridge: ${it.message}") }
                }

                val flagNames = ThemeComponent.collectMiuiFlagNames(selectedComponents)
                report(6, "Фіналізація та оновлення", "Живе оновлення інтерфейсу...")
                triggerLiveReload(apkPath, flagNames) { report(6, "Фіналізація та оновлення", it) }

                if (ThemeComponent.BOOT_ANIMATION in selectedComponents) {
                    report(6, "Готово", "Бут-анімація запрацює після наступного перезавантаження.")
                } else {
                    report(6, "Готово", "Тему «${theme.title}» успішно застосовано!")
                }
            } finally {
                appStageDir.deleteRecursively()
                RootShell.execBlocking("rm -rf $rootStageDir")
            }
        }
    }

    suspend fun readActiveTheme(): ActiveThemeMarker? = withContext(Dispatchers.IO) {
        val res = RootShell.execBlocking("cat ${BackupManager.ACTIVE_MARKER} 2>/dev/null")
        if (!res.isSuccess || res.stdout.isBlank()) return@withContext null
        ActiveThemeMarker.fromJson(res.stdout)
    }

    suspend fun getSystemHealth(): SystemHealth = withContext(Dispatchers.IO) {
        val hasRoot = RootShell.hasRoot()
        val hyperOs = readProp("ro.build.version.incremental").ifBlank { readProp("ro.mi.os.version.name") }
        val product = readProp("ro.product.device").ifBlank { Build.DEVICE }
        val selinux = if (hasRoot) {
            RootShell.execBlocking("stat -c '%C' ${BackupManager.THEME_DIR} 2>/dev/null").stdout.trim()
                .ifBlank { "невідомо" }
        } else {
            "немає root"
        }
        val activeTheme = if (hasRoot) readActiveTheme() else null
        val backupCount = if (hasRoot) BackupManager.listBackups().size else 0

        SystemHealth(
            deviceModel = Build.MODEL,
            productName = product,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            hyperOsVersion = hyperOs.ifBlank { "HyperOS" },
            hasRoot = hasRoot,
            themeDirSelinux = selinux,
            activeTheme = activeTheme,
            backupCount = backupCount,
        )
    }

    private fun buildInstallCommand(
        selected: Set<ThemeComponent>,
        stagedEntries: List<String>,
    ): String {
        val themeDir = BackupManager.THEME_DIR
        val cmd = StringBuilder("set -e; mkdir -p $themeDir $themeDir/fonts $themeDir/boots $themeDir/rights; ")

        if (ThemeComponent.ICONS in selected) {
            cmd.append("rm -f $themeDir/icons; ")
        }
        if (ThemeComponent.STATUSBAR in selected) {
            cmd.append("rm -f $themeDir/com.android.systemui $themeDir/miui.systemui.plugin; ")
        }
        if (ThemeComponent.LOCKSCREEN in selected) {
            cmd.append("rm -f $themeDir/lockscreen $themeDir/clock_* $themeDir/config.config; ")
        }
        if (ThemeComponent.FONTS in selected) {
            cmd.append("rm -f $themeDir/fonts/*; ")
        }
        if (ThemeComponent.AOD in selected) {
            cmd.append("rm -f $themeDir/aod $themeDir/com.miui.aod; ")
        }
        if (ThemeComponent.LAUNCHER in selected) {
            cmd.append("rm -f $themeDir/com.miui.home $themeDir/com.miui.fliphome; ")
        }
        if (ThemeComponent.BOOT_ANIMATION in selected) {
            cmd.append("rm -f $themeDir/boots/bootanimation.zip; ")
        }
        if (ThemeComponent.SYSTEM_APPS in selected) {
            cmd.append(
                "find $themeDir -maxdepth 1 -type f " +
                    "\\( -name 'framework-*' -o -name 'com.*' -o -name 'org.*' -o -name 'miui.*' \\) " +
                    "! -name 'com.android.systemui' ! -name 'miui.systemui.plugin' " +
                    "! -name 'com.miui.home' ! -name 'com.miui.fliphome' " +
                    "! -name 'com.miui.aod' -delete; "
            )
        }

        for (entry in stagedEntries) {
            // Skip wallpaper/* images (handled by WallpaperManager + lock_wallpaper below)
            if (entry.lowercase().startsWith("wallpaper/")) continue
            val destEntry = if (entry.equals("bootanimation.zip", ignoreCase = true)) {
                "boots/bootanimation.zip"
            } else {
                entry
            }
            val src = RootShell.shellQuote("$rootStageDir/$entry")
            val dst = RootShell.shellQuote("$themeDir/$destEntry")
            val dstDir = RootShell.shellQuote("$themeDir/${destEntry.substringBeforeLast('/', "")}")
            if (destEntry.contains('/')) {
                cmd.append("mkdir -p $dstDir; ")
            }
            cmd.append("cp -f $src $dst; ")
        }

        return cmd.toString()
    }

    private fun buildFontSymlinkCommand(primaryFontName: String): String {
        val fontsDir = "${BackupManager.THEME_DIR}/fonts"
        val qPrimary = RootShell.shellQuote("$fontsDir/$primaryFontName")
        val aliases = listOf(
            "Miui-Regular.ttf",
            "Miui-Bold.ttf",
            "MiuiEx-Regular.ttf",
            "MiuiEx-Bold.ttf",
            "MiuiEx-Light.ttf",
            "Roboto-Regular.ttf",
            "Roboto-Italic.ttf",
            "Roboto-Bold.ttf",
            "Roboto-BoldItalic.ttf",
            "Roboto-Light.ttf",
            "Roboto-LightItalic.ttf",
            "Roboto-Medium.ttf",
            "Roboto-MediumItalic.ttf",
            "Roboto-Black.ttf",
            "Roboto-BlackItalic.ttf",
            "Roboto-Thin.ttf",
            "Roboto-ThinItalic.ttf",
        )
        return buildString {
            append("set -e; ")
            for (alias in aliases) {
                val qAlias = RootShell.shellQuote("$fontsDir/$alias")
                append("[ -e $qAlias ] || ln -s $qPrimary $qAlias; ")
            }
        }
    }

    private fun applyWallpapers(
        extractedWallpapers: Map<String, File>,
        hasCustomLockscreen: Boolean,
        onLog: (String) -> Unit,
    ) {
        val wm = WallpaperManager.getInstance(context)
        val homeEntry = extractedWallpapers.entries.firstOrNull { "default_wallpaper" in it.key }
        val lockEntry = extractedWallpapers.entries.firstOrNull { "default_lock_wallpaper" in it.key }

        homeEntry?.value?.let { file ->
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            if (bitmap != null) {
                wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_SYSTEM)
                bitmap.recycle()
                onLog("Шпалери робочого столу оновлено.")
            }
        }

        lockEntry?.value?.let { file ->
            val qSrc = RootShell.shellQuote(file.absolutePath)
            RootShell.execBlocking("cp -f $qSrc ${BackupManager.THEME_DIR}/lock_wallpaper")
            if (!hasCustomLockscreen) {
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                if (bitmap != null) {
                    wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
                    bitmap.recycle()
                    onLog("Шпалери екрану блокування оновлено.")
                }
            } else {
                onLog("Шпалери блокування збережено для MAML lockscreen (без FLAG_LOCK).")
            }
        }
    }

    private fun shouldBeNestedZip(entryName: String): Boolean {
        val lower = entryName.lowercase()
        return lower == "icons" ||
            lower == "lockscreen" ||
            lower == "miui.systemui.plugin" ||
            lower == "boots/bootanimation.zip" ||
            lower == "bootanimation.zip" ||
            lower == "aod" ||
            lower == "framework-res" ||
            lower == "framework-miui-res" ||
            (!lower.contains('/') && (lower.startsWith("com.") || lower.startsWith("org.")))
    }

    private fun hasZipMagic(file: File): Boolean {
        if (file.length() < 4) return false
        return FileInputStream(file).use { input ->
            val buf = ByteArray(4)
            input.read(buf) == 4 &&
                buf[0] == 0x50.toByte() &&
                buf[1] == 0x4B.toByte() &&
                (buf[2] == 0x03.toByte() || buf[2] == 0x05.toByte())
        }
    }

    private fun readProp(name: String): String {
        return runCatching {
            val proc = ProcessBuilder("getprop", name).start()
            proc.inputStream.bufferedReader().readText().trim()
        }.getOrDefault("")
    }

    companion object {
        fun triggerLiveReload(
            apkPath: String,
            flagNames: List<String>,
            onLog: (String) -> Unit,
        ) {
            val args = if (flagNames.isEmpty()) "ALL" else flagNames.joinToString(" ")
            val cmd = "CLASSPATH=${RootShell.shellQuote(apkPath)} app_process / com.resh.hypermtz.root.ThemeReloadMain $args"
            val res = RootShell.execBlocking(cmd, timeoutSec = 20)
            if (res.isSuccess) {
                onLog("Ресурси оновлено (${res.stdout.trim()}).")
            } else {
                onLog("Попередження live-reload: ${res.stderr.ifBlank { res.stdout }}")
            }
        }
    }
}
