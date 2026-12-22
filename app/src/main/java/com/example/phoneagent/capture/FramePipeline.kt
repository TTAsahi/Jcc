package com.example.phoneagent.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.phoneagent.core.capture.BlackFrameDetector
import com.example.phoneagent.core.capture.CaptureErrorKind
import com.example.phoneagent.core.capture.Downsample
import com.example.phoneagent.core.capture.FrameMeta
import com.example.phoneagent.core.capture.MaskPlanner
import com.example.phoneagent.core.settings.CaptureBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 原始截图 → Frame：黑屏检测 → 保存原图 → 涂黑悬浮球区域 → 降采样 → 保存发送图。
 * 顺序按 SPEC 二.1：原图是涂黑之前的，发送图是「涂黑 + 降采样」之后的。
 */
class FramePipeline(
    private val store: FrameStore,
    private val mask: MaskProvider = NoMask,
) {
    /** 接管 raw 的所有权：处理中会 recycle 它或把它作为 Frame.bitmap 返回。 */
    suspend fun process(
        raw: Bitmap,
        backend: CaptureBackend,
        target: SaveTarget,
        longSide: Int,
        screen: ScreenSize,
    ): Frame = withContext(Dispatchers.IO) {
        var work = raw
        if (!work.isMutable || work.config != Bitmap.Config.ARGB_8888) {
            val copy = work.copy(Bitmap.Config.ARGB_8888, true)
                ?: throw CaptureException(CaptureErrorKind.INTERNAL_ERROR, "无法复制位图，可能内存不足")
            work.recycle()
            work = copy
        }
        val w = work.width
        val h = work.height
        val suspectedBlack = BlackFrameDetector.isNearBlack(sampleLuma(work))
        val ts = System.currentTimeMillis()

        try {
            val originalFile = store.saveJpeg(target, ts, "orig", work, ORIGINAL_QUALITY)

            val rects = MaskPlanner.plan(mask.currentRects(), screen.width, screen.height, w, h)
            if (rects.isNotEmpty()) {
                val canvas = Canvas(work)
                val paint = Paint().apply {
                    color = Color.BLACK
                    style = Paint.Style.FILL
                }
                for (r in rects) {
                    canvas.drawRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), paint)
                }
            }

            val (sw, sh) = Downsample.targetSize(w, h, longSide)
            val sent = if (sw == w && sh == h) work else Bitmap.createScaledBitmap(work, sw, sh, true)
            val sentFile = try {
                store.saveJpeg(target, ts, "sent", sent, SENT_QUALITY)
            } finally {
                if (sent !== work) sent.recycle()
            }

            Frame(
                bitmap = work,
                meta = FrameMeta(
                    timestampMs = ts,
                    screenWidth = screen.width,
                    screenHeight = screen.height,
                    originalWidth = w,
                    originalHeight = h,
                    sentWidth = sw,
                    sentHeight = sh,
                    maskRects = rects,
                    backend = backend,
                    suspectedBlack = suspectedBlack,
                    originalPath = originalFile.absolutePath,
                    sentPath = sentFile.absolutePath,
                ),
            )
        } catch (e: IOException) {
            work.recycle()
            throw CaptureException(CaptureErrorKind.STORAGE_ERROR, e.message, e)
        } catch (e: Throwable) {
            if (!work.isRecycled) work.recycle()
            throw e
        }
    }

    private fun sampleLuma(b: Bitmap): IntArray {
        val out = IntArray(GRID * GRID)
        for (j in 0 until GRID) {
            val y = (j * (b.height - 1)) / (GRID - 1)
            for (i in 0 until GRID) {
                val x = (i * (b.width - 1)) / (GRID - 1)
                out[j * GRID + i] = BlackFrameDetector.lumaOf(b.getPixel(x, y))
            }
        }
        return out
    }

    companion object {
        /** SPEC：发送图 JPEG 质量 80。原图质量 SPEC 未规定，取 95（PNG 对每秒一帧的预览太慢）。 */
        const val SENT_QUALITY = 80
        const val ORIGINAL_QUALITY = 95
        private const val GRID = 48
    }
}
