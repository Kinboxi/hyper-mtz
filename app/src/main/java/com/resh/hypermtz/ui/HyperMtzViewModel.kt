package com.resh.hypermtz.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HyperMtzUiState(
    val isLoading: Boolean = false,
    val isBusy: Boolean = false,
    val themes: List<MtzThemeInfo> = emptyList(),
    val parseErrors: List<String> = emptyList(),
    val backups: List<BackupSnapshot> = emptyList(),
    val systemHealth: SystemHealth? = null,
    val vectorGuard: VectorGuardStatus? = null,
    val selectedTheme: MtzThemeInfo? = null,
    val applyProgress: ApplyProgress? = null,
    val operationLogs: List<String> = emptyList(),
    val message: String? = null,
    val error: String? = null,
)

class HyperMtzViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MtzLibraryRepository(application)
    private val engine = RootThemeEngine(application, repository)
    private val apkPath: String = application.applicationInfo.sourceDir

    private val _state = MutableStateFlow(HyperMtzUiState())
    val state: StateFlow<HyperMtzUiState> = _state.asStateFlow()

    init {
        refreshAll()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            val health = engine.getSystemHealth()
            val vector = if (health.hasRoot) VectorGuardManager.checkStatus() else null
            val library = repository.loadLibrary()
            val backups = if (health.hasRoot) BackupManager.listBackups() else emptyList()

            _state.update {
                it.copy(
                    isLoading = false,
                    themes = library.themes,
                    parseErrors = library.errors,
                    backups = backups,
                    systemHealth = health,
                    vectorGuard = vector,
                )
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
                _state.update { it.copy(isBusy = false, error = err.message ?: "Помилка імпорту .mtz") }
            }
        }
    }

    fun applyTheme(theme: MtzThemeInfo, selectedComponents: Set<ThemeComponent>) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    applyProgress = ApplyProgress(0, 6, "Підготовка..."),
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
                            "Тему застосовано. Бут-анімація запрацює після перезавантаження."
                        } else {
                            "Тему «${theme.title}» успішно застосовано!"
                        },
                    )
                }
                refreshAll()
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isBusy = false,
                        error = err.message ?: "Не вдалося застосувати тему",
                        operationLogs = it.operationLogs + "ПОМИЛКА: ${err.message}",
                    )
                }
            }
        }
    }

    fun createManualBackup() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            val label = "Ручний бекап"
            val result = BackupManager.createBackup(label = label, isAuto = false)
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = "Бекап створено.") }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: "Помилка створення бекапу") }
            }
        }
    }

    fun restoreBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, operationLogs = emptyList(), error = null, message = null) }
            val result = BackupManager.restoreBackup(snapshot.id, apkPath) { line ->
                _state.update { it.copy(operationLogs = it.operationLogs + line) }
            }
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = "Відновлено: ${snapshot.label}") }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: "Помилка відновлення") }
            }
        }
    }

    fun deleteBackup(snapshot: BackupSnapshot) {
        viewModelScope.launch {
            BackupManager.deleteBackup(snapshot.id)
                .onSuccess {
                    _state.update { it.copy(message = "Бекап видалено.") }
                    refreshAll()
                }
                .onFailure { err ->
                    _state.update { it.copy(error = err.message ?: "Не вдалося видалити бекап") }
                }
        }
    }

    fun resetToDefault() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, operationLogs = emptyList(), error = null, message = null) }
            val result = BackupManager.resetToDefault(apkPath) { line ->
                _state.update { it.copy(operationLogs = it.operationLogs + line) }
            }
            result.onSuccess {
                _state.update { it.copy(isBusy = false, message = "Стандартну тему HyperOS відновлено.") }
                refreshAll()
            }.onFailure { err ->
                _state.update { it.copy(isBusy = false, error = err.message ?: "Помилка скидання") }
            }
        }
    }

    fun enableVectorGuard() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            VectorGuardManager.enableGuard()
                .onSuccess { status ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            vectorGuard = status,
                            message = "Захист у Vector увімкнено. Перезавантажте пристрій 1 раз для активації.",
                        )
                    }
                }
                .onFailure { err ->
                    _state.update { it.copy(isBusy = false, error = err.message ?: "Не вдалося налаштувати Vector") }
                }
        }
    }

    fun reloadResources() {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, error = null, message = null) }
            var output = ""
            RootThemeEngine.triggerLiveReload(apkPath, emptyList()) { output = it }
            _state.update { it.copy(isBusy = false, message = output.ifBlank { "Запит на оновлення відправлено." }) }
        }
    }

    fun clearCache() {
        val freed = repository.clearCache()
        _state.update { it.copy(message = "Кеш очищено (${BackupManager.formatBytes(freed)}).") }
        refreshAll()
    }

    fun rebootDevice() {
        viewModelScope.launch {
            RootShell.exec("reboot")
        }
    }

    fun clearNotices() {
        _state.update { it.copy(message = null, error = null) }
    }
}
