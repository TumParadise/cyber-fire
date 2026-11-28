package com.cyberfile.app.ui.home

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.StorageInfo
import com.cyberfile.app.ui.components.SurfaceCard
import com.cyberfile.app.ui.components.icon
import com.cyberfile.app.ui.components.labelRes
import java.io.File

private data class QuickAccessItem(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val folder: String
)

private val quickAccessItems = listOf(
    QuickAccessItem(R.string.shortcut_images, Icons.Default.Image, "Pictures"),
    QuickAccessItem(R.string.shortcut_videos, Icons.Default.Movie, "Movies"),
    QuickAccessItem(R.string.shortcut_music, Icons.Default.MusicNote, "Music"),
    QuickAccessItem(R.string.shortcut_documents, Icons.Default.Description, "Documents"),
    QuickAccessItem(R.string.shortcut_downloads, Icons.Default.Download, "Download")
)

private const val QUICK_ACCESS_COLUMNS = 4

/** "Other" has no shortcut: it is everything that is not in a named category. */
private val homeCategories = FileCategory.entries.filter { it != FileCategory.OTHER }

@Composable
fun HomeScreen(
    onOpenFolder: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenCategory: (FileCategory) -> Unit,
    onOpenRecent: () -> Unit,
    onOpenAnalyzer: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.loadStorageInfo() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp)
    ) {
        SearchEntry(onClick = onSearch, modifier = Modifier.padding(bottom = 12.dp))
        StorageCard(
            state = state,
            onRetry = viewModel::loadStorageInfo,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        Text(
            text = stringResource(R.string.home_quick_access),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 10.dp)
        )
        SurfaceCard {
            quickAccessItems.chunked(QUICK_ACCESS_COLUMNS).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowItems.forEach { item ->
                        QuickAccessCell(
                            labelRes = item.labelRes,
                            icon = item.icon,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onOpenFolder(File(viewModel.rootPath, item.folder).absolutePath)
                            }
                        )
                    }
                    repeat(QUICK_ACCESS_COLUMNS - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.home_categories),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 10.dp)
        )
        SurfaceCard {
            homeCategories.chunked(QUICK_ACCESS_COLUMNS).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    rowItems.forEach { category ->
                        QuickAccessCell(
                            labelRes = category.labelRes(),
                            icon = category.icon(),
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenCategory(category) }
                        )
                    }
                    repeat(QUICK_ACCESS_COLUMNS - rowItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.home_tools),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 2.dp, top = 16.dp, bottom = 10.dp)
        )
        SurfaceCard {
            Row(modifier = Modifier.fillMaxWidth()) {
                QuickAccessCell(
                    labelRes = R.string.home_recent,
                    icon = Icons.Default.Schedule,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenRecent
                )
                QuickAccessCell(
                    labelRes = R.string.home_analyzer,
                    icon = Icons.Default.PieChart,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenAnalyzer
                )
                repeat(QUICK_ACCESS_COLUMNS - 2) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun StorageCard(
    state: HomeUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = state.storageInfo
    SurfaceCard(modifier = modifier) {
        Text(
            text = stringResource(R.string.home_storage_title),
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            text = stringResource(R.string.home_storage_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        when {
            state.isLoading -> CircularProgressIndicator()
            info == null -> {
                Text(text = state.error ?: stringResource(R.string.home_storage_error))
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.home_retry))
                }
            }
            else -> StorageSummary(info)
        }
    }
}

@Composable
private fun StorageSummary(info: StorageInfo) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(108.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${info.usedPercent}%",
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.home_used_percent_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(18.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(
                    R.string.home_total_format,
                    Formatter.formatFileSize(context, info.totalBytes)
                ),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "● " + stringResource(
                    R.string.home_used_format,
                    Formatter.formatFileSize(context, info.usedBytes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "● " + stringResource(
                    R.string.home_free_format,
                    Formatter.formatFileSize(context, info.freeBytes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { info.usedPercent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.outlineVariant
            )
        }
    }
}

@Composable
private fun QuickAccessCell(
    @StringRes labelRes: Int,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

@Composable
private fun SearchEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.home_search_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
