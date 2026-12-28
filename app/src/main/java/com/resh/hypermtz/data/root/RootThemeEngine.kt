package com.resh.hypermtz.data.root

import android.app.WallpaperManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import com.resh.hypermtz.R
import com.resh.hypermtz.data.iconpack.IconPackApplyOptions
import com.resh.hypermtz.data.iconpack.IconPackBuildResult
import com.resh.hypermtz.data.iconpack.IconPackInfo
import com.resh.hypermtz.data.iconpack.IconPackRepository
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
            require(selectedComponents.isNotEmpty()) { context.getString(R.string.engine_err_no_components) }

            if (!RootShell.hasRoot()) {
                throw IllegalStateException(context.getString(R.string.engine_err_no_root))
            }

            // Step 1: Safety backups
            val stepBackup = context.getString(R.string.engine_step_backup)
            report(1, stepBackup, context.getString(R.string.engine_log_check_baseline))
            BackupManager.ensureBaselineBackup(context) { report(1, stepBackup, it) }.getOrThrow()
            BackupManager.createBackup(
                context = context,
                label = context.getString(R.string.engine_backup_before_theme, theme.title),
                isAuto = true,
                onLog = { report(1, stepBackup, it) },
            ).getOrThrow()

            // Step 2: Extract & validate only selected entries
            val stepExtract = context.getString(R.string.engine_step_extract)
            report(2, stepExtract, context.getString(R.string.engine_log_extracting, selectedComponents.size))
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
                                throw IllegalStateException(context.getString(R.string.engine_err_unsafe_path, entryName))
                            }
                            val entry = zip.getEntry(entryName) ?: continue
                            if (entry.isDirectory) continue

                            val outFile = File(appStageDir, entryName).canonicalFile
                            if (!outFile.toPath().startsWith(canonicalBase)) {
                                throw IllegalStateException(context.getString(R.string.engine_err_stage_escape, entryName))
                            }
                            outFile.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { input ->
                                outFile.outputStream().use { output -> input.copyTo(output) }
                            }

                            if (outFile.length() == 0L) {
                                throw IllegalStateException(context.getString(R.string.engine_err_empty_file, entryName))
                            }
                            if (shouldBeNestedZip(entryName) && !hasZipMagic(outFile)) {
                                throw IllegalStateException(context.getString(R.string.engine_err_corrupt_zip, entryName))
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
                    throw IllegalStateException(context.getString(R.string.engine_err_no_files))
                }

                report(2, stepExtract, context.getString(R.string.engine_log_validated, stagedEntries.size))

                // Copy app stage to root staging directory
                val copyStageCmd = buildString {
                    append("set -e; ")
                    append("rm -rf $rootStageDir; ")
                    append("mkdir -p $rootStageDir; ")
                    append("cp -r ${RootShell.shellQuote(appStageDir.absolutePath)}/. $rootStageDir/")
                }
                val stageRes = RootShell.execBlocking(copyStageCmd, timeoutSec = 60)
                if (!stageRes.isSuccess) {
                    throw IllegalStateException(
                        context.getString(R.string.engine_err_staging, stageRes.stderr.ifBlank { stageRes.stdout })
                    )
                }

                // Step 3: Replace only selected component categories in /data/system/theme/
                val stepInstall = context.getString(R.string.engine_step_install)
                report(3, stepInstall, context.getString(R.string.engine_log_updating))
                val installCmd = buildInstallCommand(selectedComponents, stagedEntries)
                val installRes = RootShell.execBlocking(
                    installCmd,
                    timeoutSec = 60,
                    onLine = { report(3, stepInstall, it) },
                )
                if (!installRes.isSuccess) {
                    throw IllegalStateException(
                        context.getString(R.string.engine_err_copy, installRes.stderr.ifBlank { installRes.stdout })
                    )
                }

                // Step 4: Font symlinks if FONTS selected
                val stepFonts = context.getString(R.string.engine_step_fonts)
                if (ThemeComponent.FONTS in selectedComponents && fontFileNames.isNotEmpty()) {
                    report(4, stepFonts, context.getString(R.string.engine_log_font_symlinks))
                    val primaryFont = fontFileNames.firstOrNull { it.equals("Roboto-Regular.ttf", ignoreCase = true) }
                        ?: fontFileNames.first()
                    val symlinkCmd = buildFontSymlinkCommand(primaryFont)
                    val symRes = RootShell.execBlocking(symlinkCmd, timeoutSec = 20)
                    if (!symRes.isSuccess) {
                        throw IllegalStateException(context.getString(R.string.engine_err_font_symlinks, symRes.stderr))
                    }
                    report(4, stepFonts, context.getString(R.string.engine_log_primary_font, primaryFont))
                } else {
                    report(4, stepFonts, context.getString(R.string.engine_log_skipped))
                }

                // Step 5: Wallpapers (skip FLAG_LOCK when theme provides a custom MAML lockscreen,
                // because WallpaperManager.FLAG_LOCK switches HyperOS 3.0 back to template mode)
                val hasCustomLockscreen = ThemeComponent.LOCKSCREEN in selectedComponents &&
                    stagedEntries.any { it.equals("lockscreen", ignoreCase = true) }

                val stepWallpapers = context.getString(R.string.engine_step_wallpapers)
                if (ThemeComponent.WALLPAPER in selectedComponents && extractedWallpapers.isNotEmpty()) {
                    report(5, stepWallpapers, context.getString(R.string.engine_log_wallpapers))
                    applyWallpapers(extractedWallpapers, hasCustomLockscreen) { report(5, stepWallpapers, it) }
                } else {
                    report(5, stepWallpapers, context.getString(R.string.engine_log_skipped))
                }

                // Step 6: Permissions, SELinux, active marker, MAML lockscreen activation, native live reload
                val stepFinalize = context.getString(R.string.engine_step_finalize)
                report(6, stepFinalize, context.getString(R.string.engine_log_permissions))
                val previousMarker = readActiveTheme()
                val keepIconPack = ThemeComponent.ICONS !in selectedComponents
                val marker = ActiveThemeMarker(
                    title = theme.title,
                    author = theme.author,
                    version = theme.version,
                    sha256 = theme.sha256,
                    appliedAtMs = System.currentTimeMillis(),
                    components = selectedComponents.map { it.id }.sorted(),
                    iconPackPackage = if (keepIconPack) previousMarker?.iconPackPackage else null,
                    iconPackTitle = if (keepIconPack) previousMarker?.iconPackTitle else null,
                )
                val finalizeCmd = buildString {
                    append("set -e; ")
                    append("printf '%s' ${RootShell.shellQuote(marker.toJson())} > ${BackupManager.ACTIVE_MARKER}; ")
                    append(BackupManager.fixPermissionsAndSelinuxCommand())
                }
                val finRes = RootShell.execBlocking(finalizeCmd, timeoutSec = 30)
                if (!finRes.isSuccess) {
                    throw IllegalStateException(
                        context.getString(R.string.engine_err_permissions, finRes.stderr.ifBlank { finRes.stdout })
                    )
                }

                if (hasCustomLockscreen) {
                    report(6, stepFinalize, context.getString(R.string.engine_log_maml_start))
                    MiuiLockscreenBridge.activateMamlLockscreen(
                        context = context,
                        lockWallpaperSourcePath = "${BackupManager.THEME_DIR}/lock_wallpaper",
                    )
                        .onSuccess { report(6, stepFinalize, it) }
                        .onFailure { report(6, stepFinalize, context.getString(R.string.engine_log_maml_error, it.message.orEmpty())) }
                }

                val flagNames = ThemeComponent.collectMiuiFlagNames(selectedComponents)
                report(6, stepFinalize, context.getString(R.string.engine_log_live_reload))
                triggerLiveReload(context, apkPath, flagNames) { report(6, stepFinalize, it) }

                val stepDone = context.getString(R.string.engine_step_done)
                if (ThemeComponent.BOOT_ANIMATION in selectedComponents) {
                    report(6, stepDone, context.getString(R.string.engine_log_done_boot))
                } else {
                    report(6, stepDone, context.getString(R.string.engine_log_done, theme.title))
                }
            } finally {
                appStageDir.deleteRecursively()
                RootShell.execBlocking("rm -rf $rootStageDir")
            }
        }
    }

    suspend fun applyIconPack(
        pack: IconPackInfo,
        options: IconPackApplyOptions,
        iconPackRepository: IconPackRepository,
        apkPath: String,
        onProgress: (ApplyProgress) -> Unit,
    ): Result<IconPackBuildResult> = withContext(Dispatchers.IO) {
        val totalSteps = 4
        fun report(step: Int, title: String, line: String? = null) {
            onProgress(ApplyProgress(step, totalSteps, title, line))
        }

        runCatching {
            if (!RootShell.hasRoot()) {
                throw IllegalStateException(context.getString(R.string.engine_err_no_root))
            }

            // Step 1: Safety backups
            val stepBackup = context.getString(R.string.engine_step_backup)
            report(1, stepBackup, context.getString(R.string.engine_log_check_baseline))
            BackupManager.ensureBaselineBackup(context) { report(1, stepBackup, it) }.getOrThrow()
            BackupManager.createBackup(
                context = context,
                label = context.getString(R.string.iconpack_backup_before, pack.label),
                isAuto = true,
                onLog = { report(1, stepBackup, it) },
            ).getOrThrow()

            try {
                appStageDir.deleteRecursively()
                appStageDir.mkdirs()

                // Step 2: Build HyperOS icons ZIP module from Play Store icon pack
                val stepBuild = context.getString(R.string.iconpack_step_build)
                report(2, stepBuild, context.getString(R.string.iconpack_log_building, pack.label))
                val stagedIconsFile = File(appStageDir, "icons")
                val buildResult = iconPackRepository.buildIconsModuleZip(
                    pack = pack,
                    options = options,
                    outputZipFile = stagedIconsFile,
                    onLog = { report(2, stepBuild, it) },
                )

                if (!stagedIconsFile.exists() || stagedIconsFile.length() == 0L || !hasZipMagic(stagedIconsFile)) {
                    throw IllegalStateException(context.getString(R.string.engine_err_corrupt_zip, "icons"))
                }

                // Step 3: Atomically install ONLY /data/system/theme/icons
                val stepInstall = context.getString(R.string.iconpack_step_install)
                report(3, stepInstall, context.getString(R.string.iconpack_log_installing))
                val themeDir = BackupManager.THEME_DIR
                val installCmd = buildString {
                    append("set -e; ")
                    append("rm -rf $rootStageDir; ")
                    append("mkdir -p $rootStageDir $themeDir $themeDir/fonts $themeDir/boots $themeDir/rights; ")
                    append("cp -f ${RootShell.shellQuote(stagedIconsFile.absolutePath)} $rootStageDir/icons; ")
                    append("rm -f $themeDir/icons; ")
                    append("cp -f $rootStageDir/icons $themeDir/icons")
                }
                val installRes = RootShell.execBlocking(installCmd, timeoutSec = 45)
                if (!installRes.isSuccess) {
                    throw IllegalStateException(
                        context.getString(R.string.engine_err_copy, installRes.stderr.ifBlank { installRes.stdout })
                    )
                }

                // Step 4: Update active marker, permissions/SELinux, and live reload icons
                val stepFinalize = context.getString(R.string.engine_step_finalize)
                report(4, stepFinalize, context.getString(R.string.engine_log_permissions))
                val previous = readActiveTheme()
                val updatedComponents = ((previous?.components.orEmpty()) + ThemeComponent.ICONS.id)
                    .distinct()
                    .sorted()
                val marker = ActiveThemeMarker(
                    title = previous?.title ?: pack.label,
                    author = previous?.author ?: pack.packageName,
                    version = previous?.version ?: pack.versionName,
                    sha256 = previous?.sha256 ?: "iconpack:${pack.packageName}",
                    appliedAtMs = System.currentTimeMillis(),
                    components = updatedComponents,
                    iconPackPackage = pack.packageName,
                    iconPackTitle = pack.label,
                )
                val finalizeCmd = buildString {
                    append("set -e; ")
                    append("printf '%s' ${RootShell.shellQuote(marker.toJson())} > ${BackupManager.ACTIVE_MARKER}; ")
                    append(BackupManager.fixPermissionsAndSelinuxCommand())
                }
                val finRes = RootShell.execBlocking(finalizeCmd, timeoutSec = 30)
                if (!finRes.isSuccess) {
                    throw IllegalStateException(
                        context.getString(R.string.engine_err_permissions, finRes.stderr.ifBlank { finRes.stdout })
                    )
                }

                report(4, stepFinalize, context.getString(R.string.engine_log_live_reload))
                triggerLiveReload(context, apkPath, ThemeComponent.ICONS.miuiFlagNames) {
                    report(4, stepFinalize, it)
                }

                report(
                    4,
                    context.getString(R.string.engine_step_done),
                    context.getString(R.string.iconpack_log_done, pack.label, buildResult.totalWritten),
                )
                buildResult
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
                .ifBlank { context.getString(R.string.status_unknown) }
        } else {
            context.getString(R.string.status_no_root)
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
                onLog(context.getString(R.string.engine_log_home_wallpaper))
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
                    onLog(context.getString(R.string.engine_log_lock_wallpaper))
                }
            } else {
                onLog(context.getString(R.string.engine_log_lock_wallpaper_maml))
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
            context: Context,
            apkPath: String,
            flagNames: List<String>,
            onLog: (String) -> Unit,
        ) {
            val args = if (flagNames.isEmpty()) "ALL" else flagNames.joinToString(" ")
            val cmd = "CLASSPATH=${RootShell.shellQuote(apkPath)} app_process / com.resh.hypermtz.root.ThemeReloadMain $args"
            val res = RootShell.execBlocking(cmd, timeoutSec = 20)
            if (res.isSuccess) {
                onLog(context.getString(R.string.engine_log_reload_ok, res.stdout.trim()))
            } else {
                onLog(context.getString(R.string.engine_log_reload_warn, res.stderr.ifBlank { res.stdout }))
            }
        }
    }
}
