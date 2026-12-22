package com.example.phoneagent.capture

import android.graphics.Bitmap
import com.example.phoneagent.core.capture.CaptureErrorKind
import com.example.phoneagent.core.capture.CaptureErrors
import com.example.phoneagent.core.capture.FrameMeta

/**
 * 一帧画面。bitmap 是已涂黑的全尺寸 ARGB_8888 软件位图；
 * 未涂黑的原图只存在于磁盘（meta.originalPath）。调用方用完必须 recycle()。
 */
class Frame(val bitmap: Bitmap, val meta: FrameMeta) {
    fun recycle() {
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

/** 采集失败；message 已经是面向用户的中文提示。 */
class CaptureException(
    val kind: CaptureErrorKind,
    detail: String? = null,
    cause: Throwable? = null,
) : Exception(CaptureErrors.message(kind, detail), cause)

/** 落盘目录：预览帧只保留最近一批；抓拍帧不自动清理（样本库在 M3 接手）。 */
enum class SaveTarget(val dirName: String) {
    PREVIEW("preview"),
    SNAPSHOT("snapshots"),
}
