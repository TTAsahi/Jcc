package com.example.phoneagent.capture

import android.graphics.Bitmap
import android.util.Log
import com.example.phoneagent.core.capture.CaptureErrors
import com.example.phoneagent.core.capture.CapturePolicy
import com.example.phoneagent.core.capture.Downsample
import com.example.phoneagent.core.capture.FrameMeta
import com.example.phoneagent.core.capture.ProjectionState
import com.example.phoneagent.core.settings.CaptureBackend
import com.example.phoneagent.data.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class FrameSummary(val thumbnail: Bitmap, val meta: FrameMeta, val isSnapshot: Boolean)

data class CaptureUiState(
    val previewRunning: Boolean = false,
    /** 延时抓拍的剩余秒数；null 表示没有在倒计时。 */
    val countdownSec: Int? = null,
    val last: FrameSummary? = null,
    val error: String? = null,
)

/**
 * 实时预览与延时抓拍。运行在应用级协程作用域里，切到游戏界面后仍会继续，
 * 这样才能验证「金铲铲能被截到画面」（SPEC 十 M1）。
 */
class CaptureController(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val accessibilitySource: AccessibilityScreenshotSource,
    private val projectionSource: MediaProjectionSource,
) {
    private val _state = MutableStateFlow(CaptureUiState())
    val state: StateFlow<CaptureUiState> = _state.asStateFlow()

    private var previewJob: Job? = null
    private var snapshotJob: Job? = null

    init {
        scope.launch {
            ProjectionHolder.state.collect { s ->
                if (s != ProjectionState.ACTIVE) projectionSource.release()
            }
        }
    }

    private suspend fun currentSource(): FrameSource =
        when (settingsRepository.settings.first().captureBackend) {
            CaptureBackend.ACCESSIBILITY -> accessibilitySource
            CaptureBackend.MEDIA_PROJECTION -> projectionSource
        }

    fun startPreview() {
        if (previewJob?.isActive == true) return
        _state.update { it.copy(previewRunning = true, error = null) }
        previewJob = scope.launch {
            try {
                while (isActive) {
                    try {
                        publish(currentSource().captureOnce(SaveTarget.PREVIEW), isSnapshot = false)
                    } catch (e: CaptureException) {
                        _state.update { it.copy(error = e.message) }
                        if (CaptureErrors.isFatalForLoop(e.kind)) break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "预览采集异常", e)
                        _state.update { it.copy(error = "采集异常：${e.message ?: e.javaClass.simpleName}") }
                    }
                    delay(CapturePolicy.PREVIEW_INTERVAL_MS)
                }
            } finally {
                _state.update { it.copy(previewRunning = false) }
            }
        }
    }

    fun stopPreview() {
        previewJob?.cancel()
        previewJob = null
    }

    /** 倒计时结束后截一张并保存；倒计时期间用户可以切到游戏。 */
    fun snapshotAfter(delaySec: Int) {
        snapshotJob?.cancel()
        _state.update { it.copy(error = null) }
        snapshotJob = scope.launch {
            try {
                for (s in delaySec downTo 1) {
                    _state.update { it.copy(countdownSec = s) }
                    delay(1000L)
                }
                _state.update { it.copy(countdownSec = null) }
                publish(currentSource().captureOnce(SaveTarget.SNAPSHOT), isSnapshot = true)
            } catch (e: CaptureException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "抓拍异常", e)
                _state.update { it.copy(error = "抓拍异常：${e.message ?: e.javaClass.simpleName}") }
            } finally {
                _state.update { it.copy(countdownSec = null) }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    private fun publish(frame: Frame, isSnapshot: Boolean) {
        val meta = frame.meta
        try {
            val (tw, th) = Downsample.targetSize(frame.bitmap.width, frame.bitmap.height, THUMBNAIL_LONG_SIDE)
            val source = frame.bitmap
            // createScaledBitmap 在尺寸相同时会返回原对象，而 frame 稍后会被 recycle，所以这种情况要拷贝
            val thumb = if (tw == source.width && th == source.height) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                Bitmap.createScaledBitmap(source, tw, th, true)
            }
            _state.update { it.copy(last = FrameSummary(thumb, meta, isSnapshot), error = null) }
        } finally {
            frame.recycle()
        }
    }

    private companion object {
        const val TAG = "CaptureController"
        const val THUMBNAIL_LONG_SIDE = 640
    }
}
