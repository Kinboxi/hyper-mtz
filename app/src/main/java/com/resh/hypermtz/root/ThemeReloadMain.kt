package com.resh.hypermtz.root

import android.os.Looper
import java.lang.reflect.Modifier
import kotlin.system.exitProcess

/**
 * Minimal standalone entry point invoked via:
 *   su -c "CLASSPATH=<apkPath> app_process / com.resh.hypermtz.root.ThemeReloadMain <FLAG_NAMES_OR_ALL>"
 *
 * Calls HyperOS's native MiuiConfiguration.sendThemeConfigurationChangeMsg(long)
 * to apply theme changes live without killing processes or rebooting.
 */
object ThemeReloadMain {

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            if (Looper.getMainLooper() == null) {
                @Suppress("DEPRECATION")
                Looper.prepareMainLooper()
            }

            val configClass = Class.forName("android.content.res.MiuiConfiguration")
            val flags = resolveFlags(configClass, args)

            if (flags == 0L) {
                System.err.println("No valid THEME_FLAG_* resolved for args: ${args.joinToString(",")}")
                exitProcess(2)
            }

            val method = configClass.getMethod("sendThemeConfigurationChangeMsg", Long::class.javaPrimitiveType)
            method.invoke(null, flags)

            println("flags=0x${java.lang.Long.toHexString(flags)} OK")
            exitProcess(0)
        } catch (t: Throwable) {
            t.printStackTrace(System.err)
            exitProcess(1)
        }
    }

    private fun resolveFlags(configClass: Class<*>, args: Array<String>): Long {
        val names = if (args.isEmpty() || args.any { it.equals("ALL", ignoreCase = true) }) {
            configClass.fields
                .filter { Modifier.isStatic(it.modifiers) && it.type == Long::class.javaPrimitiveType }
                .map { it.name }
                .filter { it.startsWith("THEME_FLAG_") && it != "THEME_FLAG_LAST" }
        } else {
            args.toList()
        }

        var combined = 0L
        for (name in names) {
            runCatching {
                val field = configClass.getField(name)
                if (Modifier.isStatic(field.modifiers) && field.type == Long::class.javaPrimitiveType) {
                    combined = combined or field.getLong(null)
                }
            }
        }
        return combined
    }
}
