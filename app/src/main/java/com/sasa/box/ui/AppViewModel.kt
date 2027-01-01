package com.sasa.box.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    val pendingImport: Uri? = null,
    val importing: Boolean = false,
    val pendingUninstall: PluginManifest? = null,
    val uninstalling: Boolean = false,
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

    fun requestImport(uri: Uri?) = _uiState.update { it.copy(pendingImport = uri) }

    fun dismissImportDialog() {
        if (_uiState.value.importing) return
        _uiState.update { it.copy(pendingImport = null) }
    }

    fun confirmImport(onMessage: (String) -> Unit) {
        val uri = _uiState.value.pendingImport ?: return
        if (_uiState.value.importing) return
        _uiState.update { it.copy(importing = true) }
        viewModelScope.launch {
            val outcome = runCatching {
                PluginBootstrap.importPackage(getApplication(), uri)
            }.getOrElse {
                PluginBootstrap.ImportOutcome(false, it.message ?: it.javaClass.simpleName)
            }
            _uiState.update { it.copy(importing = false, pendingImport = null) }
            onMessage(outcome.message)
        }
    }

    fun requestUninstall(manifest: PluginManifest) =
        _uiState.update { it.copy(pendingUninstall = manifest) }

    fun dismissUninstallDialog() {
        if (_uiState.value.uninstalling) return
        _uiState.update { it.copy(pendingUninstall = null) }
    }

    fun confirmUninstall(onMessage: (String) -> Unit) {
        val manifest = _uiState.value.pendingUninstall ?: return
        if (_uiState.value.uninstalling) return
        _uiState.update { it.copy(uninstalling = true) }
        viewModelScope.launch {
            val outcome = runCatching {
                PluginBootstrap.uninstallPlugin(getApplication(), manifest.id)
            }.getOrElse {
                PluginBootstrap.ImportOutcome(false, it.message ?: it.javaClass.simpleName)
            }
            _uiState.update { it.copy(uninstalling = false, pendingUninstall = null) }
            onMessage(outcome.message)
        }
    }
}
