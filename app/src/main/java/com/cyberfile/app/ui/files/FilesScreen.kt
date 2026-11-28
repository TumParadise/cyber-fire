package com.cyberfile.app.ui.files

import android.content.Intent
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.model.isSystemRestrictedPath
import com.cyberfile.app.domain.model.isZip
import java.text.DateFormat
import java.util.Date

private sealed interface FileDialog {
    data class Actions(val item: FileItem) : FileDialog
    data class Details(val item: FileItem) : FileDialog
    data class Rename(val item: FileItem) : FileDialog
    data class ConfirmDelete(val items: List<FileItem>) : FileDialog
    data object CreateFolder : FileDialog
}

@Composable
fun FilesScreen(viewModel: FilesViewModel, onSearch: (String) -> Unit) {
    val state by viewModel.uiState.collectAsState()
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    val context = LocalContext.current
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.onSuccess {
                viewModel.openDocumentTree(uri.toString())
            }.onFailure {
                Toast.makeText(context, "ไม่สามารถเก็บสิทธิ์โฟลเดอร์นี้ได้", Toast.LENGTH_LONG).show()
            }
        }
    }
    val scrollStates = remember { mutableMapOf<String, LazyListState>() }
    val selecting = state.selection.isNotEmpty()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    BackHandler(enabled = selecting || state.canGoBack) { if (selecting) viewModel.clearSelection() else viewModel.goBack() }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 6.dp)) {
        TabsRow(state, viewModel.rootPath, viewModel::selectTab, viewModel::closeTab, viewModel::addTab)
        if (selecting) SelectionHeader(state.selection.size, viewModel::clearSelection, viewModel::selectAll)
        else PathRow(
            state, viewModel.rootPath, viewModel::goBack, viewModel::sortBy, viewModel::refresh,
            onSearch = { if (state.activeTab.currentLocation is FileLocation.DirectPath) onSearch(state.activeTab.currentPath) },
            onCreateFolder = { dialog = FileDialog.CreateFolder },
            onOpenDocumentTree = { folderPicker.launch(null) }
        )
        FileListCard(
            state,
            scrollStates.getOrPut(state.activeTab.id + "|" + state.activeTab.currentPath) { LazyListState() },
            Modifier.weight(1f),
            onItemClick = { item -> when { selecting -> viewModel.toggleSelection(item); item.isDirectory -> viewModel.openFolder(item); else -> openAnyFile(context, item) } },
            onItemLongClick = viewModel::toggleSelection,
            onMore = { dialog = FileDialog.Actions(it) }
        )
        val clipboard = state.clipboard
        if (selecting) {
            val selected = state.selectedItems
            // Android/data and Android/obb (and the two folders themselves) must never be moved, shared or deleted here.
            val canChange = !state.isReadOnly && selected.none { isSystemRestrictedPath(it.path, viewModel.rootPath) }
            SelectionActions(canChange && selected.isNotEmpty() && selected.none { it.isDirectory }, canChange, { viewModel.putOnClipboard(selected, TransferMode.COPY) }, { viewModel.putOnClipboard(selected, TransferMode.MOVE) }, { shareFiles(context, selected) }, { dialog = FileDialog.ConfirmDelete(selected) })
        } else if (clipboard != null) PasteBar(clipboard, state.canPasteHere && state.operation == null, viewModel::clearClipboard, viewModel::paste)
        Spacer(Modifier.height(12.dp))
    }

    when (val current = dialog) {
        is FileDialog.Actions -> ActionsDialog(current.item, current.item.location is FileLocation.ShizukuPath || isSystemRestrictedPath(current.item.path, viewModel.rootPath), current.item.location is FileLocation.ShizukuPath || !isSystemRestrictedPath(current.item.path, viewModel.rootPath), { dialog = null }, { dialog = null; if (current.item.isDirectory) viewModel.openFolder(current.item) else openAnyFile(context, current.item) }, { dialog = null; shareFiles(context, listOf(current.item)) }, { dialog = null; viewModel.putOnClipboard(listOf(current.item), TransferMode.COPY) }, { dialog = null; viewModel.putOnClipboard(listOf(current.item), TransferMode.MOVE) }, if (current.item.isZip()) ({ dialog = null; viewModel.extractZip(current.item) }) else null, { dialog = FileDialog.Details(current.item) }, { dialog = FileDialog.Rename(current.item) }, { dialog = FileDialog.ConfirmDelete(listOf(current.item)) })
        is FileDialog.Details -> DetailsDialog(current.item) { dialog = null }
        is FileDialog.Rename -> NameDialog(stringResource(R.string.dialog_rename_title), current.item.name, stringResource(R.string.action_save), { dialog = null }) { viewModel.rename(current.item, it); dialog = null }
        is FileDialog.ConfirmDelete -> ConfirmDeleteDialog(current.items, { dialog = null }) { viewModel.delete(current.items); dialog = null }
        FileDialog.CreateFolder -> NameDialog(stringResource(R.string.dialog_new_folder_title), "", stringResource(R.string.action_create), { dialog = null }) { viewModel.createFolder(it); dialog = null }
        null -> Unit
    }
    state.pendingPaste?.let { ConflictDialog(it, viewModel::resolveConflicts, viewModel::dismissConflicts) }
    state.operation?.let { OperationDialog(it, viewModel::cancelOperation) }
    state.report?.let { ReportDialog(it, viewModel::dismissReport) }
}

@Composable
private fun TabsRow(state: FilesUiState, rootPath: String, onSelect: (Int) -> Unit, onClose: (Int) -> Unit, onAdd: () -> Unit) {
    val closable = state.tabs.size > 1
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        state.tabs.forEachIndexed { index, tab ->
            FilterChip(selected = index == state.activeTabIndex, onClick = { onSelect(index) }, label = { Text(tabTitle(tab.currentPath, rootPath), maxLines = 1) }, trailingIcon = if (closable) ({ Icon(Icons.Default.Close, stringResource(R.string.files_close_tab), Modifier.size(18.dp).clickable { onClose(index) }) }) else null, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer))
            Spacer(Modifier.width(6.dp))
        }
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, stringResource(R.string.files_new_tab), tint = MaterialTheme.colorScheme.primary) }
    }
}

@Composable private fun tabTitle(path: String, rootPath: String): String = if (path == rootPath) stringResource(R.string.files_root_title) else if (path.startsWith("content://")) "SAF" else path.substringAfterLast('/')

@Composable
private fun PathRow(state: FilesUiState, rootPath: String, onUp: () -> Unit, onSort: (SortKey) -> Unit, onRefresh: () -> Unit, onSearch: () -> Unit, onCreateFolder: () -> Unit, onOpenDocumentTree: () -> Unit) {
    val location = state.activeTab.currentLocation
    val breadcrumb = if (location is FileLocation.DocumentUri) "SAF" else stringResource(R.string.files_root_title) + state.activeTab.currentPath.removePrefix(rootPath).replace("/", "  ›  ") + if (location is FileLocation.ShizukuPath) "  " + stringResource(R.string.files_read_only) else ""
    Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 12.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onUp, enabled = state.canGoBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.files_up)) }
        val scroll = rememberScrollState(); LaunchedEffect(breadcrumb, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
        Text(breadcrumb, Modifier.weight(1f).horizontalScroll(scroll), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
        IconButton(onClick = onOpenDocumentTree) { Icon(Icons.Default.Folder, "เปิดโฟลเดอร์ผ่าน SAF", tint = MaterialTheme.colorScheme.primary) }
        IconButton(onClick = onSearch, enabled = location is FileLocation.DirectPath) { Icon(Icons.Default.Search, stringResource(R.string.files_search)) }
        SortMenu(state.sort, onSort, onRefresh)
        IconButton(onClick = onCreateFolder, enabled = state.canWriteHere) { Icon(Icons.Default.CreateNewFolder, stringResource(R.string.files_new_folder), tint = if (state.canWriteHere) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline) }
    }
}

@Composable
private fun FileListCard(state: FilesUiState, listState: LazyListState, modifier: Modifier = Modifier, onItemClick: (FileItem) -> Unit, onItemLongClick: (FileItem) -> Unit, onMore: (FileItem) -> Unit) {
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        when {
            state.isLoading -> CenteredBox { CircularProgressIndicator() }
            state.listError != null -> CenteredBox { Text(stringResource(when (state.listError) { ListError.RESTRICTED -> R.string.files_restricted; ListError.SHIZUKU_NOT_READY -> R.string.files_shizuku_not_ready; ListError.SHIZUKU_FAILED -> R.string.files_shizuku_failed; else -> R.string.files_read_error }), Modifier.padding(24.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            state.items.isEmpty() -> CenteredBox { Text(stringResource(R.string.files_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) { items(state.items, key = { it.path }) { item -> FileRow(item, state.selection.isNotEmpty(), item.path in state.selection, { onItemClick(item) }, { onItemLongClick(item) }, { onMore(item) }); HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) } }
        }
    }
}

@Composable private fun CenteredBox(content: @Composable () -> Unit) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() } }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(item: FileItem, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onMore: () -> Unit) {
    val context = LocalContext.current; val date = remember(item.lastModified) { formatDate(item.lastModified) }; val detail = if (item.isDirectory) date else Formatter.formatFileSize(context, item.sizeBytes) + " • " + date
    Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(start = 14.dp, top = 9.dp, bottom = 9.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) { Icon(if (item.isDirectory) Icons.Default.Folder else Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(item.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (selecting) Checkbox(selected, { onClick() }) else IconButton(onClick = onMore) { Icon(Icons.Default.MoreVert, stringResource(R.string.files_more), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun ActionsDialog(item: FileItem, readOnly: Boolean, canCopy: Boolean, onDismiss: () -> Unit, onOpen: () -> Unit, onShare: () -> Unit, onCopy: () -> Unit, onMove: () -> Unit, onExtract: (() -> Unit)?, onDetails: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { ActionButton(R.string.action_open, onOpen); if (!readOnly && !item.isDirectory) ActionButton(R.string.action_share, onShare); if (canCopy) ActionButton(R.string.action_copy, onCopy); if (!readOnly) { ActionButton(R.string.action_move, onMove); if (onExtract != null) ActionButton(R.string.action_extract, onExtract); ActionButton(R.string.action_rename, onRename) }; ActionButton(R.string.action_details, onDetails); if (!readOnly) ActionButton(R.string.action_delete, onDelete, true) } }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } })
}

@Composable private fun ActionButton(@StringRes labelRes: Int, onClick: () -> Unit, destructive: Boolean = false) { TextButton(onClick, Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)) { Text(stringResource(labelRes), Modifier.fillMaxWidth()) } }
@Composable private fun DetailsDialog(item: FileItem, onDismiss: () -> Unit) { val context = LocalContext.current; AlertDialog(onDismissRequest = onDismiss, title = { Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }, text = { Column { DetailLine(stringResource(R.string.details_type), stringResource(if (item.isDirectory) R.string.details_type_folder else R.string.details_type_file)); if (!item.isDirectory) DetailLine(stringResource(R.string.details_size), Formatter.formatFileSize(context, item.sizeBytes)); DetailLine(stringResource(R.string.details_modified), formatDate(item.lastModified)); DetailLine(stringResource(R.string.details_path), item.path) } }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } }) }
@Composable private fun DetailLine(label: String, value: String) { Column(Modifier.padding(bottom = 8.dp)) { Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, style = MaterialTheme.typography.bodyMedium) } }
@Composable private fun NameDialog(title: String, initialName: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) { var name by remember { mutableStateOf(initialName) }; val valid = name.isNotBlank() && '/' !in name; AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.dialog_name_label)) }, singleLine = true) }, confirmButton = { TextButton({ onConfirm(name) }, enabled = valid) { Text(confirmLabel) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }) }
@Composable private fun ConfirmDeleteDialog(items: List<FileItem>, onDismiss: () -> Unit, onConfirm: () -> Unit) { AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.dialog_delete_title)) }, text = { Text(items.singleOrNull()?.let { stringResource(R.string.dialog_delete_message, it.name) } ?: stringResource(R.string.dialog_delete_many_message, items.size)) }, confirmButton = { TextButton(onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.action_delete)) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }) }
/** Files inside Android/data and Android/obb open through Shizuku; all others through FileProvider. */
private fun openAnyFile(context: android.content.Context, item: FileItem) =
    if (item.location is FileLocation.ShizukuPath) openShizukuFile(context, item) else openFile(context, item)
private fun formatDate(timestamp: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))
