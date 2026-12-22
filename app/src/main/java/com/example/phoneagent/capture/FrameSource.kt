package com.example.phoneagent.capture

import com.example.phoneagent.core.capture.CapturePolicy
import com.example.phoneagent.core.settings.CaptureBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** SPEC 二.1：对外只暴露 Flow<Frame> 与 captureOnce()。 */
interface FrameSource {
    val backend: CaptureBackend

    /** 冷流：被收集时按预览间隔循环采集；失败时抛出 CaptureException 终止流。 */
    val frames: Flow<Frame>

    suspend fun captureOnce(target: SaveTarget = SaveTarget.PREVIEW): Frame
}

abstract class BaseFrameSource : FrameSource {
    override val frames: Flow<Frame> = flow {
        while (true) {
            emit(captureOnce(SaveTarget.PREVIEW))
            delay(CapturePolicy.PREVIEW_INTERVAL_MS)
        }
    }
}
