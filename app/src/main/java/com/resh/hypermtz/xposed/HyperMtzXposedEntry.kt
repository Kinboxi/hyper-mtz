package com.resh.hypermtz.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.io.File

/**
 * Minimal, silent DRM guard for HyperOS 3.0.
 * - Scoped strictly to `android` and `com.android.thememanager`.
 * - Zero UI hooks, zero notifications, zero ThemeManager APK patching.
 */
class HyperMtzXposedEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName !in TARGET_PACKAGES) {
            return
        }

        hookDrmManager(lpparam.classLoader, lpparam.packageName)
        hookThemeRuntimeManager(lpparam.classLoader, lpparam.packageName)
    }

    private fun hookDrmManager(cl: ClassLoader, pkg: String) {
        try {
            val drmClass = XposedHelpers.findClassIfExists("miui.drm.DrmManager", cl) ?: return
            val drmResultClass = XposedHelpers.findClassIfExists("miui.drm.DrmManager\$DrmResult", cl) ?: return
            val drmSuccess = drmResultClass.enumConstants
                ?.firstOrNull { (it as? Enum<*>)?.name == "DRM_SUCCESS" }
                ?: return

            XposedBridge.hookAllMethods(drmClass, "isLegal", XC_MethodReplacement.returnConstant(drmSuccess))
            XposedBridge.hookAllMethods(drmClass, "isPermanentRights", XC_MethodReplacement.returnConstant(true))
            XposedBridge.hookAllMethods(drmClass, "isRightsFileLegal", XC_MethodReplacement.returnConstant(true))
            XposedBridge.log("HyperMTZ: DrmManager guard active in $pkg")
        } catch (t: Throwable) {
            XposedBridge.log("HyperMTZ: DrmManager hook skipped in $pkg: ${t.message}")
        }
    }

    private fun hookThemeRuntimeManager(cl: ClassLoader, pkg: String) {
        try {
            val runtimeClass = XposedHelpers.findClassIfExists("miui.content.res.ThemeRuntimeManager", cl) ?: return
            val blockRollbackHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (isHyperMtzActive() && !isManualResetAllowed()) {
                        param.result = null
                        XposedBridge.log("HyperMTZ: blocked background theme reset in $pkg")
                    }
                }
            }
            XposedBridge.hookAllMethods(runtimeClass, "restoreDefault", blockRollbackHook)
            XposedBridge.hookAllMethods(runtimeClass, "resetDefault", blockRollbackHook)
        } catch (t: Throwable) {
            XposedBridge.log("HyperMTZ: ThemeRuntimeManager hook skipped in $pkg: ${t.message}")
        }
    }

    private fun isHyperMtzActive(): Boolean = File(ACTIVE_MARKER).exists()
    private fun isManualResetAllowed(): Boolean = File(ALLOW_RESET_FLAG).exists()

    private companion object {
        val TARGET_PACKAGES = setOf("android", "system", "com.android.thememanager")
        const val ACTIVE_MARKER = "/data/system/theme/.hypermtz_active"
        const val ALLOW_RESET_FLAG = "/data/system/theme/.hypermtz_allow_reset"
    }
}
