package com.ai.assistance.operit.ui.features.update.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
class UpdateViewModel(private val context: Context) : ViewModel() {
    
    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Loading)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()
    
    fun loadUpdates() { _uiState.value = UpdateUiState.Success(emptyList()) }

    init { loadUpdates() }
}

/**
 * 更新界面的UI状态
 */
sealed class UpdateUiState {
    object Loading : UpdateUiState()
    data class Success(val updates: List<UpdateInfo>) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}

