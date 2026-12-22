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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.resh.hypermtz.BuildConfig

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
            TopAppBar(title = { Text("Система", fontWeight = FontWeight.SemiBold) })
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
                        Text("Пристрій", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        InfoRow("Модель", "${health?.deviceModel ?: "—"} (${health?.productName ?: "—"})")
                        InfoRow("Прошивка", health?.hyperOsVersion ?: "—")
                        InfoRow("Android", "${health?.androidVersion ?: "—"} (SDK ${health?.sdkInt ?: "—"})")
                        InfoRow("Root (Magisk)", if (health?.hasRoot == true) "Активний" else "Немає")
                        InfoRow("SELinux теми", health?.themeDirSelinux ?: "—")
                        InfoRow("Бекапів", "${health?.backupCount ?: 0}")
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Захист Vector", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        if (vector?.vectorInstalled == true) {
                            InfoRow("Версія", "v${vector.frameworkVersion ?: "?"} (API ${vector.apiVersion ?: "?"})")
                            InfoRow("Модуль", if (vector.moduleEnabled) "Увімкнено" else "Вимкнено")
                            InfoRow(
                                "Scope",
                                if (vector.scopesConfigured) {
                                    "android + thememanager"
                                } else {
                                    "Бракує: ${vector.missingScopes.joinToString()}"
                                },
                            )
                            if (!vector.isReady) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = onEnableVectorGuard,
                                    enabled = !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Увімкнути захист у Vector")
                                }
                            }
                        } else {
                            Text(
                                "Vector (LSPosed) не виявлено. Теми працюватимуть, але HyperOS може скинути їх через 24 години.",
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
                        Text("Дії", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(
                            onClick = onReloadResources,
                            enabled = !state.isBusy && health?.hasRoot == true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Оновити ресурси теми")
                        }
                        OutlinedButton(
                            onClick = onClearCache,
                            enabled = !state.isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Очистити кеш прев’ю")
                        }
                        OutlinedButton(
                            onClick = { confirmReboot = true },
                            enabled = !state.isBusy && health?.hasRoot == true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Перезавантажити пристрій")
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
            title = { Text("Перезавантажити телефон?") },
            text = { Text("Потрібно після ввімкнення Vector-захисту або зміни бут-анімації.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReboot = false
                    onReboot()
                }) { Text("Перезавантажити") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReboot = false }) { Text("Скасувати") }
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
