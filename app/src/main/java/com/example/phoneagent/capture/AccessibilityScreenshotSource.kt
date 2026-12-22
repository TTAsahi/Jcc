package com.example.phoneagent.capture

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Display
import com.example.phoneagent.core.capture.CaptureErrorKind
import com.example.phoneagent.core.capture.CapturePolicy
import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.core.settings.CaptureBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 默认后端：AccessibilityService.takeScreenshot（API 30+）。 */
class AccessibilityScreenshotSource(
    private val context: Context,
    private val pipeline: FramePipeline,
    private val settings: suspend () -> AppSettings,
) : BaseFrameSource() {

    override val backend: CaptureBackend = CaptureBackend.ACCESSIBILITY

    private val mutex = Mutex()
    private val executor: Executor = Executors.newSingleThreadExecutor()
    private var lastAtMs: Long? = null

    override suspend fun captureOnce(target: SaveTarget): Frame = mutex.withLock {
        val raw = captureRawWithRetry()
        pipeline.process(raw, backend, target, settings().imageLongSide, ScreenInfo.read(context))
    }

    /** 节流 ≥500ms；遇到限频错误码退避 500ms 重试，最多 2 次，仍失败则抛出。 */
    private suspend fun captureRawWithRetry(): Bitmap {
        val service = PhoneAgentAccessibilityService.instance
            ?: throw CaptureException(CaptureErrorKind.SERVICE_NOT_CONNECTED)
        var retries = 0
        while (true) {
            delay(CapturePolicy.waitBeforeNextMs(lastAtMs, SystemClock.elapsedRealtime()))
            try {
                val bitmap = takeOnce(service)
                lastAtMs = SystemClock.elapsedRealtime()
                return bitmap
            } catch (e: CaptureException) {
                lastAtMs = SystemClock.elapsedRealtime()
                if (e.kind == CaptureErrorKind.INTERVAL_TOO_SHORT && retries < CapturePolicy.MAX_INTERVAL_RETRIES) {
                    retries++
                    delay(CapturePolicy.INTERVAL_RETRY_BACKOFF_MS)
                    continue
                }
                throw e
            }
        }
    }

    private suspend fun takeOnce(service: PhoneAgentAccessibilityService): Bitmap =
        suspendCancellableCoroutine { cont ->
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        val result = runCatching { toSoftwareBitmap(screenshot) }
                        val bitmap = result.getOrNull()
                        if (bitmap != null) {
                            if (cont.isActive) cont.resume(bitmap) else bitmap.recycle()
                        } else if (cont.isActive) {
                            cont.resumeWithException(
                                result.exceptionOrNull() ?: CaptureException(CaptureErrorKind.INTERNAL_ERROR),
                            )
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) {
                            cont.resumeWithException(
                                CaptureException(mapError(errorCode), "错误码 $errorCode"),
                            )
                        }
                    }
                },
            )
        }

    /** SPEC：拷贝成 ARGB_8888 软件位图后，立即 close HardwareBuffer 并释放硬件 Bitmap。 */
    private fun toSoftwareBitmap(shot: AccessibilityService.ScreenshotResult): Bitmap {
        val buffer = shot.hardwareBuffer
        try {
            val hardware = Bitmap.wrapHardwareBuffer(buffer, shot.colorSpace)
                ?: throw CaptureException(CaptureErrorKind.INTERNAL_ERROR, "无法解析截图缓冲区")
            try {
                return hardware.copy(Bitmap.Config.ARGB_8888, true)
                    ?: throw CaptureException(CaptureErrorKind.INTERNAL_ERROR, "无法复制截图，可能内存不足")
            } finally {
                hardware.recycle()
            }
        } finally {
            buffer.close()
        }
    }

    private fun mapError(code: Int): CaptureErrorKind = when (code) {
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> CaptureErrorKind.INTERVAL_TOO_SHORT
        AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> CaptureErrorKind.NO_ACCESSIBILITY_ACCESS
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> CaptureErrorKind.INVALID_WINDOW
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW -> CaptureErrorKind.INVALID_WINDOW
        AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> CaptureErrorKind.SECURE_WINDOW
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> CaptureErrorKind.INTERNAL_ERROR
        else -> CaptureErrorKind.UNKNOWN
    }
}
