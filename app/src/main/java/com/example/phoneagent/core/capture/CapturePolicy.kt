package com.example.phoneagent.core.capture

import kotlin.math.max
import kotlin.math.roundToInt

/** 采集节流与重试参数（SPEC 二.1：按 ≥500ms 节流，限频错误退避 500ms 最多重试 2 次）。 */
object CapturePolicy {
    const val MIN_INTERVAL_MS: Long = 500L
    const val INTERVAL_RETRY_BACKOFF_MS: Long = 500L
    const val MAX_INTERVAL_RETRIES: Int = 2

    /** 预览循环的帧间隔（SPEC 没给数值，取 1 秒；不得小于 MIN_INTERVAL_MS）。 */
    const val PREVIEW_INTERVAL_MS: Long = 1000L

    /** 录屏后端等待首帧 / 新帧的上限（SPEC 没给数值）。 */
    const val IMAGE_WAIT_MS: Long = 2000L

    /** 距离上一次采集还要等多久才能再采；时钟回拨时最多等一个间隔。 */
    fun waitBeforeNextMs(lastAtMs: Long?, nowMs: Long): Long {
        if (lastAtMs == null) return 0L
        return (lastAtMs + MIN_INTERVAL_MS - nowMs).coerceIn(0L, MIN_INTERVAL_MS)
    }
}

/** 发送图降采样尺寸（SPEC 二.1：长边默认 1024，不放大）。 */
object Downsample {
    fun targetSize(width: Int, height: Int, longSide: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && longSide > 0) { "尺寸必须为正数" }
        val long = max(width, height)
        if (long <= longSide) return width to height
        val scale = longSide.toDouble() / long
        return if (width >= height) {
            longSide to max(1, (height * scale).roundToInt())
        } else {
            max(1, (width * scale).roundToInt()) to longSide
        }
    }
}

/** ImageReader 行填充处理（SPEC 二.1：Bitmap 拷贝必须处理 rowStride padding）。 */
object ImageStride {
    /** 带填充的位图宽度；不足原宽时按原宽。 */
    fun paddedWidth(width: Int, rowStride: Int, pixelStride: Int): Int {
        if (pixelStride <= 0) return width
        return max(width, rowStride / pixelStride)
    }
}

/** 预览帧落盘的保留策略：只保留最新的若干个文件，文件名以时间戳开头，按字典序即时间序。 */
object Retention {
    fun filesToDelete(names: List<String>, keep: Int): List<String> {
        val sorted = names.sorted()
        val excess = sorted.size - keep.coerceAtLeast(0)
        return if (excess <= 0) emptyList() else sorted.take(excess)
    }
}
