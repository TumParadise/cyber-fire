package com.cyberfile.app.ui.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileOpException
import com.cyberfile.app.domain.model.OperationResult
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

/** Items waiting to be pasted. Shared by all tabs, so it works across tabs too. */
data class Clipboard(val items: List<FileItem>, val mode: TransferMode)

/** A paste that is waiting for the user to decide about duplicate names. */
data class PendingPaste(val clipboard: Clipboard, val destination: String, val conflicts: List<String>)

enum class OperationType { COPY, MOVE, DELETE, EXTRACT }

data class RunningOperation(
    val type: OperationType,
    val currentName: String = "",
    val isCancelling: Boolean = false
)

enum class ListError { RESTRICTED, UNREADABLE }

data class FilesUiState(
    val tabs: List<TabModel>,
    val activeTabIndex: Int = 0,
    val items: List<FileItem> = emptyList(),
    /** The folder that [items] belongs to. */
    val itemsPath: String? = null,
    val isLoading: Boolean = true,
    val listError: ListError? = null,
    val sort: SortOption = SortOption(),
    /** Paths of the selected items; selection mode is on while this is not empty. */
    val selection: Set<String> = emptySet(),
    val clipboard: Clipboard? = null,
    val pendingPaste: PendingPaste? = null,
    val operation: RunningOperation? = null,
    val report: OperationResult? = null
) {
    val activeTab: TabModel get() = tabs[activeTabIndex]
    val canGoBack: Boolean get() = activeTab.backStack.size > 1
    val selectedItems: List<FileItem> get() = items.filter { it.path in selection }
    val canWriteHere: Boolean
        get() = !isLoading && listError == null && itemsPath == activeTab.currentPath
}

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val repository: StorageRepository
) : ViewModel() {

    val rootPath: String = repository.rootPath

    private val _uiState = MutableStateFlow(
        FilesUiState(tabs = listOf(TabModel(backStack = listOf(repository.rootPath))))
    )
    val uiState: StateFlow<FilesUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var operationJob: Job? = null
    private var pasteCheckJob: Job? = null

    init {
        refresh()
    }

    // ---------- Tabs ----------

    fun selectTab(index: Int) {
        if (index !in _uiState.value.tabs.indices) return
        _uiState.update { it.copy(activeTabIndex = index, selection = emptySet()) }
        refresh()
    }

    fun addTab() {
        _uiState.update {
            it.copy(
                tabs = it.tabs + TabModel(backStack = listOf(rootPath)),
                activeTabIndex = it.tabs.size,
                selection = emptySet()
            )
        }
        refresh()
    }

    fun closeTab(index: Int) {
        val state = _uiState.value
        if (state.tabs.size <= 1 || index !in state.tabs.indices) return
        val newTabs = state.tabs.filterIndexed { i, _ -> i != index }
        val newActive = when {
            index < state.activeTabIndex -> state.activeTabIndex - 1
            index == state.activeTabIndex -> minOf(index, newTabs.lastIndex)
            else -> state.activeTabIndex
        }
        _uiState.update {
            it.copy(tabs = newTabs, activeTabIndex = newActive, selection = emptySet())
        }
        refresh()
    }

    // ---------- Navigation inside the active tab ----------

    fun openFolder(path: String) {
        if (_uiState.value.activeTab.currentPath == path) return
        updateActiveTab { it.copy(backStack = it.backStack + path) }
    }

    fun goBack() {
        if (!_uiState.value.canGoBack) return
        updateActiveTab { it.copy(backStack = it.backStack.dropLast(1)) }
    }

    // ---------- Sorting and selection ----------

    /** Choosing the current key again flips the direction. */
    fun sortBy(key: SortKey) {
        _uiState.update {
            val sort = if (it.sort.key == key) it.sort.copy(ascending = !it.sort.ascending)
            else SortOption(key)
            it.copy(sort = sort, items = it.items.sortedBy(sort))
        }
    }

    fun toggleSelection(item: FileItem) {
        _uiState.update {
            it.copy(
                selection = if (item.path in it.selection) it.selection - item.path
                else it.selection + item.path
            )
        }
    }

    fun selectAll() {
        _uiState.update { state -> state.copy(selection = state.items.map { it.path }.toSet()) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selection = emptySet()) }
    }

    // ---------- Copy / move ----------

    fun putOnClipboard(items: List<FileItem>, mode: TransferMode) {
        if (items.isEmpty()) return
        _uiState.update { it.copy(clipboard = Clipboard(items, mode), selection = emptySet()) }
    }

    fun clearClipboard() {
        pasteCheckJob?.cancel()
        _uiState.update { it.copy(clipboard = null, pendingPaste = null) }
    }

    fun paste() {
        val state = _uiState.value
        val clipboard = state.clipboard ?: return
        if (!state.canWriteHere || isBusy()) return
        val destination = state.activeTab.currentPath
        pasteCheckJob = viewModelScope.launch {
            repository.findConflicts(clipboard.items, destination, clipboard.mode)
                .onSuccess { conflicts ->
                    if (conflicts.isEmpty()) {
                        startTransfer(clipboard, destination, ConflictPolicy.SKIP)
                    } else {
                        _uiState.update {
                            it.copy(pendingPaste = PendingPaste(clipboard, destination, conflicts))
                        }
                    }
                }
                .onFailure { e -> report(e, destination.substringAfterLast('/')) }
        }
    }

    fun resolveConflicts(policy: ConflictPolicy) {
        val pending = _uiState.value.pendingPaste ?: return
        _uiState.update { it.copy(pendingPaste = null) }
        startTransfer(pending.clipboard, pending.destination, policy)
    }

    fun dismissConflicts() {
        _uiState.update { it.copy(pendingPaste = null) }
    }

    private fun startTransfer(clipboard: Clipboard, destination: String, policy: ConflictPolicy) {
        val type = if (clipboard.mode == TransferMode.COPY) OperationType.COPY else OperationType.MOVE
        runOperation(type, onEnd = { it.copy(clipboard = null) }) { onProgress ->
            repository.transfer(clipboard.items, destination, clipboard.mode, policy, onProgress)
        }
    }

    // ---------- Other file actions ----------

    /** Permanent delete: there is no recycle bin yet. */
    fun delete(items: List<FileItem>) {
        if (items.isEmpty()) return
        runOperation(OperationType.DELETE, onEnd = { it }) { onProgress ->
            repository.delete(items, onProgress)
        }
    }

    /** Extracts into a new folder next to the archive, then opens that folder. */
    fun extractZip(item: FileItem) {
        if (!item.isZip() || isBusy()) return
        _uiState.update {
            it.copy(operation = RunningOperation(OperationType.EXTRACT), selection = emptySet())
        }
        operationJob = viewModelScope.launch {
            var openPath: String? = null
            try {
                val result = repository.extractZip(item) { name ->
                    _uiState.update { it.copy(operation = it.operation?.copy(currentName = name)) }
                }
                openPath = result.folderPath
                val failure = result.failure
                if (failure != null || result.skipped > 0) {
                    _uiState.update {
                        it.copy(
                            report = OperationResult(
                                skipped = result.skipped,
                                failures = listOfNotNull(failure)
                            )
                        )
                    }
                }
            } finally {
                // Also runs on cancel, after the file work has actually stopped.
                _uiState.update { it.copy(operation = null) }
                openPath?.let { openFolder(it) } ?: refresh()
            }
        }
    }

    fun createFolder(name: String) {
        val parent = _uiState.value.activeTab.currentPath
        runAction(name) { repository.createFolder(parent, name) }
    }

    fun rename(item: FileItem, newName: String) {
        runAction(item.name) { repository.rename(item, newName) }
    }

    /** Stops after the current chunk. Items already finished stay as they are. */
    fun cancelOperation() {
        _uiState.update { it.copy(operation = it.operation?.copy(isCancelling = true)) }
        operationJob?.cancel()
    }

    fun dismissReport() {
        _uiState.update { it.copy(report = null) }
    }

    // ---------- Internals ----------

    private fun isBusy() = _uiState.value.operation != null

    private fun runOperation(
        type: OperationType,
        onEnd: (FilesUiState) -> FilesUiState,
        block: suspend ((String) -> Unit) -> OperationResult
    ) {
        if (isBusy()) return
        _uiState.update { it.copy(operation = RunningOperation(type), selection = emptySet()) }
        operationJob = viewModelScope.launch {
            try {
                val result = block { name ->
                    _uiState.update { it.copy(operation = it.operation?.copy(currentName = name)) }
                }
                if (result.failures.isNotEmpty() || result.skipped > 0) {
                    _uiState.update { it.copy(report = result) }
                }
            } finally {
                // Also runs on cancel, after the file work has actually stopped.
                _uiState.update { onEnd(it.copy(operation = null)) }
                refresh()
            }
        }
    }

    private fun runAction(name: String, block: suspend () -> Result<Unit>) {
        if (isBusy()) return
        viewModelScope.launch {
            block().onFailure { e -> report(e, name) }
            clearSelection()
            refresh()
        }
    }

    private fun report(error: Throwable, fallbackName: String) {
        val failure = if (error is FileOpException) FileFailure(error.itemName, error.reason)
        else FileFailure(fallbackName, FileErrorReason.IO)
        _uiState.update { it.copy(report = OperationResult(failures = listOf(failure))) }
    }

    private fun updateActiveTab(transform: (TabModel) -> TabModel) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.mapIndexed { i, tab ->
                    if (i == state.activeTabIndex) transform(tab) else tab
                },
                selection = emptySet()
            )
        }
        refresh()
    }

    /**
     * Reloads the active folder. Reloading the folder already on screen keeps the list visible
     * (so the scroll position survives); a different folder shows the spinner.
     */
    fun refresh() {
        val path = _uiState.value.activeTab.currentPath
        loadJob?.cancel()
        _uiState.update {
            if (it.itemsPath == path && it.listError == null) it
            else it.copy(items = emptyList(), itemsPath = path, isLoading = true, listError = null)
        }
        loadJob = viewModelScope.launch {
            val result = repository.listFiles(path)
            ensureActive()
            val restricted = isSystemRestrictedPath(path, rootPath)
            result
                .onSuccess { files ->
                    _uiState.update { state ->
                        val existing = files.map { it.path }.toSet()
                        state.copy(
                            items = files.sortedBy(state.sort),
                            isLoading = false,
                            listError = if (restricted && files.isEmpty()) ListError.RESTRICTED else null,
                            selection = state.selection intersect existing
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            items = emptyList(),
                            isLoading = false,
                            listError = if (restricted) ListError.RESTRICTED else ListError.UNREADABLE,
                            selection = emptySet()
                        )
                    }
                }
        }
    }
}
