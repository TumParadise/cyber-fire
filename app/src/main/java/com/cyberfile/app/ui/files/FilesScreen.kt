package com.cyberfile.app.ui.files

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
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
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.TransferMode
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
fun FilesScreen(
    viewModel: FilesViewModel,
    /** Opens search limited to the given (current) folder. */
    onSearch: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    val context = LocalContext.current
    // One scroll position per tab and folder, so going back returns to the same place.
    val scrollStates = remember { mutableMapOf<String, LazyListState>() }
    val selecting = state.selection.isNotEmpty()

    // Files may have changed while another app or screen was in front.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    BackHandler(enabled = selecting || state.canGoBack) {
        if (selecting) viewModel.clearSelection() else viewModel.goBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp)
    ) {
        TabsRow(
            state = state,
            rootPath = viewModel.rootPath,
            onSelect = viewModel::selectTab,
            onClose = viewModel::closeTab,
            onAdd = viewModel::addTab
        )
        if (selecting) {
            SelectionHeader(
                count = state.selection.size,
                onClose = viewModel::clearSelection,
                onSelectAll = viewModel::selectAll
            )
        } else {
            PathRow(
                state = state,
                rootPath = viewModel.rootPath,
                onUp = viewModel::goBack,
                onSort = viewModel::sortBy,
                onRefresh = viewModel::refresh,
                onSearch = { onSearch(state.activeTab.currentPath) },
                onCreateFolder = { dialog = FileDialog.CreateFolder }
            )
        }
        FileListCard(
            state = state,
            listState = scrollStates.getOrPut(
                state.activeTab.id + "|" + state.activeTab.currentPath
            ) { LazyListState() },
            modifier = Modifier.weight(1f),
            onItemClick = { item ->
                when {
                    selecting -> viewModel.toggleSelection(item)
                    item.isDirectory -> viewModel.openFolder(item.path)
                    else -> openFile(context, item)
                }
            },
            onItemLongClick = viewModel::toggleSelection,
            onMore = { item -> dialog = FileDialog.Actions(item) }
        )
        val clipboard = state.clipboard
        if (selecting) {
            val selected = state.selectedItems
            SelectionActions(
                canShare = selected.isNotEmpty() && selected.none { it.isDirectory },
                onCopy = { viewModel.putOnClipboard(selected, TransferMode.COPY) },
                onMove = { viewModel.putOnClipboard(selected, TransferMode.MOVE) },
                onShare = { shareFiles(context, selected) },
                onDelete = { dialog = FileDialog.ConfirmDelete(selected) }
            )
        } else if (clipboard != null) {
            PasteBar(
                clipboard = clipboard,
                canPaste = state.canWriteHere && state.operation == null,
                onCancel = viewModel::clearClipboard,
                onPaste = viewModel::paste
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }

    when (val current = dialog) {
        is FileDialog.Actions -> ActionsDialog(
            item = current.item,
            onDismiss = { dialog = null },
            onOpen = {
                dialog = null
                if (current.item.isDirectory) viewModel.openFolder(current.item.path)
                else openFile(context, current.item)
            },
            onShare = {
                dialog = null
                shareFiles(context, listOf(current.item))
            },
            onCopy = {
                dialog = null
                viewModel.putOnClipboard(listOf(current.item), TransferMode.COPY)
            },
            onMove = {
                dialog = null
                viewModel.putOnClipboard(listOf(current.item), TransferMode.MOVE)
            },
            onExtract = if (current.item.isZip()) {
                {
                    dialog = null
                    viewModel.extractZip(current.item)
                }
            } else null,
            onDetails = { dialog = FileDialog.Details(current.item) },
            onRename = { dialog = FileDialog.Rename(current.item) },
            onDelete = { dialog = FileDialog.ConfirmDelete(listOf(current.item)) }
        )
        is FileDialog.Details -> DetailsDialog(
            item = current.item,
            onDismiss = { dialog = null }
        )
        is FileDialog.Rename -> NameDialog(
            title = stringResource(R.string.dialog_rename_title),
            initialName = current.item.name,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { dialog = null },
            onConfirm = { name ->
                viewModel.rename(current.item, name)
                dialog = null
            }
        )
        is FileDialog.ConfirmDelete -> ConfirmDeleteDialog(
            items = current.items,
            onDismiss = { dialog = null },
            onConfirm = {
                viewModel.delete(current.items)
                dialog = null
            }
        )
        FileDialog.CreateFolder -> NameDialog(
            title = stringResource(R.string.dialog_new_folder_title),
            initialName = "",
            confirmLabel = stringResource(R.string.action_create),
            onDismiss = { dialog = null },
            onConfirm = { name ->
                viewModel.createFolder(name)
                dialog = null
            }
        )
        null -> Unit
    }

    state.pendingPaste?.let { pending ->
        ConflictDialog(
            pending = pending,
            onChoose = viewModel::resolveConflicts,
            onDismiss = viewModel::dismissConflicts
        )
    }
    state.operation?.let { OperationDialog(it, onCancel = viewModel::cancelOperation) }
    state.report?.let { ReportDialog(it, onDismiss = viewModel::dismissReport) }
}

@Composable
private fun TabsRow(
    state: FilesUiState,
    rootPath: String,
    onSelect: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onAdd: () -> Unit
) {
    val closable = state.tabs.size > 1
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        state.tabs.forEachIndexed { index, tab ->
            FilterChip(
                selected = index == state.activeTabIndex,
                onClick = { onSelect(index) },
                label = { Text(text = tabTitle(tab.currentPath, rootPath), maxLines = 1) },
                trailingIcon = if (closable) {
                    {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.files_close_tab),
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onClose(index) }
                        )
                    }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        IconButton(onClick = onAdd) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.files_new_tab),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun tabTitle(path: String, rootPath: String): String =
    if (path == rootPath) stringResource(R.string.files_root_title)
    else path.substringAfterLast('/')

@Composable
private fun PathRow(
    state: FilesUiState,
    rootPath: String,
    onUp: () -> Unit,
    onSort: (SortKey) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onCreateFolder: () -> Unit
) {
    val relative = state.activeTab.currentPath.removePrefix(rootPath)
    val breadcrumb = stringResource(R.string.files_root_title) + relative.replace("/", "  ›  ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 5.dp, bottom = 12.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onUp, enabled = state.canGoBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.files_up)
            )
        }
        val breadcrumbScroll = rememberScrollState()
        // Keep the current folder (the end of the path) in view.
        LaunchedEffect(breadcrumb, breadcrumbScroll.maxValue) {
            breadcrumbScroll.scrollTo(breadcrumbScroll.maxValue)
        }
        Text(
            text = breadcrumb,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(breadcrumbScroll),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        IconButton(onClick = onSearch) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = stringResource(R.string.files_search)
            )
        }
        SortMenu(sort = state.sort, onSort = onSort, onRefresh = onRefresh)
        IconButton(onClick = onCreateFolder, enabled = state.canWriteHere) {
            Icon(
                imageVector = Icons.Default.CreateNewFolder,
                contentDescription = stringResource(R.string.files_new_folder),
                tint = if (state.canWriteHere) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
private fun FileListCard(
    state: FilesUiState,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onMore: (FileItem) -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        when {
            state.isLoading -> CenteredBox { CircularProgressIndicator() }
            state.listError != null -> CenteredBox {
                Text(
                    text = stringResource(
                        if (state.listError == ListError.RESTRICTED) R.string.files_restricted
                        else R.string.files_read_error
                    ),
                    modifier = Modifier.padding(24.dp),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.items.isEmpty() -> CenteredBox {
                Text(
                    text = stringResource(R.string.files_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                items(state.items, key = { it.path }) { item ->
                    FileRow(
                        item = item,
                        selecting = state.selection.isNotEmpty(),
                        selected = item.path in state.selection,
                        onClick = { onItemClick(item) },
                        onLongClick = { onItemLongClick(item) },
                        onMore = { onMore(item) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    item: FileItem,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit
) {
    val context = LocalContext.current
    val date = remember(item.lastModified) { formatDate(item.lastModified) }
    val detail = if (item.isDirectory) date
    else Formatter.formatFileSize(context, item.sizeBytes) + " • " + date

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 14.dp, top = 9.dp, bottom = 9.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        } else {
            IconButton(onClick = onMore) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.files_more),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ActionsDialog(
    item: FileItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    /** Only for archives the app can extract; null hides the entry. */
    onExtract: (() -> Unit)?,
    onDetails: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            // Scrolls so every action stays reachable in landscape or with large fonts.
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                ActionButton(R.string.action_open, onOpen)
                if (!item.isDirectory) ActionButton(R.string.action_share, onShare)
                ActionButton(R.string.action_copy, onCopy)
                ActionButton(R.string.action_move, onMove)
                if (onExtract != null) ActionButton(R.string.action_extract, onExtract)
                ActionButton(R.string.action_rename, onRename)
                ActionButton(R.string.action_details, onDetails)
                ActionButton(R.string.action_delete, onDelete, destructive = true)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun ActionButton(
    @StringRes labelRes: Int,
    onClick: () -> Unit,
    destructive: Boolean = false
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (destructive) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary
        )
    ) {
        Text(text = stringResource(labelRes), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun DetailsDialog(item: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = item.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                DetailLine(
                    label = stringResource(R.string.details_type),
                    value = stringResource(
                        if (item.isDirectory) R.string.details_type_folder
                        else R.string.details_type_file
                    )
                )
                if (!item.isDirectory) {
                    DetailLine(
                        label = stringResource(R.string.details_size),
                        value = Formatter.formatFileSize(context, item.sizeBytes)
                    )
                }
                DetailLine(
                    label = stringResource(R.string.details_modified),
                    value = formatDate(item.lastModified)
                )
                DetailLine(
                    label = stringResource(R.string.details_path),
                    value = item.path
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(modifier = Modifier.padding(bottom = 8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun NameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    val valid = name.isNotBlank() && '/' !in name
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.dialog_name_label)) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = valid) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun ConfirmDeleteDialog(
    items: List<FileItem>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_delete_title)) },
        text = {
            Text(
                items.singleOrNull()
                    ?.let { stringResource(R.string.dialog_delete_message, it.name) }
                    ?: stringResource(R.string.dialog_delete_many_message, items.size)
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

private fun formatDate(timestamp: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))
