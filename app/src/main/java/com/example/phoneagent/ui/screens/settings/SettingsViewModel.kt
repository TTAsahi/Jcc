package com.example.phoneagent.ui.screens.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val repo: SettingsRepository) : ViewModel() {

    private val _loadError = MutableStateFlow<String?>(null)
    /** 设置读取失败的原因；非空时界面显示错误而不是转圈。 */
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    /** 保存失败等一次性错误，由 Snackbar 显示后清除。 */
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    /** null 表示尚在加载（或加载失败，见 loadError）。 */
    val settings: StateFlow<AppSettings?> = repo.settings
        .catch { e ->
            Log.e(TAG, "读取设置失败", e)
            _loadError.value = "读取设置失败：${e.message ?: e.javaClass.simpleName}"
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            try {
                repo.update(transform)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "保存设置失败", e)
                _actionError.value = "保存设置失败：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** 恢复默认；风险提示是否已确认属于一次性状态，不随之重置。 */
    fun resetToDefaults() {
        update { AppSettings(riskAcknowledged = it.riskAcknowledged) }
    }

    fun dismissActionError() {
        _actionError.value = null
    }

    companion object {
        private const val TAG = "SettingsViewModel"

        fun factory(repo: SettingsRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { SettingsViewModel(repo) }
        }
    }
}
