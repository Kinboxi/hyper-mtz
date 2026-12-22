package com.resh.hypermtz.data.root

import android.content.Context
import com.resh.hypermtz.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupSnapshot(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val sizeBytes: Long,
    val isAuto: Boolean,
    val isBaseline: Boolean,
)

object BackupManager {

    const val BACKUP_DIR = "/data/adb/hypermtz-backups"
    const val THEME_DIR = "/data/system/theme"
    const val ALLOW_RESET_FLAG = "/data/system/theme/.hypermtz_allow_reset"
    const val ACTIVE_MARKER = "/data/system/theme/.hypermtz_active"
    const val BASELINE_ID = "initial_baseline"
    const val DEFAULT_MAX_AUTO_BACKUPS = 5

    private val SAFE_ID = Regex("""^[a-zA-Z0-9_\-]+$""")

    /**
     * Returns the auto-backups that should be deleted to keep at most [maxAutoBackups]
     * newest auto-backups. Baseline and manual backups are never pruned.
     */
    fun selectBackupsToPrune(
        snapshots: List<BackupSnapshot>,
        maxAutoBackups: Int = DEFAULT_MAX_AUTO_BACKUPS,
    ): List<BackupSnapshot> {
        if (maxAutoBackups < 0) return emptyList()
        return snapshots
            .filter { it.isAuto && !it.isBaseline }
            .sortedByDescending { it.timestampMs }
            .drop(maxAutoBackups)
    }

    suspend fun ensureBaselineBackup(context: Context, onLog: ((String) -> Unit)? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val check = RootShell.execBlocking("[ -f $BACKUP_DIR/$BASELINE_ID.tar ]")
            if (check.isSuccess) return@withContext Result.success(Unit)
            createBackup(
                context = context,
                label = context.getString(R.string.backup_baseline_label),
                isAuto = false,
                isBaseline = true,
                onLog = onLog,
            ).map { }
        }

    suspend fun createBackup(
        context: Context,
        label: String,
        isAuto: Boolean,
        isBaseline: Boolean = false,
        onLog: ((String) -> Unit)? = null,
    ): Result<BackupSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val now = System.currentTimeMillis()
            val id = if (isBaseline) {
                BASELINE_ID
            } else {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
                val prefix = if (isAuto) "auto" else "manual"
                "${prefix}_$stamp"
            }

            val tarPath = "$BACKUP_DIR/$id.tar"
            val metaPath = "$BACKUP_DIR/$id.json"

            onLog?.invoke(context.getString(R.string.backup_log_creating, label))
            val cmd = buildString {
                append("set -e; ")
                append("mkdir -p $BACKUP_DIR && chmod 700 $BACKUP_DIR; ")
                append("tar -cf ${RootShell.shellQuote(tarPath)} -C /data/system theme; ")
                append("chmod 600 ${RootShell.shellQuote(tarPath)}; ")
                append("stat -c %s ${RootShell.shellQuote(tarPath)}")
            }
            val tarRes = RootShell.execBlocking(cmd, timeoutSec = 60)
            if (!tarRes.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.backup_err_tar, tarRes.stderr.ifBlank { tarRes.stdout })
                )
            }

            val sizeBytes = tarRes.stdout.lines().lastOrNull()?.trim()?.toLongOrNull() ?: 0L
            val snapshot = BackupSnapshot(
                id = id,
                label = label,
                timestampMs = now,
                sizeBytes = sizeBytes,
                isAuto = isAuto,
                isBaseline = isBaseline,
            )

            val json = JSONObject().apply {
                put("id", snapshot.id)
                put("label", snapshot.label)
                put("timestampMs", snapshot.timestampMs)
                put("sizeBytes", snapshot.sizeBytes)
                put("isAuto", snapshot.isAuto)
                put("isBaseline", snapshot.isBaseline)
            }.toString(2)

            val metaRes = RootShell.execBlocking(
                "set -e; printf '%s' ${RootShell.shellQuote(json)} > ${RootShell.shellQuote(metaPath)} && chmod 600 ${RootShell.shellQuote(metaPath)}"
            )
            if (!metaRes.isSuccess) {
                throw IllegalStateException(context.getString(R.string.backup_err_meta, metaRes.stderr))
            }

            if (isAuto && !isBaseline) {
                pruneExcessAutoBackups(context)
            }

            onLog?.invoke(context.getString(R.string.backup_log_saved, formatBytes(sizeBytes)))
            snapshot
        }
    }

    suspend fun listBackups(): List<BackupSnapshot> = withContext(Dispatchers.IO) {
        val listRes = RootShell.execBlocking(
            "for f in $BACKUP_DIR/*.json; do [ -f \"\$f\" ] || continue; cat \"\$f\"; echo ''; echo '---HYPERMTZ_SPLIT---'; done"
        )
        if (!listRes.isSuccess || listRes.stdout.isBlank()) return@withContext emptyList()

        listRes.stdout.split("---HYPERMTZ_SPLIT---")
            .mapNotNull { chunk -> parseSnapshotJson(chunk.trim()) }
            .sortedWith(compareByDescending<BackupSnapshot> { it.isBaseline }.thenByDescending { it.timestampMs })
    }

    suspend fun deleteBackup(context: Context, id: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(SAFE_ID.matches(id)) { context.getString(R.string.backup_err_invalid_id, id) }
            val tarPath = RootShell.shellQuote("$BACKUP_DIR/$id.tar")
            val metaPath = RootShell.shellQuote("$BACKUP_DIR/$id.json")
            val res = RootShell.execBlocking("rm -f $tarPath $metaPath")
            if (!res.isSuccess) {
                throw IllegalStateException(res.stderr.ifBlank { context.getString(R.string.backup_err_delete) })
            }
        }
    }

    suspend fun restoreBackup(
        context: Context,
        id: String,
        apkPath: String,
        onLog: (String) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(SAFE_ID.matches(id)) { context.getString(R.string.backup_err_invalid_id, id) }
            val tarPath = "$BACKUP_DIR/$id.tar"
            val qTar = RootShell.shellQuote(tarPath)

            onLog(context.getString(R.string.backup_log_verifying))
            val verify = RootShell.execBlocking("tar -tf $qTar >/dev/null", timeoutSec = 30)
            if (!verify.isSuccess) {
                throw IllegalStateException(context.getString(R.string.backup_err_corrupt, verify.stderr))
            }

            onLog(context.getString(R.string.backup_log_restoring))
            val restoreCmd = buildString {
                append("set -e; ")
                append("mkdir -p $THEME_DIR; ")
                append("touch $ALLOW_RESET_FLAG; ")
                append("trap 'rm -f $ALLOW_RESET_FLAG' EXIT; ")
                append("find $THEME_DIR -mindepth 1 -maxdepth 1 ! -name '.runtime' ! -name '.hypermtz_allow_reset' -exec rm -rf {} +; ")
                append("tar -xf $qTar -C /data/system; ")
                append(fixPermissionsAndSelinuxCommand())
            }
            val restoreRes = RootShell.execBlocking(restoreCmd, timeoutSec = 60, onLine = onLog)
            if (!restoreRes.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.backup_err_restore, restoreRes.stderr.ifBlank { restoreRes.stdout })
                )
            }

            onLog(context.getString(R.string.backup_log_reloading))
            RootThemeEngine.triggerLiveReload(context, apkPath, emptyList(), onLog)
            onLog(context.getString(R.string.backup_log_restored))
        }
    }

    suspend fun resetToDefault(
        context: Context,
        apkPath: String,
        onLog: (String) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            createBackup(
                context = context,
                label = context.getString(R.string.backup_reset_auto_label),
                isAuto = true,
                onLog = onLog,
            ).getOrThrow()

            onLog(context.getString(R.string.backup_log_clearing))
            val cmd = buildString {
                append("set -e; ")
                append("mkdir -p $THEME_DIR; ")
                append("touch $ALLOW_RESET_FLAG; ")
                append("trap 'rm -f $ALLOW_RESET_FLAG' EXIT; ")
                append("find $THEME_DIR -mindepth 1 -maxdepth 1 ")
                append("! -name '.runtime' ")
                append("! -name 'compatibility-v12' ")
                append("! -name 'rights' ")
                append("! -name '.hypermtz_allow_reset' ")
                append("-exec rm -rf {} +; ")
                append("mkdir -p $THEME_DIR/fonts $THEME_DIR/boots $THEME_DIR/rights; ")
                append("rm -f $THEME_DIR/fonts/* $THEME_DIR/boots/bootanimation.zip $THEME_DIR/lock_wallpaper $ACTIVE_MARKER; ")
                append("settings put secure flag_lock_wallpaper_type image >/dev/null 2>&1 || true; ")
                append(fixPermissionsAndSelinuxCommand())
            }
            val res = RootShell.execBlocking(cmd, timeoutSec = 45, onLine = onLog)
            if (!res.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.backup_err_reset, res.stderr.ifBlank { res.stdout })
                )
            }

            onLog(context.getString(R.string.backup_log_reloading))
            RootThemeEngine.triggerLiveReload(context, apkPath, emptyList(), onLog)
            onLog(context.getString(R.string.backup_log_reset_done))
        }
    }

    fun fixPermissionsAndSelinuxCommand(): String {
        return buildString {
            append("chown -R system_theme:system_theme $THEME_DIR; ")
            append("find $THEME_DIR -mindepth 1 -type d -exec chmod 775 {} +; ")
            append("find $THEME_DIR -mindepth 1 -type f -exec chmod 664 {} +; ")
            append("[ -d $THEME_DIR/.runtime ] && chmod 700 $THEME_DIR/.runtime || true; ")
            append("chcon -R u:object_r:theme_data_file:s0 $THEME_DIR; ")
            append("restorecon -R $THEME_DIR >/dev/null 2>&1 || true")
        }
    }

    private suspend fun pruneExcessAutoBackups(context: Context) {
        val toDelete = selectBackupsToPrune(listBackups())
        for (snap in toDelete) {
            deleteBackup(context, snap.id)
        }
    }

    private fun parseSnapshotJson(raw: String): BackupSnapshot? {
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            BackupSnapshot(
                id = obj.getString("id"),
                label = obj.optString("label", obj.getString("id")),
                timestampMs = obj.optLong("timestampMs", 0L),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                isAuto = obj.optBoolean("isAuto", false),
                isBaseline = obj.optBoolean("isBaseline", false),
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
