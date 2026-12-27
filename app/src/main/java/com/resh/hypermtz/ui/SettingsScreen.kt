package com.resh.hypermtz.ui

import android.app.LocaleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.resh.hypermtz.BuildConfig
import com.resh.hypermtz.R

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: HyperMtzUiState,
    onEnableVectorGuard: () -> Unit,
    onReloadResources: () -> Unit,
    onClearCache: () -> Unit,
    onReboot: () -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
) {
    val context = LocalContext.current
    var confirmReboot by remember { mutableStateOf(false) }
    val health = state.systemHealth
    val vector = state.vectorGuard
    val currentLangTag = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (locales == null || locales.isEmpty) "" else locales[0]?.language.orEmpty()
        } else {
            ""
        }
    }
    var selectedLang by remember(currentLangTag) { mutableStateOf(currentLangTag) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.nav_system), fontWeight = FontWeight.SemiBold) })
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(stringResource(R.string.settings_device), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoRow(stringResource(R.string.settings_model), "${health?.deviceModel ?: "—"} (${health?.productName ?: "—"})")
                        InfoRow(stringResource(R.string.settings_firmware), health?.hyperOsVersion ?: "—")
                        InfoRow(stringResource(R.string.settings_android), "${health?.androidVersion ?: "—"} (SDK ${health?.sdkInt ?: "—"})")
                        InfoRow(
                            stringResource(R.string.settings_root),
                            stringResource(if (health?.hasRoot == true) R.string.settings_root_active else R.string.settings_root_missing),
                        )
                        InfoRow(stringResource(R.string.settings_selinux), health?.themeDirSelinux ?: "—")
                        InfoRow(stringResource(R.string.settings_backups_count), "${health?.backupCount ?: 0}")
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.settings_vector_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (vector?.vectorInstalled == true) {
                            InfoRow(stringResource(R.string.settings_vector_version), "v${vector.frameworkVersion ?: "?"} (API ${vector.apiVersion ?: "?"})")
                            InfoRow(
                                stringResource(R.string.settings_vector_module),
                                stringResource(if (vector.moduleEnabled) R.string.settings_vector_enabled else R.string.settings_vector_disabled),
                            )
                            InfoRow(
                                stringResource(R.string.settings_vector_scope),
                                if (vector.scopesConfigured) {
                                    "system + thememanager"
                                } else {
                                    stringResource(R.string.settings_vector_missing_scope, vector.missingScopes.joinToString())
                                },
                            )
                            if (!vector.isReady) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = onEnableVectorGuard,
                                    enabled = !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.settings_vector_enable_btn))
                                }
                            }
                        } else {
                            Text(
                                stringResource(R.string.settings_vector_not_found),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(stringResource(R.string.settings_actions), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(
                            onClick = onReloadResources,
                            enabled = !state.isBusy && health?.hasRoot == true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_reload_resources))
                        }
                        OutlinedButton(
                            onClick = onClearCache,
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_clear_cache))
                        }
                        OutlinedButton(
                            onClick = { confirmReboot = true },
                            enabled = !state.isBusy && health?.hasRoot == true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_reboot))
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                stringResource(R.string.settings_language_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val options = listOf(
                                "" to stringResource(R.string.settings_language_system),
                                "uk" to "Українська",
                                "en" to "English",
                                "ru" to "Русский",
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                options.forEach { (tag, label) ->
                                    FilterChip(
                                        selected = selectedLang == tag,
                                        onClick = {
                                            selectedLang = tag
                                            val lm = context.getSystemService(LocaleManager::class.java)
                                            lm?.applicationLocales = if (tag.isEmpty()) {
                                                LocaleList.getEmptyLocaleList()
                                            } else {
                                                LocaleList.forLanguageTags(tag)
                                            }
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_updates_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        InfoRow(stringResource(R.string.settings_updates_current), "v${BuildConfig.VERSION_NAME}")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.settings_updates_auto),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = state.autoUpdateCheck,
                                onCheckedChange = onToggleAutoUpdate,
                            )
                        }
                        val update = state.updateInfo
                        when {
                            state.isCheckingUpdate -> {
                                Text(
                                    stringResource(R.string.settings_updates_checking),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            update != null && update.hasUpdate -> {
                                Text(
                                    stringResource(R.string.settings_updates_available, update.latestVersion),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Button(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl))
                                        context.startActivity(intent)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.settings_updates_download_btn, update.latestVersion))
                                }
                            }
                            update != null -> {
                                Text(
                                    stringResource(R.string.settings_updates_up_to_date, BuildConfig.VERSION_NAME),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onCheckUpdates,
                            enabled = !state.isCheckingUpdate,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.settings_updates_check_btn))
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("HyperMTZ v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Open Source (MIT) · github.com/Kinboxi/hyper-mtz",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (confirmReboot) {
        AlertDialog(
            onDismissRequest = { confirmReboot = false },
            title = { Text(stringResource(R.string.settings_reboot_dialog_title)) },
            text = { Text(stringResource(R.string.settings_reboot_dialog_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReboot = false
                    onReboot()
                }) { Text(stringResource(R.string.settings_reboot_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReboot = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}
