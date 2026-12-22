package com.resh.hypermtz.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.resh.hypermtz.BuildConfig
import com.resh.hypermtz.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: HyperMtzUiState,
    onEnableVectorGuard: () -> Unit,
    onReloadResources: () -> Unit,
    onClearCache: () -> Unit,
    onReboot: () -> Unit,
) {
    var confirmReboot by remember { mutableStateOf(false) }
    val health = state.systemHealth
    val vector = state.vectorGuard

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
