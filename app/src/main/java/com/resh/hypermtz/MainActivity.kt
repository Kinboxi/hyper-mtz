package com.resh.hypermtz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resh.hypermtz.ui.BackupsScreen
import com.resh.hypermtz.ui.HyperMtzViewModel
import com.resh.hypermtz.ui.IconPacksScreen
import com.resh.hypermtz.ui.SettingsScreen
import com.resh.hypermtz.ui.ThemeDetailScreen
import com.resh.hypermtz.ui.ThemesScreen
import com.resh.hypermtz.ui.theme.HyperMtzTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HyperMtzTheme {
                HyperMtzRoot()
            }
        }
    }
}

@Composable
private fun HyperMtzRoot(vm: HyperMtzViewModel = viewModel()) {
    val state by vm.state.collectAsState()
    var currentTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    val openMtzLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.importMtz(uri, saveToLibrary = false)
        }
    }

    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message
        if (!text.isNullOrBlank()) {
            snackbarHostState.showSnackbar(text)
            vm.clearNotices()
        }
    }

    val selectedTheme = state.selectedTheme
    if (selectedTheme != null) {
        BackHandler(enabled = !state.isBusy) { vm.closeThemeDetail() }
        Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
            Box(modifier = Modifier.padding(padding)) {
                ThemeDetailScreen(
                    theme = selectedTheme,
                    state = state,
                    onBack = vm::closeThemeDetail,
                    onApply = { components -> vm.applyTheme(selectedTheme, components) },
                )
            }
        }
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Outlined.Palette, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_themes)) },
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Outlined.GridView, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_icons)) },
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Outlined.Backup, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_backups)) },
                )
                NavigationBarItem(
                    selected = currentTab == 3,
                    onClick = { currentTab = 3 },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_system)) },
                )
            }
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (currentTab) {
                0 -> ThemesScreen(
                    state = state,
                    onRefresh = vm::refreshAll,
                    onOpenPicker = { openMtzLauncher.launch(arrayOf("*/*")) },
                    onOpenTheme = vm::openTheme,
                    onEnableVectorGuard = vm::enableVectorGuard,
                )
                1 -> IconPacksScreen(
                    state = state,
                    onRefresh = vm::refreshAll,
                    onOpenIconPack = vm::openIconPack,
                    onDismissIconPack = vm::closeIconPackDetail,
                    onApplyIconPack = vm::applyIconPack,
                    onEnableVectorGuard = vm::enableVectorGuard,
                )
                2 -> BackupsScreen(
                    state = state,
                    onCreateBackup = vm::createManualBackup,
                    onRestoreBackup = vm::restoreBackup,
                    onDeleteBackup = vm::deleteBackup,
                    onResetToDefault = vm::resetToDefault,
                )
                3 -> SettingsScreen(
                    state = state,
                    onEnableVectorGuard = vm::enableVectorGuard,
                    onReloadResources = vm::reloadResources,
                    onClearCache = vm::clearCache,
                    onReboot = vm::rebootDevice,
                    onToggleAutoUpdate = vm::setAutoUpdateCheck,
                    onCheckUpdates = { vm.checkForUpdates(silent = false) },
                )
            }
        }
    }
}
