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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.resh.hypermtz.R
import com.resh.hypermtz.data.root.BackupManager
import com.resh.hypermtz.data.root.BackupSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupsScreen(
    state: HyperMtzUiState,
    onCreateBackup: () -> Unit,
    onRestoreBackup: (BackupSnapshot) -> Unit,
    onDeleteBackup: (BackupSnapshot) -> Unit,
    onResetToDefault: () -> Unit,
) {
    var pendingRestore by remember { mutableStateOf<BackupSnapshot?>(null) }
    var pendingDelete by remember { mutableStateOf<BackupSnapshot?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.nav_backups), fontWeight = FontWeight.SemiBold) })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onCreateBackup,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.backups_create)) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                OutlinedButton(
                    onClick = { confirmReset = true },
                    enabled = !state.isBusy && state.systemHealth?.hasRoot == true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.backups_reset_stock))
                }
            }

            if (state.backups.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.backups_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(state.backups, key = { it.id }) { snap ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    snap.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            stringResource(
                                                when {
                                                    snap.isBaseline -> R.string.backups_type_baseline
                                                    snap.isAuto -> R.string.backups_type_auto
                                                    else -> R.string.backups_type_manual
                                                }
                                            )
                                        )
                                    },
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${dateFormat.format(Date(snap.timestampMs))} · ${BackupManager.formatBytes(snap.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                IconButton(
                                    onClick = { pendingDelete = snap },
                                    enabled = !state.isBusy,
                                ) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                                }
                                TextButton(
                                    onClick = { pendingRestore = snap },
                                    enabled = !state.isBusy,
                                ) {
                                    Icon(Icons.Outlined.Restore, contentDescription = null)
                                    Text(" " + stringResource(R.string.action_restore))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRestore?.let { snap ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text(stringResource(R.string.backups_dialog_restore_title)) },
            text = { Text(stringResource(R.string.backups_dialog_restore_text, snap.label)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    onRestoreBackup(snap)
                }) { Text(stringResource(R.string.action_restore)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    pendingDelete?.let { snap ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.backups_dialog_delete_title)) },
            text = { Text(stringResource(R.string.backups_dialog_delete_text, snap.label)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteBackup(snap)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.backups_dialog_reset_title)) },
            text = { Text(stringResource(R.string.backups_dialog_reset_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    onResetToDefault()
                }) { Text(stringResource(R.string.backups_dialog_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
