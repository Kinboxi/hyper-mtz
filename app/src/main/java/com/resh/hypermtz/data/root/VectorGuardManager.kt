package com.resh.hypermtz.data.root

import android.content.Context
import com.resh.hypermtz.BuildConfig
import com.resh.hypermtz.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class VectorGuardStatus(
    val vectorInstalled: Boolean,
    val frameworkVersion: String?,
    val apiVersion: Int?,
    val moduleEnabled: Boolean,
    val scopesConfigured: Boolean,
    val missingScopes: List<String>,
) {
    val isReady: Boolean
        get() = vectorInstalled && moduleEnabled && scopesConfigured
}

object VectorGuardManager {

    private const val VECTOR_CLI = "/data/adb/lspd/cli"
    private val REQUIRED_SCOPES = listOf("system", "com.android.thememanager")
    private const val MODULE_PKG = BuildConfig.APPLICATION_ID

    suspend fun checkStatus(): VectorGuardStatus = withContext(Dispatchers.IO) {
        val statusRes = RootShell.execBlocking("$VECTOR_CLI --json status 2>/dev/null")
        if (!statusRes.isSuccess || statusRes.stdout.isBlank()) {
            return@withContext VectorGuardStatus(
                vectorInstalled = false,
                frameworkVersion = null,
                apiVersion = null,
                moduleEnabled = false,
                scopesConfigured = false,
                missingScopes = REQUIRED_SCOPES,
            )
        }

        val (fwVer, apiVer) = parseFrameworkStatus(statusRes.stdout)
        val enabled = isModuleEnabled()
        val configuredScopes = getConfiguredScopes()
        val missing = REQUIRED_SCOPES.filterNot { it in configuredScopes }

        VectorGuardStatus(
            vectorInstalled = true,
            frameworkVersion = fwVer,
            apiVersion = apiVer,
            moduleEnabled = enabled,
            scopesConfigured = missing.isEmpty(),
            missingScopes = missing,
        )
    }

    suspend fun enableGuard(context: Context): Result<VectorGuardStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val enableRes = RootShell.execBlocking("$VECTOR_CLI modules enable $MODULE_PKG")
            if (!enableRes.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.vector_err_enable, enableRes.stderr.ifBlank { enableRes.stdout })
                )
            }

            val scopeArgs = REQUIRED_SCOPES.joinToString(" ") { "$it/0" }
            val scopeRes = RootShell.execBlocking("$VECTOR_CLI scope set $MODULE_PKG $scopeArgs")
            if (!scopeRes.isSuccess) {
                throw IllegalStateException(
                    context.getString(R.string.vector_err_scope, scopeRes.stderr.ifBlank { scopeRes.stdout })
                )
            }

            checkStatus()
        }
    }

    private fun parseFrameworkStatus(raw: String): Pair<String?, Int?> {
        return try {
            val data = JSONObject(raw).optJSONObject("data") ?: return null to null
            val fw = data.optString("Framework Version").takeIf { it.isNotBlank() }
            val api = data.optInt("API Version", -1).takeIf { it > 0 }
            fw to api
        } catch (_: Throwable) {
            null to null
        }
    }

    private fun isModuleEnabled(): Boolean {
        val res = RootShell.execBlocking("$VECTOR_CLI --json modules ls 2>/dev/null")
        if (!res.isSuccess || res.stdout.isBlank()) return false
        return try {
            val arr = JSONObject(res.stdout).optJSONArray("data") ?: return false
            (0 until arr.length()).any { idx ->
                val obj = arr.optJSONObject(idx) ?: return@any false
                obj.optString("PACKAGE") == MODULE_PKG &&
                    obj.optString("STATUS").equals("enabled", ignoreCase = true)
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun getConfiguredScopes(): Set<String> {
        val res = RootShell.execBlocking("$VECTOR_CLI --json scope ls $MODULE_PKG 2>/dev/null")
        if (!res.isSuccess || res.stdout.isBlank()) return emptySet()
        return try {
            val arr = JSONObject(res.stdout).optJSONArray("data") ?: return emptySet()
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                if (obj.optInt("USER_ID", 0) == 0) obj.optString("APP_PACKAGE").takeIf { it.isNotBlank() } else null
            }.toSet()
        } catch (_: Throwable) {
            emptySet()
        }
    }
}
