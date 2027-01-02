package com.sasa.box.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sasa.box.diagnostics.ErrorReport
import com.sasa.box.diagnostics.ErrorReports
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 主界面壳层状态（导航、侧边栏排序、导入/卸载对话框）。
 * 单向数据流：UI 只读 [uiState]，通过 ViewModel 方法更新。
 */
data class AppUiState(
    val selectedId: String = GENERAL_ID,
    val editingOrder: Boolean = false,
    val orderIds: List<String> = emptyList(),
    val hostSubTabs: Map<String, Int> = emptyMap(),
    val preparingImport: Boolean = false,
    val pendingImport: PluginBootstrap.PreparedPackage? = null,
    val importing: Boolean = false,
    val pendingUninstall: PluginManifest? = null,
    val uninstalling: Boolean = false,
    val sourceManagerHost: PluginManifest? = null,
    val notice: String? = null,
    val lastError: ErrorReport? = null,
    val searchTick: Int = 0,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        AppUiState(orderIds = loadSidebarOrder(application)),
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    fun selectDestination(id: String) = _uiState.update {
        it.copy(selectedId = id, editingOrder = false)
    }

    fun onSettledPage(id: String) = _uiState.update {
        if (it.selectedId == id) it else it.copy(selectedId = id)
    }

    fun setEditingOrder(editing: Boolean) = _uiState.update {
        it.copy(editingOrder = editing)
    }

    fun updateOrder(ids: List<String>) {
        saveSidebarOrder(getApplication(), ids)
        _uiState.update { it.copy(orderIds = ids) }
    }

    fun selectSubTab(hostId: String, index: Int) = _uiState.update {
        it.copy(hostSubTabs = it.hostSubTabs + (hostId to index))
    }

    fun notify(message: String) = _uiState.update { it.copy(notice = message) }

    fun requestSearchFocus() = _uiState.update { it.copy(searchTick = it.searchTick + 1) }

    fun consumeNotice() = _uiState.update { it.copy(notice = null) }

    fun dismissError() = _uiState.update { it.copy(lastError = null) }

    /** 选中文件后先复制到缓存并解析清单，弹出安全确认页。 */
    fun requestImport(uri: Uri?) {
        if (uri == null || _uiState.value.preparingImport) return
        _uiState.update { it.copy(preparingImport = true) }
        viewModelScope.launch {
            val result = PluginBootstrap.preparePackage(getApplication(), uri)
            result.onSuccess { pkg ->
                _uiState.update { it.copy(preparingImport = false, pendingImport = pkg) }
            }.onFailure { error ->
                val report = ErrorReports.fromThrowable(error, "plugin.prepare")
                _uiState.update {
                    it.copy(
                        preparingImport = false,
                        notice = null,
                        lastError = report,
                    )
                }
            }
        }
    }

    fun dismissImportDialog() {
        if (_uiState.value.importing) return
        _uiState.value.pendingImport?.cleanup()
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun confirmImport(expectedSha256: String, allowKeyChange: Boolean = false) {
        val pkg = _uiState.value.pendingImport ?: return
        if (_uiState.value.importing) return
        _uiState.update { it.copy(importing = true) }
        viewModelScope.launch {
            val outcome = runCatching {
                PluginBootstrap.importPreparedPackage(
                    context = getApplication(),
                    prepared = pkg,
                    expectedSha256 = expectedSha256.trim().takeIf { it.isNotBlank() },
                    allowKeyChange = allowKeyChange,
                )
            }.getOrElse { error ->
                pkg.cleanup()
                val report = ErrorReports.fromThrowable(error, "plugin.import")
                PluginBootstrap.ImportOutcome(
                    success = false,
                    message = report.summary,
                    technicalDetail = report.technicalDetail,
                    reportId = report.reportId,
                )
            }
            _uiState.update {
                it.copy(
                    importing = false,
                    pendingImport = null,
                    notice = if (outcome.success) outcome.message else null,
                    lastError = if (outcome.success) null else ErrorReports.fromImportOutcome(outcome),
                )
            }
        }
    }

    fun requestUninstall(manifest: PluginManifest) =
        _uiState.update { it.copy(pendingUninstall = manifest) }

    fun setPluginEnabled(manifest: PluginManifest, enabled: Boolean) {
        viewModelScope.launch {
            val outcome = runCatching {
                PluginBootstrap.setPluginEnabled(getApplication(), manifest.id, enabled)
            }.getOrElse { error ->
                val report = ErrorReports.fromThrowable(
                    error, "plugin.set-enabled", manifest.id, manifest.version,
                )
                PluginBootstrap.ImportOutcome(
                    success = false,
                    message = report.summary,
                    pluginId = manifest.id,
                    technicalDetail = report.technicalDetail,
                    reportId = report.reportId,
                )
            }
            _uiState.update {
                it.copy(
                    notice = if (outcome.success) outcome.message else null,
                    lastError = if (outcome.success) null else ErrorReports.fromImportOutcome(outcome),
                )
            }
        }
    }

    fun openSourceManager(manifest: PluginManifest) =
        _uiState.update { it.copy(sourceManagerHost = manifest) }

    fun closeSourceManager() =
        _uiState.update { it.copy(sourceManagerHost = null) }

    fun dismissUninstallDialog() {
        if (_uiState.value.uninstalling) return
        _uiState.update { it.copy(pendingUninstall = null) }
    }

    fun confirmUninstall() {
        val manifest = _uiState.value.pendingUninstall ?: return
        if (_uiState.value.uninstalling) return
        _uiState.update { it.copy(uninstalling = true) }
        viewModelScope.launch {
            val outcome = runCatching {
                PluginBootstrap.uninstallPlugin(getApplication(), manifest.id)
            }.getOrElse { error ->
                val report = ErrorReports.fromThrowable(
                    error, "plugin.uninstall", manifest.id, manifest.version,
                )
                PluginBootstrap.ImportOutcome(
                    success = false,
                    message = report.summary,
                    pluginId = manifest.id,
                    technicalDetail = report.technicalDetail,
                    reportId = report.reportId,
                )
            }
            _uiState.update {
                it.copy(
                    uninstalling = false,
                    pendingUninstall = null,
                    notice = if (outcome.success) outcome.message else null,
                    lastError = if (outcome.success) null else ErrorReports.fromImportOutcome(outcome),
                )
            }
        }
    }
}
