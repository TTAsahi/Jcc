package com.example.phoneagent.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.SystemClock
import com.example.phoneagent.core.capture.CaptureErrorKind
import com.example.phoneagent.core.capture.CapturePolicy
import com.example.phoneagent.core.capture.ImageStride
import com.example.phoneagent.core.capture.ProjectionState
import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.core.settings.CaptureBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 备选后端：MediaProjection + VirtualDisplay + ImageReader(RGBA_8888, maxImages=2)。
 * Android 14 起同一个 MediaProjection 只能创建一次 VirtualDisplay，
 * 所以屏幕旋转时用 resize + 换 Surface，而不是重建。
 */
class MediaProjectionSource(
    private val context: Context,
    private val pipeline: FramePipeline,
    private val settings: suspend () -> AppSettings,
) : BaseFrameSource() {

    override val backend: CaptureBackend = CaptureBackend.MEDIA_PROJECTION

    private val mutex = Mutex()
    private var boundProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var readerWidth = 0
    private var readerHeight = 0

    /** 屏幕静止时 VirtualDisplay 不会产生新帧，超时就用上一帧的拷贝。 */
    private var lastBitmap: Bitmap? = null
    private var lastAtMs: Long? = null

    override suspend fun captureOnce(target: SaveTarget): Frame = mutex.withLock {
        val projection = ProjectionHolder.activeProjection()
            ?: throw CaptureException(
                if (ProjectionHolder.state.value == ProjectionState.REVOKED) {
                    CaptureErrorKind.PROJECTION_REVOKED
                } else {
                    CaptureErrorKind.PROJECTION_NOT_AUTHORIZED
                },
            )
        delay(CapturePolicy.waitBeforeNextMs(lastAtMs, SystemClock.elapsedRealtime()))
        val raw = acquire(projection)
        lastAtMs = SystemClock.elapsedRealtime()
        pipeline.process(raw, backend, target, settings().imageLongSide, ScreenInfo.read(context))
    }

    /** 授权失效或切换后端时释放 VirtualDisplay 与 ImageReader。 */
    suspend fun release() {
        mutex.withLock { releaseAll() }
    }

    private suspend fun acquire(projection: MediaProjection): Bitmap {
        val screen = ScreenInfo.read(context)
        ensureDisplay(projection, screen)
        val activeReader = reader ?: throw CaptureException(CaptureErrorKind.NO_IMAGE)
        val deadline = SystemClock.elapsedRealtime() + CapturePolicy.IMAGE_WAIT_MS
        while (true) {
            val image = activeReader.acquireLatestImage()
            if (image != null) {
                val bitmap = withContext(Dispatchers.IO) { imageToBitmap(image) }
                lastBitmap?.recycle()
                lastBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                return bitmap
            }
            if (SystemClock.elapsedRealtime() >= deadline) break
            delay(POLL_INTERVAL_MS)
        }
        val cached = lastBitmap?.copy(Bitmap.Config.ARGB_8888, true)
        return cached ?: throw CaptureException(CaptureErrorKind.NO_IMAGE)
    }

    private fun ensureDisplay(projection: MediaProjection, screen: ScreenSize) {
        if (boundProjection !== projection) {
            releaseAll()
            boundProjection = projection
        }
        val current = reader
        if (current != null && readerWidth == screen.width && readerHeight == screen.height) return

        val newReader = ImageReader.newInstance(screen.width, screen.height, PixelFormat.RGBA_8888, 2)
        try {
            val existing = virtualDisplay
            if (existing == null) {
                virtualDisplay = projection.createVirtualDisplay(
                    "phoneagent-capture",
                    screen.width,
                    screen.height,
                    screen.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    newReader.surface,
                    null,
                    null,
                )
            } else {
                existing.resize(screen.width, screen.height, screen.densityDpi)
                existing.surface = newReader.surface
            }
        } catch (e: SecurityException) {
            newReader.close()
            throw CaptureException(CaptureErrorKind.PROJECTION_REVOKED, e.message, e)
        }
        current?.close()
        reader = newReader
        readerWidth = screen.width
        readerHeight = screen.height
        lastBitmap?.recycle()
        lastBitmap = null
    }

    /** SPEC：处理 rowStride padding；Image 用完必须 close。 */
    private fun imageToBitmap(image: Image): Bitmap {
        try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val paddedWidth = ImageStride.paddedWidth(image.width, rowStride, pixelStride)
            val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            padded.copyPixelsFromBuffer(plane.buffer)
            if (paddedWidth == image.width) return padded
            val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            if (cropped !== padded) padded.recycle()
            return cropped
        } finally {
            image.close()
        }
    }

    private fun releaseAll() {
        virtualDisplay?.release()
        virtualDisplay = null
        reader?.close()
        reader = null
        readerWidth = 0
        readerHeight = 0
        lastBitmap?.recycle()
        lastBitmap = null
        boundProjection = null
    }

    private companion object {
        const val POLL_INTERVAL_MS = 50L
    }
}
