package com.cyberfile.app.ui.files

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.SortOption
import com.cyberfile.app.domain.model.TransferMode

private const val MAX_LISTED_NAMES = 20

@Composable
internal fun SortMenu(sort: SortOption, onSort: (SortKey) -> Unit, onRefresh: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.files_sort)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortKey.entries.forEach { key ->
                val arrow = when {
                    sort.key != key -> ""
                    sort.ascending -> "  ↑"
                    else -> "  ↓"
                }
                DropdownMenuItem(
                    text = { Text(stringResource(key.labelRes) + arrow) },
                    onClick = {
                        onSort(key)
                        expanded = false
                    }
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_refresh)) },
                onClick = {
                    onRefresh()
                    expanded = false
                }
            )
        }
    }
}

private val SortKey.labelRes: Int
    get() = when (this) {
        SortKey.NAME -> R.string.sort_name
        SortKey.DATE -> R.string.sort_date
        SortKey.SIZE -> R.string.sort_size
        SortKey.TYPE -> R.string.sort_type
    }

@Composable
internal fun SelectionHeader(count: Int, onClose: () -> Unit, onSelectAll: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 5.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, stringResource(R.string.selection_close))
        }
        Text(
            text = stringResource(R.string.selection_count, count),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium
        )
        TextButton(onClick = onSelectAll) { Text(stringResource(R.string.selection_all)) }
    }
}

@Composable
internal fun SelectionActions(
    canShare: Boolean,
    canChange: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        BarAction(Icons.Default.ContentCopy, R.string.action_copy, true, onCopy)
        BarAction(Icons.AutoMirrored.Filled.DriveFileMove, R.string.action_move, canChange, onMove)
        BarAction(Icons.Default.Share, R.string.action_share, canShare, onShare)
        BarAction(Icons.Default.Delete, R.string.action_delete, canChange, onDelete)
    }
}

@Composable
private fun BarAction(
    icon: ImageVector,
    @StringRes labelRes: Int,
    enabled: Boolean,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick, enabled = enabled) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null)
            Text(stringResource(labelRes), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun PasteBar(
    clipboard: Clipboard,
    canPaste: Boolean,
    onCancel: () -> Unit,
    onPaste: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(
                if (clipboard.mode == TransferMode.COPY) R.string.paste_copy_count
                else R.string.paste_move_count,
                clipboard.items.size
            ),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = onPaste, enabled = canPaste) {
            Text(stringResource(R.string.action_paste))
        }
    }
}

@Composable
internal fun ConflictDialog(
    pending: PendingPaste,
    onChoose: (ConflictPolicy) -> Unit,
    onDismiss: () -> Unit
) {
    val names = pending.conflicts.take(MAX_LISTED_NAMES).joinToString("\n") +
        if (pending.conflicts.size > MAX_LISTED_NAMES) "\n…" else ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.conflict_title, pending.conflicts.size)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(stringResource(R.string.conflict_message))
                Text(names, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                TextButton(onClick = { onChoose(ConflictPolicy.KEEP_BOTH) }) {
                    Text(stringResource(R.string.conflict_keep_both))
                }
                TextButton(onClick = { onChoose(ConflictPolicy.SKIP) }) {
                    Text(stringResource(R.string.conflict_skip))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
internal fun OperationDialog(operation: RunningOperation, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = {
            Text(
                stringResource(
                    when (operation.type) {
                        OperationType.COPY -> R.string.operation_copy
                        OperationType.MOVE -> R.string.operation_move
                        OperationType.DELETE -> R.string.operation_delete
                        OperationType.EXTRACT -> R.string.operation_extract
                    }
                )
            )
        },
        text = {
            Column {
                Text(operation.currentName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                )
                Text(
                    stringResource(R.string.operation_keep_open),
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel, enabled = !operation.isCancelling) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun ReportDialog(result: OperationResult, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (result.failures.isEmpty()) R.string.report_title
                    else R.string.dialog_error_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (result.succeeded > 0) {
                    Text(stringResource(R.string.report_succeeded, result.succeeded))
                }
                if (result.skipped > 0) {
                    Text(stringResource(R.string.report_skipped, result.skipped))
                }
                result.failures.take(MAX_LISTED_NAMES).forEach { failure ->
                    Text(
                        text = failure.name + ": " + stringResource(failure.reason.messageRes),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (result.failures.size > MAX_LISTED_NAMES) {
                    Text(
                        stringResource(
                            R.string.report_more, result.failures.size - MAX_LISTED_NAMES
                        )
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

private val FileErrorReason.messageRes: Int
    get() = when (this) {
        FileErrorReason.SOURCE_MISSING -> R.string.error_source_missing
        FileErrorReason.DESTINATION_MISSING -> R.string.error_destination_missing
        FileErrorReason.INTO_ITSELF -> R.string.error_into_itself
        FileErrorReason.ALREADY_EXISTS -> R.string.error_already_exists
        FileErrorReason.INVALID_NAME -> R.string.error_invalid_name
        FileErrorReason.SOURCE_NOT_REMOVED -> R.string.error_source_not_removed
        FileErrorReason.UNSUPPORTED -> R.string.error_unsupported
        FileErrorReason.UNSAFE_ARCHIVE -> R.string.error_unsafe_archive
        FileErrorReason.CORRUPT_ARCHIVE -> R.string.error_corrupt_archive
        FileErrorReason.NOT_ENOUGH_SPACE -> R.string.error_not_enough_space
        FileErrorReason.SHIZUKU_NOT_READY -> R.string.error_shizuku_not_ready
        FileErrorReason.IO -> R.string.error_io
    }
