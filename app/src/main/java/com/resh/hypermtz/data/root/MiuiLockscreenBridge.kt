package com.resh.hypermtz.data.root

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.IBinder
import android.os.Parcel
import com.resh.hypermtz.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.coroutines.resume

/**
 * Switches HyperOS 3.0's lockscreen wallpaper mode to "maml" via the official
 * com.miui.miwallpaper/.server.MiuiWallPaperControllerService Binder interface
 * (TRANSACTION_setMiuiWallpaper = 2), then commits the returned lock wallpaper
 * target path so MiuiWallpaperManagerService persists type="maml" in lock.xml
 * and notifies MiuiSystemUI to show AwesomeLockScreenContainer.
 */
object MiuiLockscreenBridge {

    private const val SERVICE_ACTION = "android.service.wallpaper.WallPaperControllerService"
    private const val WALLPAPER_PKG = "com.miui.miwallpaper"
    private const val MAML_SERVICE_CLASS = "com.miui.miwallpaper.MiWallpaper"
    private const val DESCRIPTOR = "com.miui.miwallpaper.IMiuiWallpaperManagerService"
    private const val TRANSACTION_SET_MIUI_WALLPAPER = 2
    private const val FLAG_LOCK = 2
    private const val WALLPAPER_BASE_DIR = "/data/system/theme_magic/users/0/wallpaper/"
    private const val DEFAULT_MAML_WALLPAPER_PATH =
        "/data/system/theme_magic/users/0/wallpaper/maml/lock_wallpaper.jpg"

    suspend fun activateMamlLockscreen(
        context: Context,
        lockWallpaperSourcePath: String?,
    ): Result<String> = withContext(Dispatchers.Main) {
        runCatching {
            val appContext = context.applicationContext
            withTimeout(10000L) {
                val intent = Intent(SERVICE_ACTION).setPackage(WALLPAPER_PKG)
                var activeConnection: ServiceConnection? = null
                val response = try {
                    val binder = suspendCancellableCoroutine<IBinder> { cont ->
                        val conn = object : ServiceConnection {
                            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                                if (cont.isActive) cont.resume(service)
                            }

                            override fun onServiceDisconnected(name: ComponentName) = Unit

                            override fun onBindingDied(name: ComponentName) {
                                if (cont.isActive) {
                                    cont.cancel(IllegalStateException("MiuiWallPaperControllerService binding died"))
                                }
                            }
                        }
                        activeConnection = conn
                        val bound = appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
                        if (!bound && cont.isActive) {
                            cont.cancel(IllegalStateException(appContext.getString(R.string.maml_err_bind)))
                        }
                    }

                    withContext(Dispatchers.IO) {
                        invokeSetMaml(binder)
                    }
                } finally {
                    activeConnection?.let { conn ->
                        runCatching { appContext.unbindService(conn) }
                    }
                }

                withContext(Dispatchers.IO) {
                    commitMamlWallpaperFiles(
                        context = appContext,
                        sourcePath = lockWallpaperSourcePath,
                        targetPaths = response.targetPaths,
                        needDeletePaths = response.needDeletePaths,
                    )
                }
            }
        }
    }

    private data class SetWallpaperResponse(
        val targetPaths: List<String>,
        val needDeletePaths: List<String>,
    )

    @Suppress("DEPRECATION")
    private fun invokeSetMaml(binder: IBinder): SetWallpaperResponse {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(FLAG_LOCK)
            data.writeString("maml")
            data.writeString("")
            val component = ComponentName(WALLPAPER_PKG, MAML_SERVICE_CLASS)
            data.writeInt(1)
            component.writeToParcel(data, 0)

            binder.transact(TRANSACTION_SET_MIUI_WALLPAPER, data, reply, 0)
            reply.readException()

            val resultMap = reply.readHashMap(MiuiLockscreenBridge::class.java.classLoader)
            val needDelete = ArrayList<String>()
            reply.readStringList(needDelete)

            val targets = mutableListOf<String>()
            resultMap?.values?.forEach { value ->
                when (value) {
                    is List<*> -> value.filterIsInstance<String>().forEach(targets::add)
                    is String -> targets.add(value)
                }
            }
            if (targets.isEmpty()) {
                targets.add(DEFAULT_MAML_WALLPAPER_PATH)
            }

            SetWallpaperResponse(
                targetPaths = targets.filter { it.startsWith(WALLPAPER_BASE_DIR) }.distinct(),
                needDeletePaths = needDelete.filter { it.startsWith(WALLPAPER_BASE_DIR) }.distinct(),
            )
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun commitMamlWallpaperFiles(
        context: Context,
        sourcePath: String?,
        targetPaths: List<String>,
        needDeletePaths: List<String>,
    ): String {
        val tempFallbackFile = File(context.cacheDir, "maml_lock_fallback.jpg")
        try {
            val effectiveSource = when {
                !sourcePath.isNullOrBlank() && RootShell.execBlocking("[ -s ${RootShell.shellQuote(sourcePath)} ]").isSuccess ->
                    sourcePath
                else -> {
                    val bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    tempFallbackFile.outputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    bmp.recycle()
                    tempFallbackFile.absolutePath
                }
            }

            val qSrc = RootShell.shellQuote(effectiveSource)
            val cmd = buildString {
                append("set -e; ")
                for (dst in targetPaths) {
                    val parent = dst.substringBeforeLast('/', "")
                    if (parent.isNotEmpty()) {
                        append("mkdir -p ${RootShell.shellQuote(parent)}; ")
                    }
                    append("cp -f $qSrc ${RootShell.shellQuote(dst)}; ")
                    append("chmod 666 ${RootShell.shellQuote(dst)}; ")
                }
                for (old in needDeletePaths) {
                    if (old !in targetPaths) {
                        append("rm -f ${RootShell.shellQuote(old)}; ")
                    }
                }
            }

            val res = RootShell.execBlocking(cmd, timeoutSec = 20)
            if (!res.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.maml_err_write, res.stderr.ifBlank { res.stdout })
                )
            }

            return context.getString(R.string.maml_log_activated, targetPaths.size, needDeletePaths.size)
        } finally {
            if (tempFallbackFile.exists()) tempFallbackFile.delete()
        }
    }
}
