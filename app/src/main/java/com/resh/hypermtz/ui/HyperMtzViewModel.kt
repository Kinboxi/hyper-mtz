package com.resh.hypermtz.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resh.hypermtz.BuildConfig
import com.resh.hypermtz.R
import com.resh.hypermtz.data.iconpack.IconPackApplyOptions
import com.resh.hypermtz.data.iconpack.IconPackInfo
import com.resh.hypermtz.data.iconpack.IconPackRepository
import com.resh.hypermtz.data.mtz.MtzLibraryRepository
import com.resh.hypermtz.data.mtz.MtzThemeInfo
import com.resh.hypermtz.data.mtz.ThemeComponent
import com.resh.hypermtz.data.root.ApplyProgress
import com.resh.hypermtz.data.root.BackupManager
import com.resh.hypermtz.data.root.BackupSnapshot
import com.resh.hypermtz.data.root.RootShell
import com.resh.hypermtz.data.root.RootThemeEngine
import com.resh.hypermtz.data.root.SystemHealth
import com.resh.hypermtz.data.root.VectorGuardManager
import com.resh.hypermtz.data.root.VectorGuardStatus
import com.resh.hypermtz.data.update.AppUpdateChecker
import com.resh.hypermtz.data.update.UpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HyperMtzUiState(
    val isLoading: Boolean = false,
    val isBusy: Boolean = false,
    val themes: List<MtzThemeInfo> = emptyList(),
    val iconPacks: List<IconPackInfo> = emptyList(),
    val parseErrors: List<String> = emptyList(),
    val backups: List<BackupSnapshot> = emptyList(),
    val systemHealth: SystemHealth? = null,
    val vectorGuard: VectorGuardStatus? = null,
    val selectedTheme: MtzThemeInfo? = null,
    val selectedIconPack: IconPackInfo? = null,
    val applyProgress: ApplyProgress? = null,
    val operationLogs: List<String> = emptyList(),
    val message: String? = null,
    val error: String? = null,
    val autoUpdateCheck: Boolean = true,
    val isCheckingUpdate: Boolean = false,
    val updateInfo: UpdateInfo? = null,
)

class HyperMtzViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("hypermtz_prefs", Context.MODE_PRIVATE)
    private val repository = MtzLibraryRepository(application)
    private val iconPackRepository = IconPackRepository(application)
    private val engine = RootThemeEngine(application, repository)
    private val apkPath: String = application.applicationInfo.sourceDir

    private val _state = MutableStateFlow(
        HyperMtzUiState(autoUpdateCheck = prefs.getBoolean(KEY_AUTO_UPDATE, true)),
    )
    val state: StateFlow<HyperMtzUiState> = _state.asStateFlow()

    init {
        refreshAll()
        if (_state.value.autoUpdateCheck) {
            checkForUpdates(silent = true)
        }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val health = engine.getSystemHealth()
            val vector = if (health.hasRoot) VectorGuardManager.checkStatus() else null
            val library = repository.loadLibrary()
            val iconPacks = iconPackRepository.loadInstalledIconPacks()
            val backups = if (health.hasRoot) BackupManager.listBackups() else emptyList()

            _state.update {
                it.copy(
                    isLoading = false,
                    themes = library.themes,
                    iconPacks = iconPacks,
                    parseErrors = library.errors,
                    backups = backups,
                    systemHealth = health,
                    vectorGuard = vector,
                )
            }
        }
    }

    fun openIconPack(pack: IconPackInfo) {
        _state.update {
            it.copy(
                selectedIconPack = pack,
                applyProgress = null,
                operationLogs = emptyList(),
                error = null,
                message = null,
            )
        }
    }

    fun closeIconPackDetail() {
        if (_state.value.isBusy) return
        _state.update { it.copy(selectedIconPack = null, applyProgress = null) }
    }

    fun applyIconPack(pack: IconPackInfo, options: IconPackApplyOptions) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    applyProgress = ApplyProgress(0, 4, str(R.string.vm_preparing)),
                    operationLogs = emptyList(),
                    error = null,
                    message = null,
                )
            }
            val result = engine.applyIconPack(pack, options, iconPackRepository, apkPath) { progress ->
                _state.update { current ->
                    val updatedLogs = if (progress.logLine != null) {
                        current.operationLogs + progress.logLine
                    } else {
                        current.operationLogs
                    }
                    current.copy(applyProgress = progress, operationLogs = updatedLogs)
                }
            }
            result.onSuccess { buildResult ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        message = str(R.string.vm_iconpack_apply_success, pack.label, buildResult.totalWritten),
                    )
                }
                refreshAll()
            }.onFailure { err ->
                val msg = err.message ?: str(R.string.vm_iconpack_apply_error)
                _state.update {
                    it.copy(
                        isBusy = false,
                        error = msg,
                        operationLogs = it.operationLogs + str(R.string.vm_log_error_prefix, msg),
                    )
                }
            }
        }
    }

    fun openTheme(theme: MtzThemeInfo) {
        _state.update {
            it.copy(
                selectedTheme = theme,
                applyProgress = null,
                operationLogs = emptyList(),
                error = null,
                message = null,
            )
        }
    }

    fun closeThemeDetail() {
        if (_state.value.isBusy) return
        _state.update { it.copy(selectedTheme = null, applyProgress = null) }
    }

    private fun str(resId: Int, vararg args: Any): String {
        return getApplication<Application>().getString(resId, *args)
    }

    fun importMtz(uri: Uri, saveToLibrary: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            val result = repository.importFromUri(uri, saveToLibrary)
            result.onSuccess { info ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        selectedTheme = info,
                        applyProgress = null,
                        operationLogs = emptyList(),
                    )
                }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: str(R.string.vm_import_error)) }
            }
        }
    }

    fun applyTheme(theme: MtzThemeInfo, selectedComponents: Set<ThemeComponent>) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    applyProgress = ApplyProgress(0, 6, str(R.string.vm_preparing)),
                    operationLogs = emptyList(),
                    error = null,
                    message = null,
                )
            }
            val result = engine.applyTheme(theme, selectedComponents, apkPath) { progress ->
                _state.update { current ->
                    val updatedLogs = if (progress.logLine != null) {
                        current.operationLogs + progress.logLine
                    } else {
                        current.operationLogs
                    }
                    current.copy(applyProgress = progress, operationLogs = updatedLogs)
                }
            }
            result.onSuccess {
                _state.update {
                    it.copy(
                        isBusy = false,
                        message = if (ThemeComponent.BOOT_ANIMATION in selectedComponents) {
                            str(R.string.vm_apply_success_boot)
                        } else {
                            str(R.string.vm_apply_success, theme.title)
                        },
                    )
                }
                refreshAll()
            }.onFailure { err ->
                val msg = err.message ?: str(R.string.vm_apply_error)
                _state.update {
                    it.copy(
                        isBusy = false,
                        error = msg,
                        operationLogs = it.operationLogs + str(R.string.vm_log_error_prefix, msg),
                    )
                }
            }
        }
    }

    fun createManualBackup() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            val label = str(R.string.vm_manual_backup_label)
            val result = BackupManager.createBackup(context = getApplication(), label = label, isAuto = false)
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = str(R.string.vm_backup_created)) }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: str(R.string.vm_backup_create_error)) }
            }
        }
    }

    fun restoreBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, operationLogs = emptyList(), error = null, message = null) }
            val result = BackupManager.restoreBackup(getApplication(), snapshot.id, apkPath) { line ->
                _state.update { it.copy(operationLogs = it.operationLogs + line) }
            }
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = str(R.string.vm_backup_restored, snapshot.label)) }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: str(R.string.vm_backup_restore_error)) }
            }
        }
    }

    fun deleteBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            BackupManager.deleteBackup(getApplication(), snapshot.id)
                .onSuccess {
                    _state.update { it.copy(message = str(R.string.vm_backup_deleted)) }
                    refreshAll()
                }
                .onFailure { err ->
                    _state.update { it.copy(error = err.message ?: str(R.string.vm_backup_delete_error)) }
                }
        }
    }

    fun resetToDefault() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, operationLogs = emptyList(), error = null, message = null) }
            val result = BackupManager.resetToDefault(getApplication(), apkPath) { line ->
                _state.update { it.copy(operationLogs = it.operationLogs + line) }
            }
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = str(R.string.vm_reset_success)) }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: str(R.string.vm_reset_error)) }
            }
        }
    }

    fun enableVectorGuard() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            VectorGuardManager.enableGuard(getApplication())
                .onSuccess { status ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            vectorGuard = status,
                            message = str(R.string.vm_vector_enabled_msg),
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(isBusy = false, error = err.message ?: str(R.string.vm_vector_error)) }
                }
        }
    }

    fun reloadResources() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            var output = ""
            RootThemeEngine.triggerLiveReload(getApplication(), apkPath, emptyList()) { output = it }
            _state.update { it.copy(isBusy = false, message = output.ifBlank { str(R.string.vm_reload_sent) }) }
        }
    }

    fun clearCache() {
        val freed = repository.clearCache() + iconPackRepository.clearPreviewCache()
        _state.update { it.copy(message = str(R.string.vm_cache_cleared, BackupManager.formatBytes(freed))) }
        refreshAll()
    }

    fun rebootDevice() {
        viewModelScope.launch {
            RootShell.exec("reboot")
        }
    }

    fun setAutoUpdateCheck(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
        _state.update { it.copy(autoUpdateCheck = enabled) }
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_state.value.isCheckingUpdate) return
        viewModelScope.launch {
            _state.update { it.copy(isCheckingUpdate = true) }
            AppUpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
                .onSuccess { info ->
                    _state.update {
                        it.copy(
                            isCheckingUpdate = false,
                            updateInfo = info,
                            message = if (!silent && !info.hasUpdate) {
                                str(R.string.settings_updates_up_to_date, BuildConfig.VERSION_NAME)
                            } else {
                                it.message
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            isCheckingUpdate = false,
                            error = if (!silent) {
                                str(R.string.settings_updates_error, err.message ?: "network")
                            } else {
                                it.error
                            },
                        )
                    }
                }
        }
    }

    fun clearNotices() {
        _state.update { it.copy(message = null, error = null) }
    }

    companion object {
        private const val KEY_AUTO_UPDATE = "auto_update_check"
    }
}
