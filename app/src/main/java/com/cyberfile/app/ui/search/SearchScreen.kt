package com.cyberfile.app.ui.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.ui.components.labelRes
import com.cyberfile.app.ui.files.openFile

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    /** Show this folder in the Files tab. */
    onOpenLocation: (String) -> Unit,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var showFilters by remember { mutableStateOf(true) }
    val isFreeSearch = viewModel.mode == SearchMode.SEARCH

    val title = when (viewModel.mode) {
        SearchMode.SEARCH -> stringResource(R.string.search_title)
        SearchMode.RECENT -> stringResource(R.string.recent_title)
        SearchMode.CATEGORY -> stringResource(
            (state.params.category ?: FileCategory.OTHER).labelRes()
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            if (isFreeSearch) {
                IconButton(onClick = { showFilters = !showFilters }) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.search_toggle_filters),
                        tint = if (showFilters) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            SearchSortMenu(
                sort = state.sort,
                onSort = viewModel::sortBy
            )
        }

        OutlinedTextField(
            value = state.params.text,
            onValueChange = viewModel::setText,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (state.params.text.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setText("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.search_clear)
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            shape = RoundedCornerShape(16.dp)
        )

        if (isFreeSearch && showFilters) {
            Spacer(modifier = Modifier.height(8.dp))
            FilterPanel(state = state, viewModel = viewModel)
        }

        Spacer(modifier = Modifier.height(8.dp))
        StatusLine(state = state, onStop = viewModel::stop, onRetry = viewModel::retry)
        Spacer(modifier = Modifier.height(4.dp))

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(
                1.dp, MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            ResultsBody(
                state = state,
                isFreeSearch = isFreeSearch,
                rootPath = viewModel.rootPath,
                onOpen = { item ->
                    if (item.isDirectory) onOpenLocation(item.path) else openFile(context, item)
                },
                onOpenLocation = { item ->
                    onOpenLocation(item.path.substringBeforeLast('/'))
                }
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun ResultsBody(
    state: SearchUiState,
    isFreeSearch: Boolean,
    rootPath: String,
    onOpen: (FileItem) -> Unit,
    onOpenLocation: (FileItem) -> Unit
) {
    when {
        state.results.isNotEmpty() -> LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(state.results, key = { it.path }) { item ->
                FileResultRow(
                    item = item,
                    rootPath = rootPath,
                    onClick = { onOpen(item) },
                    onOpenLocation = { onOpenLocation(item) }
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }
        }
        state.isSearching -> Unit
        state.failed -> CenteredMessage(stringResource(R.string.search_failed))
        state.finished -> CenteredMessage(stringResource(R.string.search_none))
        isFreeSearch -> CenteredMessage(stringResource(R.string.search_prompt))
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp)
        )
    }
}

@Composable
private fun StatusLine(state: SearchUiState, onStop: () -> Unit, onRetry: () -> Unit) {
    when {
        state.isSearching -> Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = stringResource(R.string.search_status_searching, state.scanned),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp)
            )
            TextButton(onClick = onStop) { Text(stringResource(R.string.search_stop)) }
        }
        state.failed -> Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text(stringResource(R.string.home_retry)) }
        }
        state.finished -> Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.search_found_count, state.results.size),
                style = MaterialTheme.typography.labelMedium
            )
            if (state.truncated) {
                Text(
                    text = stringResource(R.string.search_truncated, SEARCH_RESULT_LIMIT),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.skippedFolders > 0) {
                Text(
                    text = stringResource(R.string.search_skipped_folders, state.skippedFolders),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FilterPanel(state: SearchUiState, viewModel: SearchViewModel) {
    val params = state.params
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (viewModel.folderPath.isNotEmpty()) {
            ChipRow {
                FilterChip(
                    selected = !params.wholeDevice,
                    onClick = { viewModel.setWholeDevice(false) },
                    label = {
                        val folderName =
                            if (viewModel.folderPath == viewModel.rootPath) {
                                stringResource(R.string.files_root_title)
                            } else {
                                viewModel.folderPath.substringAfterLast('/')
                            }
                        Text(
                            stringResource(R.string.search_scope_folder, folderName),
                            maxLines = 1
                        )
                    }
                )
                FilterChip(
                    selected = params.wholeDevice,
                    onClick = { viewModel.setWholeDevice(true) },
                    label = { Text(stringResource(R.string.search_scope_device)) }
                )
            }
        }
        ChipRow {
            FilterChip(
                selected = params.category == null,
                onClick = { viewModel.setCategory(null) },
                label = { Text(stringResource(R.string.category_all)) }
            )
            FileCategory.entries.forEach { category ->
                FilterChip(
                    selected = params.category == category,
                    onClick = {
                        viewModel.setCategory(if (params.category == category) null else category)
                    },
                    label = { Text(stringResource(category.labelRes())) }
                )
            }
        }
        ChipRow {
            SizeFilter.entries.forEach { filter ->
                FilterChip(
                    selected = params.sizeFilter == filter,
                    onClick = { viewModel.setSize(filter) },
                    label = { Text(stringResource(filter.labelRes)) }
                )
            }
        }
        ChipRow {
            DateFilter.entries.forEach { filter ->
                FilterChip(
                    selected = params.dateFilter == filter,
                    onClick = { viewModel.setDate(filter) },
                    label = { Text(stringResource(filter.labelRes)) }
                )
            }
        }
        OutlinedTextField(
            value = params.extensionsText,
            onValueChange = viewModel::setExtensions,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_extension_hint)) },
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        content()
    }
}

@Composable
private fun SearchSortMenu(sort: com.cyberfile.app.domain.model.SortOption, onSort: (SortKey) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Sort,
                contentDescription = stringResource(R.string.files_sort)
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(
                SortKey.NAME to R.string.sort_name,
                SortKey.DATE to R.string.sort_date,
                SortKey.SIZE to R.string.sort_size,
                SortKey.TYPE to R.string.sort_type
            ).forEach { (key, labelRes) ->
                val arrow = if (sort.key == key) (if (sort.ascending) "  ↑" else "  ↓") else ""
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes) + arrow) },
                    onClick = {
                        expanded = false
                        onSort(key)
                    }
                )
            }
        }
    }
}
