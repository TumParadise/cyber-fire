package com.cyberfile.app.ui.analyzer

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.CategoryStat
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.StorageAnalysis
import com.cyberfile.app.ui.components.SurfaceCard
import com.cyberfile.app.ui.components.icon
import com.cyberfile.app.ui.components.labelRes
import com.cyberfile.app.ui.files.openFile
import com.cyberfile.app.ui.search.FileResultRow

/** One line of the flattened duplicate list. */
private sealed interface DuplicateEntry {
    data class Header(val index: Int, val group: DuplicateGroup) : DuplicateEntry
    data class Row(val item: FileItem) : DuplicateEntry
}

private fun flatten(groups: List<DuplicateGroup>): List<DuplicateEntry> =
    groups.flatMapIndexed { index, group ->
        listOf<DuplicateEntry>(DuplicateEntry.Header(index, group)) +
            group.files.map { DuplicateEntry.Row(it) }
    }

@Composable
fun AnalyzerScreen(
    onBack: () -> Unit,
    /** Show this folder in the Files tab. */
    onOpenLocation: (String) -> Unit,
    viewModel: AnalyzerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val analysis = state.analysis
    val duplicateEntries = remember(state.duplicates) { flatten(state.duplicates) }
    val openItem: (FileItem) -> Unit = { item -> openFile(context, item) }
    val openLocation: (FileItem) -> Unit = { item ->
        onOpenLocation(item.path.substringBeforeLast('/'))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }
            Text(
                text = stringResource(R.string.analyzer_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = viewModel::scan, enabled = !state.isScanning) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.files_refresh)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            when {
                state.isScanning -> item(key = "scanning") {
                    SurfaceCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp
                            )
                            Text(
                                text = stringResource(R.string.analyzer_scanning, state.scanned),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp)
                            )
                            TextButton(onClick = viewModel::cancelScan) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    }
                }
                analysis == null -> item(key = "no-analysis") {
                    SurfaceCard {
                        Text(
                            text = stringResource(
                                if (state.failed) R.string.analyzer_failed
                                else R.string.analyzer_cancelled
                            )
                        )
                        TextButton(onClick = viewModel::scan) {
                            Text(stringResource(R.string.analyzer_scan_again))
                        }
                    }
                }
                else -> {
                    summaryItems(analysis)
                    largestItems(analysis, viewModel.rootPath, openItem, openLocation)
                    duplicateItems(
                        state = state,
                        entries = duplicateEntries,
                        rootPath = viewModel.rootPath,
                        onFind = viewModel::findDuplicates,
                        onCancel = viewModel::cancelDuplicates,
                        onOpen = openItem,
                        onOpenLocation = openLocation
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.summaryItems(analysis: StorageAnalysis) {
    item(key = "summary") {
        val context = LocalContext.current
        SurfaceCard(modifier = Modifier.padding(bottom = 12.dp)) {
            Text(
                text = stringResource(R.string.analyzer_summary_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(
                    R.string.analyzer_summary_format,
                    analysis.totalFiles,
                    Formatter.formatFileSize(context, analysis.totalBytes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (analysis.skippedFolders > 0) {
                Text(
                    text = stringResource(R.string.search_skipped_folders, analysis.skippedFolders),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            analysis.categories.forEach { stat ->
                CategoryBar(stat = stat, totalBytes = analysis.totalBytes)
            }
        }
    }
}

@Composable
private fun CategoryBar(stat: CategoryStat, totalBytes: Long) {
    val context = LocalContext.current
    val fraction = if (totalBytes == 0L) 0f else (stat.bytes.toDouble() / totalBytes).toFloat()
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = stat.category.icon(),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(stat.category.labelRes()),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = stringResource(R.string.analyzer_file_count, stat.count),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = Formatter.formatFileSize(context, stat.bytes) +
                    "  (" + (fraction * 100).toInt() + "%)",
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
            color = MaterialTheme.colorScheme.secondary,
            trackColor = MaterialTheme.colorScheme.outlineVariant
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.largestItems(
    analysis: StorageAnalysis,
    rootPath: String,
    onOpen: (FileItem) -> Unit,
    onOpenLocation: (FileItem) -> Unit
) {
    if (analysis.largest.isEmpty()) return
    item(key = "largest-title") {
        Text(
            text = stringResource(R.string.analyzer_largest_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 2.dp, top = 4.dp, bottom = 4.dp)
        )
    }
    items(analysis.largest, key = { "largest:" + it.path }) { item ->
        FileResultRow(
            item = item,
            rootPath = rootPath,
            onClick = { onOpen(item) },
            onOpenLocation = { onOpenLocation(item) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.duplicateItems(
    state: AnalyzerUiState,
    entries: List<DuplicateEntry>,
    rootPath: String,
    onFind: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (FileItem) -> Unit,
    onOpenLocation: (FileItem) -> Unit
) {
    val candidateCount = state.analysis?.duplicateCandidates?.size ?: 0
    item(key = "dup-title") {
        Text(
            text = stringResource(R.string.analyzer_duplicates_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 4.dp)
        )
    }
    item(key = "dup-control") {
        SurfaceCard {
            Text(
                text = stringResource(R.string.analyzer_duplicates_explain, candidateCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            when (state.duplicatePhase) {
                DuplicatePhase.IDLE, DuplicatePhase.FAILED -> {
                    if (state.duplicatePhase == DuplicatePhase.FAILED) {
                        Text(
                            text = stringResource(R.string.analyzer_duplicates_failed),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Button(onClick = onFind, enabled = candidateCount > 1) {
                        Text(stringResource(R.string.analyzer_duplicates_start))
                    }
                }
                DuplicatePhase.RUNNING -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = stringResource(
                            R.string.analyzer_duplicates_checking, state.duplicateCurrentName
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                    )
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                }
                DuplicatePhase.DONE -> {
                    val wasted = state.duplicates.sumOf { it.wastedBytes }
                    val context = androidx.compose.ui.platform.LocalContext.current
                    Text(
                        text = if (state.duplicates.isEmpty()) {
                            stringResource(R.string.analyzer_duplicates_none)
                        } else {
                            stringResource(
                                R.string.analyzer_duplicates_summary,
                                state.duplicates.size,
                                Formatter.formatFileSize(context, wasted)
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.analyzer_duplicates_manual),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    items(
        entries,
        key = {
            when (it) {
                is DuplicateEntry.Header -> "dupg:" + it.index
                is DuplicateEntry.Row -> "dup:" + it.item.path
            }
        }
    ) { entry ->
        when (entry) {
            is DuplicateEntry.Header -> {
                val context = androidx.compose.ui.platform.LocalContext.current
                Text(
                    text = stringResource(
                        R.string.analyzer_duplicate_group,
                        entry.index + 1,
                        entry.group.files.size,
                        Formatter.formatFileSize(context, entry.group.sizeBytes)
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 2.dp)
                )
            }
            is DuplicateEntry.Row -> {
                FileResultRow(
                    item = entry.item,
                    rootPath = rootPath,
                    onClick = { onOpen(entry.item) },
                    onOpenLocation = { onOpenLocation(entry.item) }
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
        }
    }
}
