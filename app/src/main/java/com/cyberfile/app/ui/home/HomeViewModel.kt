package com.cyberfile.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cyberfile.app.domain.model.StorageInfo
import com.cyberfile.app.domain.repository.StorageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val storageInfo: StorageInfo? = null,
    val isLoading: Boolean = true,
    val error: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val storageRepository: StorageRepository
) : ViewModel() {

    val rootPath: String = storageRepository.rootPath

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        loadStorageInfo()
    }

    fun loadStorageInfo() {
        viewModelScope.launch {
            // No spinner when refreshing numbers that are already on screen.
            _uiState.value = _uiState.value.copy(isLoading = _uiState.value.storageInfo == null)
            storageRepository.getStorageInfo()
                .onSuccess { info ->
                    _uiState.value = HomeUiState(storageInfo = info, isLoading = false)
                }
                .onFailure { e ->
                    _uiState.value = HomeUiState(isLoading = false, error = e.message)
                }
        }
    }
}
