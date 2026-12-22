package com.example.phoneagent.ui.screens.health

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.phoneagent.AppContainer
import com.example.phoneagent.capture.CaptureUiState
import com.example.phoneagent.capture.PhoneAgentAccessibilityService
import com.example.phoneagent.capture.ProjectionHolder
import com.example.phoneagent.core.capture.PermissionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class CaptureViewModel(private val container: AppContainer) : ViewModel() {

    private val refreshTick = MutableStateFlow(0)
    private val reader = container.permissionReader

    /** 悬浮窗 / 通知权限没有变化回调，从系统设置页返回时靠 refresh() 重新读取。 */
    val permissions: StateFlow<PermissionSnapshot> = combine(
        PhoneAgentAccessibilityService.connected,
        ProjectionHolder.state,
        refreshTick,
    ) { connected, projection, _ -> reader.read(connected, projection) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            reader.read(PhoneAgentAccessibilityService.connected.value, ProjectionHolder.state.value),
        )

    val capture: StateFlow<CaptureUiState> = container.captureController.state

    fun refresh() {
        refreshTick.update { it + 1 }
    }

    fun startPreview() = container.captureController.startPreview()

    fun stopPreview() = container.captureController.stopPreview()

    fun snapshotAfter(sec: Int) = container.captureController.snapshotAfter(sec)

    fun dismissError() = container.captureController.dismissError()

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = CaptureViewModel(container) as T
        }
    }
}
