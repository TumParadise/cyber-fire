package com.cyberfile.app.ui.analyzer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.StorageAnalysis
import com.cyberfile.app.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DuplicatePhase { IDLE, RUNNING, DONE, FAILED }

data class AnalyzerUiState(
    val isScanning: Boolean = true,
    /** Entries looked at so far while scanning. */
    val scanned: Int = 0,
    val analysis: StorageAnalysis? = null,
    val failed: Boolean = false,
    val duplicatePhase: DuplicatePhase = DuplicatePhase.IDLE,
    val duplicateCurrentName: String = "",
    val duplicates: List<DuplicateGroup> = emptyList()
)

/** Read-only: this screen never deletes or moves anything. */
@HiltViewModel
class AnalyzerViewModel @Inject constructor(
    private val repository: StorageRepository
) : ViewModel() {

    val rootPath: String = repository.rootPath

    private val _uiState = MutableStateFlow(AnalyzerUiState())
    val uiState: StateFlow<AnalyzerUiState> = _uiState.asStateFlow()

    private var scanJob: Job? = null
    private var duplicateJob: Job? = null

    /** A job that is no longer the latest must not touch the state (late progress callbacks). */
    @Volatile private var scanGeneration = 0
    @Volatile private var duplicateGeneration = 0

    init {
        scan()
    }

    fun scan() {
        scanJob?.cancel()
        duplicateJob?.cancel()
        duplicateGeneration++
        val id = ++scanGeneration
        _uiState.value = AnalyzerUiState(isScanning = true)
        scanJob = viewModelScope.launch {
            try {
                val analysis = repository.analyzeStorage { count ->
                    if (id == scanGeneration) _uiState.update { it.copy(scanned = count) }
                }
                if (id == scanGeneration) {
                    _uiState.update { it.copy(isScanning = false, analysis = analysis) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == scanGeneration) {
                    _uiState.update { it.copy(isScanning = false, failed = true) }
                }
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanGeneration++
        _uiState.update { it.copy(isScanning = false) }
    }

    fun findDuplicates() {
        val state = _uiState.value
        val candidates = state.analysis?.duplicateCandidates ?: return
        if (state.duplicatePhase == DuplicatePhase.RUNNING) return
        val id = ++duplicateGeneration
        _uiState.update {
            it.copy(
                duplicatePhase = DuplicatePhase.RUNNING,
                duplicateCurrentName = "",
                duplicates = emptyList()
            )
        }
        duplicateJob = viewModelScope.launch {
            try {
                val groups = repository.findDuplicates(candidates) { name ->
                    if (id == duplicateGeneration) {
                        _uiState.update { it.copy(duplicateCurrentName = name) }
                    }
                }
                if (id == duplicateGeneration) {
                    _uiState.update {
                        it.copy(duplicatePhase = DuplicatePhase.DONE, duplicates = groups)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == duplicateGeneration) {
                    _uiState.update { it.copy(duplicatePhase = DuplicatePhase.FAILED) }
                }
            }
        }
    }

    fun cancelDuplicates() {
        duplicateJob?.cancel()
        duplicateGeneration++
        _uiState.update { it.copy(duplicatePhase = DuplicatePhase.IDLE) }
    }
}
