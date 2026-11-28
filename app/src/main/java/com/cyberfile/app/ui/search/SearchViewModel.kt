package com.cyberfile.app.ui.search

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.SearchQuery
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.SortOption
import com.cyberfile.app.domain.model.parseExtensions
import com.cyberfile.app.domain.model.sortedBy
import com.cyberfile.app.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One screen, three uses: free search, one category across the device, most recent files. */
enum class SearchMode { SEARCH, CATEGORY, RECENT }

private const val MB = 1024L * 1024
private const val DAY_MS = 24L * 60 * 60 * 1000

enum class SizeFilter(val minBytes: Long?, val maxBytes: Long?, @StringRes val labelRes: Int) {
    ANY(null, null, R.string.size_any),
    UNDER_1MB(null, MB, R.string.size_under_1mb),
    OVER_1MB(MB, null, R.string.size_over_1mb),
    OVER_10MB(10 * MB, null, R.string.size_over_10mb),
    OVER_100MB(100 * MB, null, R.string.size_over_100mb),
    OVER_1GB(1024 * MB, null, R.string.size_over_1gb)
}

enum class DateFilter(val days: Int?, @StringRes val labelRes: Int) {
    ANY(null, R.string.date_any),
    DAY(1, R.string.date_day),
    WEEK(7, R.string.date_week),
    MONTH(30, R.string.date_month),
    YEAR(365, R.string.date_year)
}

data class SearchParams(
    val text: String = "",
    val extensionsText: String = "",
    val category: FileCategory? = null,
    val sizeFilter: SizeFilter = SizeFilter.ANY,
    val dateFilter: DateFilter = DateFilter.ANY,
    /** false = only inside the folder the search was opened from. */
    val wholeDevice: Boolean = true
)

data class SearchUiState(
    val mode: SearchMode,
    val params: SearchParams,
    val sort: SortOption,
    val results: List<FileItem> = emptyList(),
    val isSearching: Boolean = false,
    /** Entries looked at so far while searching. */
    val scanned: Int = 0,
    /** A search for the current filters has completed (so "no results" is true, not "not yet"). */
    val finished: Boolean = false,
    val truncated: Boolean = false,
    val skippedFolders: Int = 0,
    val failed: Boolean = false
)

const val SEARCH_RESULT_LIMIT = 1000
private const val TYPING_DELAY_MS = 350L

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: StorageRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    val rootPath: String = repository.rootPath

    val mode: SearchMode = savedStateHandle.get<String>("mode")
        ?.let { name -> SearchMode.entries.firstOrNull { it.name == name } }
        ?: SearchMode.SEARCH

    /** Folder the search was opened from (empty when opened from Home). */
    val folderPath: String = savedStateHandle.get<String>("path").orEmpty()

    private val _uiState = MutableStateFlow(
        SearchUiState(
            mode = mode,
            params = SearchParams(
                category = savedStateHandle.get<String>("category")
                    ?.let { name -> FileCategory.entries.firstOrNull { it.name == name } },
                wholeDevice = mode != SearchMode.SEARCH || folderPath.isEmpty()
            ),
            sort = if (mode == SearchMode.SEARCH) SortOption(SortKey.NAME, true)
            else SortOption(SortKey.DATE, false)
        )
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    /** Bumped for every new search; a search that is no longer the latest must not touch the state. */
    @Volatile private var generation = 0

    init {
        // Recent files and categories list something right away; free search waits for input.
        if (mode != SearchMode.SEARCH) scheduleSearch(0)
    }

    // ---------- Input ----------

    fun setText(text: String) = change(TYPING_DELAY_MS) { it.copy(text = text) }
    fun setExtensions(text: String) = change(TYPING_DELAY_MS) { it.copy(extensionsText = text) }
    fun setCategory(category: FileCategory?) = change(0) { it.copy(category = category) }
    fun setSize(filter: SizeFilter) = change(0) { it.copy(sizeFilter = filter) }
    fun setDate(filter: DateFilter) = change(0) { it.copy(dateFilter = filter) }
    fun setWholeDevice(whole: Boolean) = change(0) { it.copy(wholeDevice = whole) }

    private fun change(delayMs: Long, transform: (SearchParams) -> SearchParams) {
        _uiState.update { it.copy(params = transform(it.params)) }
        scheduleSearch(delayMs)
    }

    /** Choosing the current key again flips the direction. */
    fun sortBy(key: SortKey) {
        _uiState.update {
            val sort = if (it.sort.key == key) it.sort.copy(ascending = !it.sort.ascending)
            else SortOption(key)
            it.copy(sort = sort, results = it.results.sortedBy(sort))
        }
    }

    /** Stops a running search; whatever is on screen stays. */
    fun stop() {
        searchJob?.cancel()
        generation++
        _uiState.update { it.copy(isSearching = false) }
    }

    fun retry() = scheduleSearch(0)

    // ---------- Search ----------

    private fun scheduleSearch(delayMs: Long) {
        searchJob?.cancel()
        val state = _uiState.value
        val params = state.params
        val query = buildQuery(params)
        val id = ++generation

        if (mode == SearchMode.SEARCH && query.isEmpty) {
            _uiState.update {
                it.copy(
                    results = emptyList(), isSearching = false, scanned = 0, finished = false,
                    truncated = false, skippedFolders = 0, failed = false
                )
            }
            return
        }

        _uiState.update { it.copy(isSearching = true, scanned = 0, finished = false, failed = false) }
        val start = if (params.wholeDevice || folderPath.isEmpty()) rootPath else folderPath
        searchJob = viewModelScope.launch {
            try {
                if (delayMs > 0) delay(delayMs)
                val outcome = repository.search(
                    startPath = start,
                    query = query,
                    limit = SEARCH_RESULT_LIMIT,
                    newestFirst = mode != SearchMode.SEARCH,
                    onProgress = { count ->
                        if (id == generation) _uiState.update { it.copy(scanned = count) }
                    }
                )
                if (id == generation) {
                    _uiState.update {
                        it.copy(
                            results = outcome.items.sortedBy(it.sort),
                            isSearching = false,
                            finished = true,
                            truncated = outcome.truncated,
                            skippedFolders = outcome.skippedFolders
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == generation) {
                    _uiState.update {
                        it.copy(results = emptyList(), isSearching = false, failed = true)
                    }
                }
            }
        }
    }

    private fun buildQuery(params: SearchParams): SearchQuery = SearchQuery(
        text = params.text.trim(),
        extensions = parseExtensions(params.extensionsText),
        category = params.category,
        minSizeBytes = params.sizeFilter.minBytes,
        maxSizeBytes = params.sizeFilter.maxBytes,
        modifiedAfter = params.dateFilter.days?.let { System.currentTimeMillis() - it * DAY_MS },
        filesOnly = mode != SearchMode.SEARCH
    )
}
