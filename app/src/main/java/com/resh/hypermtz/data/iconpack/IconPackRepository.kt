package com.resh.hypermtz.data.iconpack

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.Drawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class IconPackRepository(private val context: Context) {

    private val previewCacheRoot = File(context.cacheDir, "iconpack_previews")

    private data class InstalledLauncherApp(
        val packageName: String,
        val activityName: String,
        val label: String,
    )

    suspend fun loadInstalledIconPacks(): List<IconPackInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val discoveredPackages = discoverIconPackPackages(pm)
        if (discoveredPackages.isEmpty()) return@withContext emptyList()

        val installedApps = queryInstalledLauncherApps(pm)
        val installedByPackage = installedApps.groupBy { it.packageName }

        val packs = mutableListOf<IconPackInfo>()
        for (pkg in discoveredPackages) {
            runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                val pkgInfo = pm.getPackageInfo(pkg, 0)
                val label = pm.getApplicationLabel(appInfo)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: pkg
                val version = pkgInfo.versionName?.trim().takeUnless { it.isNullOrBlank() } ?: "1.0"
                val packRes = pm.getResourcesForApplication(pkg)
                val filter = loadAppFilter(packRes, pkg)
                if (filter.totalEntries == 0) return@runCatching

                val matchedDrawables = LinkedHashMap<String, String>() // installedPkg -> drawableName
                for ((appPkg, activities) in installedByPackage) {
                    var matched: String? = null
                    for (act in activities) {
                        matched = AppFilterParser.resolveDrawableName(filter, appPkg, act.activityName)
                        if (matched != null) break
                    }
                    if (matched != null && resolveDrawableId(packRes, pkg, matched) != 0) {
                        matchedDrawables[appPkg] = matched
                    }
                }

                val packCacheDir = File(previewCacheRoot, "${pkg}_${pkgInfo.longVersionCode}")
                val packIconFile = cachePackLogo(pm, pkg, packCacheDir)
                val previewPaths = cachePreviewIcons(
                    packRes = packRes,
                    packPkg = pkg,
                    preferredDrawables = matchedDrawables.values.distinct(),
                    fallbackDrawables = filter.packageToDrawable.values.distinct(),
                    targetDir = packCacheDir,
                    maxCount = MAX_PREVIEW_ICONS,
                )

                packs.add(
                    IconPackInfo(
                        packageName = pkg,
                        label = label,
                        versionName = version,
                        packIconPath = packIconFile?.absolutePath,
                        previewIconPaths = previewPaths,
                        totalMappedIcons = filter.totalEntries,
                        matchedInstalledCount = matchedDrawables.size,
                        totalInstalledCount = installedByPackage.size,
                        supportsMasking = filter.supportsMasking,
                    )
                )
            }
        }

        packs.sortedWith(
            compareByDescending<IconPackInfo> { it.matchedInstalledCount }
                .thenBy { it.label.lowercase() }
        )
    }

    /**
     * Builds a HyperOS-compatible `icons` ZIP module at [outputZipFile] containing
     * `res/drawable-xxhdpi/<packageName>.png` entries for every matched installed app.
     */
    suspend fun buildIconsModuleZip(
        pack: IconPackInfo,
        options: IconPackApplyOptions,
        outputZipFile: File,
        onLog: (String) -> Unit,
    ): IconPackBuildResult = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packRes = pm.getResourcesForApplication(pack.packageName)
        val filter = loadAppFilter(packRes, pack.packageName)
        require(filter.totalEntries > 0) { "Icon pack has no readable appfilter.xml entries." }

        val installedApps = queryInstalledLauncherApps(pm)
        val installedByPackage = installedApps.groupBy { it.packageName }
        val iconSize = options.iconSizePx.coerceIn(128, 384)

        val maskResources = if (options.maskUnthemedApps && filter.supportsMasking) {
            loadMaskBitmaps(packRes, pack.packageName, filter, iconSize)
        } else {
            null
        }

        outputZipFile.parentFile?.mkdirs()
        if (outputZipFile.exists()) outputZipFile.delete()

        var themedCount = 0
        var maskedCount = 0
        val writtenEntries = HashSet<String>()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile))).use { zos ->
            // 1. Write matched installed launchable apps
            for ((appPkg, activities) in installedByPackage) {
                var matchedDrawableName: String? = null
                for (act in activities) {
                    matchedDrawableName = AppFilterParser.resolveDrawableName(filter, appPkg, act.activityName)
                    if (matchedDrawableName != null) break
                }

                if (matchedDrawableName != null) {
                    val bmp = loadPackBitmap(packRes, pack.packageName, matchedDrawableName, iconSize)
                    if (bmp != null) {
                        val entryPath = "res/drawable-xxhdpi/$appPkg.png"
                        writePngZipEntry(zos, entryPath, bmp)
                        writtenEntries.add(entryPath)
                        bmp.recycle()
                        themedCount++
                        continue
                    }
                }

                // Optional mask compositing for unthemed launchable apps
                if (maskResources != null) {
                    val stockDrawable = runCatching { pm.getApplicationIcon(appPkg) }.getOrNull()
                    if (stockDrawable != null) {
                        val composed = composeMaskedIcon(stockDrawable, maskResources, iconSize, filter.scale, appPkg.hashCode())
                        val entryPath = "res/drawable-xxhdpi/$appPkg.png"
                        writePngZipEntry(zos, entryPath, composed)
                        writtenEntries.add(entryPath)
                        composed.recycle()
                        maskedCount++
                    }
                }
            }

            // 2. Also cover non-launcher system packages (e.g. Settings/Dialer aliases) present on device
            val allInstalledPkgs = runCatching {
                pm.getInstalledPackages(0).mapTo(HashSet()) { it.packageName }
            }.getOrDefault(emptySet())

            for ((mappedPkg, drawableName) in filter.packageToDrawable) {
                if (mappedPkg !in allInstalledPkgs) continue
                val entryPath = "res/drawable-xxhdpi/$mappedPkg.png"
                if (entryPath in writtenEntries) continue
                val bmp = loadPackBitmap(packRes, pack.packageName, drawableName, iconSize) ?: continue
                writePngZipEntry(zos, entryPath, bmp)
                writtenEntries.add(entryPath)
                bmp.recycle()
                themedCount++
            }
        }

        maskResources?.recycle()

        onLog("Packed $themedCount themed icons" + if (maskedCount > 0) " + $maskedCount masked icons" else "")
        require(themedCount + maskedCount > 0) {
            "No matching icons could be exported from ${pack.label}."
        }

        IconPackBuildResult(
            iconsZipFile = outputZipFile,
            themedCount = themedCount,
            maskedCount = maskedCount,
        )
    }

    fun clearPreviewCache(): Long {
        if (!previewCacheRoot.exists()) return 0L
        val freed = previewCacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        previewCacheRoot.deleteRecursively()
        return freed
    }

    private fun discoverIconPackPackages(pm: PackageManager): List<String> {
        val found = LinkedHashSet<String>()
        for (action in ICON_PACK_ACTIONS) {
            val intent = Intent(action)
            val resolved = runCatching {
                pm.queryIntentActivities(intent, PackageManager.GET_META_DATA)
            }.getOrDefault(emptyList())
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                if (pkg != context.packageName) {
                    found.add(pkg)
                }
            }
        }
        return found.toList()
    }

    private fun queryInstalledLauncherApps(pm: PackageManager): List<InstalledLauncherApp> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
        return resolved.mapNotNull { info ->
            val act = info.activityInfo ?: return@mapNotNull null
            InstalledLauncherApp(
                packageName = act.packageName,
                activityName = act.name,
                label = info.loadLabel(pm)?.toString().orEmpty(),
            )
        }
    }

    private fun loadAppFilter(packRes: Resources, packPkg: String): ParsedAppFilter {
        // 1. Compiled res/xml/appfilter.xml (most common in Play Store packs)
        val xmlResId = packRes.getIdentifier("appfilter", "xml", packPkg)
        if (xmlResId != 0) {
            val parsed = runCatching {
                packRes.getXml(xmlResId).use { parser ->
                    AppFilterParser.parsePullParser(parser)
                }
            }.getOrNull()
            if (parsed != null && parsed.totalEntries > 0) return parsed
        }

        // 2. Raw assets/appfilter.xml
        val assetParsed = runCatching {
            packRes.assets.open("appfilter.xml").use { stream ->
                AppFilterParser.parseStream(stream)
            }
        }.getOrNull()
        if (assetParsed != null && assetParsed.totalEntries > 0) return assetParsed

        // 3. Raw res/raw/appfilter.xml
        val rawResId = packRes.getIdentifier("appfilter", "raw", packPkg)
        if (rawResId != 0) {
            val rawParsed = runCatching {
                packRes.openRawResource(rawResId).use { stream ->
                    AppFilterParser.parseStream(stream)
                }
            }.getOrNull()
            if (rawParsed != null && rawParsed.totalEntries > 0) return rawParsed
        }

        return ParsedAppFilter()
    }

    private fun resolveDrawableId(packRes: Resources, packPkg: String, drawableName: String): Int {
        val id = packRes.getIdentifier(drawableName, "drawable", packPkg)
        if (id != 0) return id
        return packRes.getIdentifier(drawableName, "mipmap", packPkg)
    }

    private fun loadPackBitmap(packRes: Resources, packPkg: String, drawableName: String, sizePx: Int): Bitmap? {
        val resId = resolveDrawableId(packRes, packPkg, drawableName)
        if (resId == 0) return null
        val drawable = runCatching { packRes.getDrawable(resId, null) }.getOrNull() ?: return null
        return renderDrawableToBitmap(drawable, sizePx)
    }

    private fun renderDrawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        return bitmap
    }

    private fun cachePackLogo(pm: PackageManager, pkg: String, targetDir: File): File? {
        targetDir.mkdirs()
        val outFile = File(targetDir, "_pack_logo.png")
        if (outFile.exists() && outFile.length() > 0L) return outFile
        val drawable = runCatching { pm.getApplicationIcon(pkg) }.getOrNull() ?: return null
        val bmp = renderDrawableToBitmap(drawable, PREVIEW_ICON_PX)
        return runCatching {
            FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            outFile
        }.getOrNull().also { bmp.recycle() }
    }

    private fun cachePreviewIcons(
        packRes: Resources,
        packPkg: String,
        preferredDrawables: List<String>,
        fallbackDrawables: List<String>,
        targetDir: File,
        maxCount: Int,
    ): List<String> {
        targetDir.mkdirs()
        val existing = (0 until maxCount)
            .map { File(targetDir, "preview_$it.png") }
            .filter { it.exists() && it.length() > 0L }
        if (existing.size >= minOf(maxCount, preferredDrawables.size + fallbackDrawables.size) && existing.isNotEmpty()) {
            return existing.map { it.absolutePath }
        }

        val candidates = (preferredDrawables + fallbackDrawables).distinct()
        val savedPaths = mutableListOf<String>()
        var idx = 0
        for (name in candidates) {
            if (idx >= maxCount) break
            val bmp = loadPackBitmap(packRes, packPkg, name, PREVIEW_ICON_PX) ?: continue
            val outFile = File(targetDir, "preview_$idx.png")
            val ok = runCatching {
                FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
            }.isSuccess
            bmp.recycle()
            if (ok) {
                savedPaths.add(outFile.absolutePath)
                idx++
            }
        }
        return savedPaths
    }

    private data class MaskBitmaps(
        val backs: List<Bitmap>,
        val mask: Bitmap?,
        val upon: Bitmap?,
    ) {
        fun recycle() {
            backs.forEach { it.recycle() }
            mask?.recycle()
            upon?.recycle()
        }
    }

    private fun loadMaskBitmaps(
        packRes: Resources,
        packPkg: String,
        filter: ParsedAppFilter,
        sizePx: Int,
    ): MaskBitmaps? {
        val backs = filter.iconBacks.mapNotNull { loadPackBitmap(packRes, packPkg, it, sizePx) }
        val mask = filter.iconMask?.let { loadPackBitmap(packRes, packPkg, it, sizePx) }
        val upon = filter.iconUpon?.let { loadPackBitmap(packRes, packPkg, it, sizePx) }
        if (backs.isEmpty() && mask == null && upon == null) return null
        return MaskBitmaps(backs = backs, mask = mask, upon = upon)
    }

    private fun composeMaskedIcon(
        stockDrawable: Drawable,
        masks: MaskBitmaps,
        sizePx: Int,
        scaleFactor: Float,
        seed: Int,
    ): Bitmap {
        val result = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Draw background if provided
        if (masks.backs.isNotEmpty()) {
            val back = masks.backs[Math.floorMod(seed, masks.backs.size)]
            canvas.drawBitmap(back, 0f, 0f, paint)
        }

        // Draw scaled original app icon
        val clampedScale = scaleFactor.coerceIn(0.55f, 1.0f)
        val innerSize = (sizePx * clampedScale).toInt().coerceAtLeast(1)
        val offset = (sizePx - innerSize) / 2f
        val appLayer = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val appCanvas = Canvas(appLayer)
        val scaledBmp = renderDrawableToBitmap(stockDrawable, innerSize)
        appCanvas.drawBitmap(scaledBmp, offset, offset, paint)
        scaledBmp.recycle()

        // Apply alpha mask if provided
        if (masks.mask != null) {
            val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            appCanvas.drawBitmap(masks.mask, 0f, 0f, maskPaint)
        }

        canvas.drawBitmap(appLayer, 0f, 0f, paint)
        appLayer.recycle()

        // Draw foreground overlay if provided
        if (masks.upon != null) {
            canvas.drawBitmap(masks.upon, 0f, 0f, paint)
        }

        return result
    }

    private fun writePngZipEntry(zos: ZipOutputStream, entryName: String, bitmap: Bitmap) {
        val baos = ByteArrayOutputStream(8192)
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val bytes = baos.toByteArray()
        val entry = ZipEntry(entryName)
        zos.putNextEntry(entry)
        zos.write(bytes)
        zos.closeEntry()
    }

    companion object {
        private const val MAX_PREVIEW_ICONS = 12
        private const val PREVIEW_ICON_PX = 128

        val ICON_PACK_ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.anddoes.launcher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.gau.go.launcherex.theme",
            "com.fede.launcher.THEME_ICONPACK",
            "com.lge.launcher2.THEME",
        )
    }
}
