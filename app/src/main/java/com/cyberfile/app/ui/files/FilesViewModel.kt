package com.cyberfile.app.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.FileOpException
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.ShizukuError
import com.cyberfile.app.domain.model.ShizukuException
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.SortOption
import com.cyberfile.app.domain.model.TabModel
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.model.isSystemRestrictedPath
import com.cyberfile.app.domain.model.isZip
import com.cyberfile.app.domain.model.sortedBy
import com.cyberfile.app.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Clipboard(val items: List<FileItem>, val mode: TransferMode)
data class PendingPaste(val clipboard: Clipboard, val destination: FileLocation, val conflicts: List<String>)
enum class OperationType { COPY, MOVE, DELETE, EXTRACT }
data class RunningOperation(val type: OperationType, val currentName: String = "", val isCancelling: Boolean = false)
enum class ListError { RESTRICTED, UNREADABLE, SHIZUKU_NOT_READY, SHIZUKU_FAILED }

data class FilesUiState(
    val tabs: List<TabModel>,
    val activeTabIndex: Int = 0,
    val items: List<FileItem> = emptyList(),
    val itemsLocation: FileLocation? = null,
    val isLoading: Boolean = true,
    val listError: ListError? = null,
    val sort: SortOption = SortOption(),
    val selection: Set<String> = emptySet(),
    val clipboard: Clipboard? = null,
    val pendingPaste: PendingPaste? = null,
    val operation: RunningOperation? = null,
    val report: OperationResult? = null
) {
    val activeTab: TabModel get() = tabs[activeTabIndex]
    val itemsPath: String? get() = itemsLocation?.value
    val canGoBack: Boolean get() = activeTab.backStack.size > 1
    val selectedItems: List<FileItem> get() = items.filter { it.path in selection }
    val isReadOnly: Boolean get() = activeTab.currentLocation is FileLocation.ShizukuPath
    val canWriteHere: Boolean get() = !isReadOnly && !isLoading && listError == null && itemsLocation == activeTab.currentLocation
    /** Items from Android/data or Android/obb can only be pasted (copied) into a normal folder. */
    val canPasteHere: Boolean get() = canWriteHere && (clipboard?.items?.any { it.location is FileLocation.ShizukuPath } != true || activeTab.currentLocation is FileLocation.DirectPath)
}

@HiltViewModel
class FilesViewModel @Inject constructor(private val repository: StorageRepository) : ViewModel() {
    val rootPath: String = repository.rootPath
    private val rootLocation = FileLocation.DirectPath(rootPath)
    private val _uiState = MutableStateFlow(FilesUiState(tabs = listOf(TabModel(backStack = listOf(rootLocation)))))
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var operationJob: Job? = null
    private var pasteCheckJob: Job? = null

    init { refresh() }

    fun selectTab(index: Int) {
        if (index !in _uiState.value.tabs.indices) return
        _uiState.update { it.copy(activeTabIndex = index, selection = emptySet()) }
        refresh()
    }

    fun addTab() {
        _uiState.update { it.copy(tabs = it.tabs + TabModel(backStack = listOf(rootLocation)), activeTabIndex = it.tabs.size, selection = emptySet()) }
        refresh()
    }

    fun closeTab(index: Int) {
        val state = _uiState.value
        if (state.tabs.size <= 1 || index !in state.tabs.indices) return
        val newTabs = state.tabs.filterIndexed { i, _ -> i != index }
        val newActive = when { index < state.activeTabIndex -> state.activeTabIndex - 1; index == state.activeTabIndex -> minOf(index, newTabs.lastIndex); else -> state.activeTabIndex }
        _uiState.update { it.copy(tabs = newTabs, activeTabIndex = newActive, selection = emptySet()) }
        refresh()
    }

    fun openFolder(item: FileItem) = openLocation(item.location)
    fun openFolder(path: String) = openLocation(FileLocation.DirectPath(path))
    fun openDocumentTree(uri: String) = openLocation(FileLocation.DocumentUri(uri))

    private fun openLocation(requested: FileLocation) {
        // Android/data and Android/obb can only be listed through Shizuku.
        val location = if (requested is FileLocation.DirectPath && isSystemRestrictedPath(requested.value, rootPath)) {
            FileLocation.ShizukuPath(requested.value)
        } else requested
        if (_uiState.value.activeTab.currentLocation == location) return
        updateActiveTab { it.copy(backStack = it.backStack + location) }
    }

    fun goBack() {
        if (!_uiState.value.canGoBack) return
        updateActiveTab { it.copy(backStack = it.backStack.dropLast(1)) }
    }

    fun sortBy(key: SortKey) {
        _uiState.update { val sort = if (it.sort.key == key) it.sort.copy(ascending = !it.sort.ascending) else SortOption(key); it.copy(sort = sort, items = it.items.sortedBy(sort)) }
    }
    fun toggleSelection(item: FileItem) { _uiState.update { it.copy(selection = if (item.path in it.selection) it.selection - item.path else it.selection + item.path) } }
    fun selectAll() { _uiState.update { state -> state.copy(selection = state.items.map { it.path }.toSet()) } }
    fun clearSelection() { _uiState.update { it.copy(selection = emptySet()) } }
    fun putOnClipboard(items: List<FileItem>, mode: TransferMode) {
        // Android/data and Android/obb are read-only: their items can be copied out, never moved.
        if (mode == TransferMode.MOVE && items.any { it.location is FileLocation.ShizukuPath }) return
        if (items.isNotEmpty()) _uiState.update { it.copy(clipboard = Clipboard(items, mode), selection = emptySet()) } }
    fun clearClipboard() { pasteCheckJob?.cancel(); _uiState.update { it.copy(clipboard = null, pendingPaste = null) } }

    fun paste() {
        val state = _uiState.value
        val clipboard = state.clipboard ?: return
        if (!state.canPasteHere || isBusy()) return
        val destination = state.activeTab.currentLocation
        pasteCheckJob = viewModelScope.launch {
            repository.findConflicts(clipboard.items, destination, clipboard.mode).onSuccess { conflicts ->
                if (conflicts.isEmpty()) startTransfer(clipboard, destination, ConflictPolicy.SKIP)
                else _uiState.update { it.copy(pendingPaste = PendingPaste(clipboard, destination, conflicts)) }
            }.onFailure { e -> report(e, destination.value.substringAfterLast('/')) }
        }
    }
    fun resolveConflicts(policy: ConflictPolicy) { val pending = _uiState.value.pendingPaste ?: return; _uiState.update { it.copy(pendingPaste = null) }; startTransfer(pending.clipboard, pending.destination, policy) }
    fun dismissConflicts() { _uiState.update { it.copy(pendingPaste = null) } }

    private fun startTransfer(clipboard: Clipboard, destination: FileLocation, policy: ConflictPolicy) {
        val type = if (clipboard.mode == TransferMode.COPY) OperationType.COPY else OperationType.MOVE
        runOperation(type, onEnd = { it.copy(clipboard = null) }) { progress -> repository.transfer(clipboard.items, destination, clipboard.mode, policy, progress) }
    }

    fun delete(items: List<FileItem>) { if (items.isNotEmpty()) runOperation(OperationType.DELETE, onEnd = { it }) { repository.delete(items, it) } }
    fun extractZip(item: FileItem) {
        if (!item.isZip() || isBusy() || item.location !is FileLocation.DirectPath) return
        _uiState.update { it.copy(operation = RunningOperation(OperationType.EXTRACT), selection = emptySet()) }
        operationJob = viewModelScope.launch {
            var openPath: String? = null
            try {
                val result = repository.extractZip(item) { name -> _uiState.update { it.copy(operation = it.operation?.copy(currentName = name)) } }
                openPath = result.folderPath
                val failure = result.failure
                if (failure != null || result.skipped > 0) _uiState.update { it.copy(report = OperationResult(skipped = result.skipped, failures = listOfNotNull(failure))) }
            } finally { _uiState.update { it.copy(operation = null) }; openPath?.let { openFolder(it) } ?: refresh() }
        }
    }
    fun createFolder(name: String) { val parent = _uiState.value.activeTab.currentLocation; runAction(name) { repository.createFolder(parent, name) } }
    fun rename(item: FileItem, newName: String) { runAction(item.name) { repository.rename(item, newName) } }
    fun cancelOperation() { _uiState.update { it.copy(operation = it.operation?.copy(isCancelling = true)) }; operationJob?.cancel() }
    fun dismissReport() { _uiState.update { it.copy(report = null) } }
    private fun isBusy() = _uiState.value.operation != null

    private fun runOperation(type: OperationType, onEnd: (FilesUiState) -> FilesUiState, block: suspend ((String) -> Unit) -> OperationResult) {
        if (isBusy()) return
        _uiState.update { it.copy(operation = RunningOperation(type), selection = emptySet()) }
        operationJob = viewModelScope.launch {
            try { val result = block { name -> _uiState.update { it.copy(operation = it.operation?.copy(currentName = name)) } }; if (result.failures.isNotEmpty() || result.skipped > 0) _uiState.update { it.copy(report = result) } }
            finally { _uiState.update { onEnd(it.copy(operation = null)) }; refresh() }
        }
    }
    private fun runAction(name: String, block: suspend () -> Result<Unit>) { if (!isBusy()) viewModelScope.launch { block().onFailure { e -> report(e, name) }; clearSelection(); refresh() } }
    private fun report(error: Throwable, fallbackName: String) { val failure = if (error is FileOpException) FileFailure(error.itemName, error.reason) else FileFailure(fallbackName, FileErrorReason.IO); _uiState.update { it.copy(report = OperationResult(failures = listOf(failure))) } }
    private fun updateActiveTab(transform: (TabModel) -> TabModel) { _uiState.update { state -> state.copy(tabs = state.tabs.mapIndexed { i, tab -> if (i == state.activeTabIndex) transform(tab) else tab }, selection = emptySet()) }; refresh() }

    fun refresh() {
        val location = _uiState.value.activeTab.currentLocation
        loadJob?.cancel()
        _uiState.update { if (it.itemsLocation == location && it.listError == null) it else it.copy(items = emptyList(), itemsLocation = location, isLoading = true, listError = null) }
        loadJob = viewModelScope.launch {
            val result = repository.listFiles(location)
            ensureActive()
            val restricted = location is FileLocation.DirectPath && isSystemRestrictedPath(location.value, rootPath)
            result.onSuccess { files -> _uiState.update { state -> val existing = files.map { it.path }.toSet(); state.copy(items = files.sortedBy(state.sort), isLoading = false, listError = if (restricted && files.isEmpty()) ListError.RESTRICTED else null, selection = state.selection intersect existing) } }
                .onFailure { e ->
                    val error = when {
                        e is ShizukuException && e.error == ShizukuError.NOT_READY -> ListError.SHIZUKU_NOT_READY
                        e is ShizukuException -> ListError.SHIZUKU_FAILED
                        restricted -> ListError.RESTRICTED
                        else -> ListError.UNREADABLE
                    }
                    _uiState.update { it.copy(items = emptyList(), isLoading = false, listError = error, selection = emptySet()) }
                }
        }
    }
}
