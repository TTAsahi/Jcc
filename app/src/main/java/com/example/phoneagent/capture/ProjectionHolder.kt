package com.example.phoneagent.capture

import android.media.projection.MediaProjection
import com.example.phoneagent.core.capture.ProjectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 当前有效的 MediaProjection。Android 14 起授权令牌不可复用：
 * 一旦 onStop，必须重新走授权弹窗，所以这里只保存「当前这一个」。
 */
object ProjectionHolder {
    private val _state = MutableStateFlow(ProjectionState.NONE)
    val state: StateFlow<ProjectionState> = _state.asStateFlow()

    @Volatile
    private var projection: MediaProjection? = null

    fun activeProjection(): MediaProjection? =
        if (_state.value == ProjectionState.ACTIVE) projection else null

    fun onStarted(p: MediaProjection) {
        projection = p
        _state.value = ProjectionState.ACTIVE
    }

    /** 系统或用户停止了录屏（MediaProjection.Callback.onStop）。 */
    fun onStopped() {
        projection = null
        _state.value = ProjectionState.REVOKED
    }

    /** 用户主动停止授权。 */
    fun requestStop() {
        projection?.stop()
    }
}
