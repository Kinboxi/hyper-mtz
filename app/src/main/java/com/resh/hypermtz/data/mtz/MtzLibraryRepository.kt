package com.resh.hypermtz.data.mtz

import android.content.Context
import android.net.Uri
import android.os.Process
import android.provider.OpenableColumns
import com.resh.hypermtz.R
import com.resh.hypermtz.data.root.RootShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class MtzLibraryRepository(private val context: Context) {

    val libraryDirPath: String = "/sdcard/MIUI/theme"
    private val previewCacheRoot: File = File(context.cacheDir, "previews")
    private val importedCacheDir: File = File(context.cacheDir, "imported")

    data class LibraryLoadResult(
        val themes: List<MtzThemeInfo>,
        val errors: List<String>,
    )

    suspend fun loadLibrary(): LibraryLoadResult = withContext(Dispatchers.IO) {
        val themes = mutableListOf<MtzThemeInfo>()
        val errors = mutableListOf<String>()

        for (path in listMtzPaths()) {
            val file = File(path)
            try {
                val info = withReadableFile(file) { readable ->
                    MtzParser.parseMtzFile(readable, previewCacheRoot, fallbackFileName = file.name)
                }
                themes.add(info.copy(filePath = path, displayFileName = file.name))
            } catch (t: Throwable) {
                errors.add("${file.name}: ${t.message}")
            }
        }

        val knownHashes = themes.mapTo(mutableSetOf()) { it.sha256 }
        if (importedCacheDir.exists()) {
            importedCacheDir.listFiles { f -> f.isFile && f.extension.equals("mtz", ignoreCase = true) }
                ?.forEach { file ->
                    runCatching {
                        val info = MtzParser.parseMtzFile(file, previewCacheRoot)
                        if (info.sha256 !in knownHashes) {
                            themes.add(info)
                            knownHashes.add(info.sha256)
                        }
                    }
                }
        }

        LibraryLoadResult(
            themes = themes.sortedByDescending { it.lastModifiedMs },
            errors = errors,
        )
    }

    suspend fun importFromUri(uri: Uri, saveToLibrary: Boolean): Result<MtzThemeInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = sanitizeFileName(queryDisplayName(uri) ?: "imported_theme.mtz")
                if (!importedCacheDir.exists()) importedCacheDir.mkdirs()

                val tempTarget = File(importedCacheDir, "$safeName.part")
                val targetCache = File(importedCacheDir, safeName)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempTarget.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw InvalidMtzException(context.getString(R.string.repo_err_open))

                    val parsed = MtzParser.parseMtzFile(tempTarget, previewCacheRoot)
                    if (targetCache.exists()) targetCache.delete()
                    if (!tempTarget.renameTo(targetCache)) {
                        tempTarget.copyTo(targetCache, overwrite = true)
                        tempTarget.delete()
                    }

                    if (saveToLibrary) {
                        val destPath = "$libraryDirPath/$safeName"
                        val qSrc = RootShell.shellQuote(targetCache.absolutePath)
                        val qDst = RootShell.shellQuote(destPath)
                        val res = RootShell.exec(
                            "set -e; mkdir -p $libraryDirPath; cp $qSrc $qDst; chmod 660 $qDst"
                        )
                        if (res.isSuccess) {
                            targetCache.delete()
                            return@runCatching parsed.copy(filePath = destPath, displayFileName = safeName)
                        }
                    }

                    parsed.copy(filePath = targetCache.absolutePath, displayFileName = safeName)
                } finally {
                    if (tempTarget.exists()) tempTarget.delete()
                }
            }
        }

    /**
     * Reads [file] directly when possible. If root access is needed, copies it to a single
     * temporary file for the duration of [block] and deletes it in finally.
     */
    suspend fun <T> withReadableFile(file: File, block: (File) -> T): T = withContext(Dispatchers.IO) {
        if (file.canRead() && file.length() > 0L) {
            return@withContext block(file)
        }

        val tmpFile = File(context.cacheDir, "tmp_parse.mtz")
        val qSrc = RootShell.shellQuote(file.absolutePath)
        val qDst = RootShell.shellQuote(tmpFile.absolutePath)
        val uid = Process.myUid()
        val res = RootShell.execBlocking(
            "set -e; cp $qSrc $qDst; chown $uid:$uid $qDst; chmod 600 $qDst"
        )
        if (!res.isSuccess || !tmpFile.exists()) {
            tmpFile.delete()
            throw InvalidMtzException(context.getString(R.string.repo_err_access, file.name))
        }
        try {
            block(tmpFile)
        } finally {
            tmpFile.delete()
        }
    }

    fun clearCache(): Long {
        val freed = directorySizeBytes(previewCacheRoot) + directorySizeBytes(importedCacheDir)
        previewCacheRoot.deleteRecursively()
        importedCacheDir.deleteRecursively()
        return freed
    }

    private fun listMtzPaths(): List<String> {
        val direct = File(libraryDirPath)
            .takeIf { it.exists() && it.canRead() }
            ?.listFiles { f -> f.isFile && f.extension.equals("mtz", ignoreCase = true) }
            ?.map { it.absolutePath }

        if (!direct.isNullOrEmpty()) return direct.sorted()

        val rootRes = RootShell.execBlocking(
            "find $libraryDirPath -maxdepth 1 -type f -iname '*.mtz' 2>/dev/null | sort"
        )
        if (!rootRes.isSuccess) return emptyList()
        return rootRes.stdout.lines().map(String::trim).filter { it.isNotEmpty() }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[^\p{L}\p{N}._\- ]"""), "_")
            .trim()
            .ifBlank { "theme.mtz" }
        return if (base.lowercase().endsWith(".mtz")) base else "$base.mtz"
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
