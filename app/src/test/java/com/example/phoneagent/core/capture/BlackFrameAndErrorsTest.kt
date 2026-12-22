package com.example.phoneagent.core.capture

import com.example.phoneagent.core.settings.CaptureBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackFrameDetectorTest {

    @Test
    fun luma_of_black_and_white() {
        assertEquals(0, BlackFrameDetector.lumaOf(0xFF000000.toInt()))
        assertEquals(255, BlackFrameDetector.lumaOf(0xFFFFFFFF.toInt()))
    }

    @Test
    fun pure_black_frame_is_detected() {
        assertTrue(BlackFrameDetector.isNearBlack(IntArray(100) { 0 }))
    }

    @Test
    fun uniform_very_dark_frame_is_detected() {
        assertTrue(BlackFrameDetector.isNearBlack(IntArray(100) { 5 }))
    }

    @Test
    fun bright_frame_is_not_black() {
        assertFalse(BlackFrameDetector.isNearBlack(IntArray(100) { 255 }))
    }

    @Test
    fun uniform_dark_gray_is_not_black() {
        assertFalse(BlackFrameDetector.isNearBlack(IntArray(100) { 20 }))
    }

    @Test
    fun dark_frame_with_a_small_bright_spot_is_not_black() {
        // 平均亮度很低，但方差大：例如只有一个小 Logo 的黑场画面，不应当当作黑屏丢弃
        val luma = IntArray(100) { if (it == 0) 255 else 0 }
        assertFalse(BlackFrameDetector.isNearBlack(luma))
    }

    @Test
    fun no_samples_is_not_judged_black() {
        assertFalse(BlackFrameDetector.isNearBlack(IntArray(0)))
    }
}

class CaptureErrorsTest {

    @Test
    fun secure_window_never_suggests_switching_backend() {
        val msg = CaptureErrors.message(CaptureErrorKind.SECURE_WINDOW)
        assertTrue(msg.contains("禁止截屏"))
        assertFalse(msg.contains("切换"))
        assertFalse(CaptureErrors.suggestsSwitchingBackend(CaptureErrorKind.SECURE_WINDOW))
    }

    @Test
    fun other_screenshot_failures_suggest_switching_backend() {
        for (kind in listOf(
            CaptureErrorKind.NO_ACCESSIBILITY_ACCESS,
            CaptureErrorKind.INVALID_WINDOW,
            CaptureErrorKind.INTERNAL_ERROR,
        )) {
            assertTrue(kind.name, CaptureErrors.suggestsSwitchingBackend(kind))
            assertTrue(kind.name, CaptureErrors.message(kind).contains("切换"))
        }
    }

    @Test
    fun every_kind_has_a_non_empty_chinese_message() {
        for (kind in CaptureErrorKind.values()) {
            assertTrue(kind.name, CaptureErrors.message(kind).isNotBlank())
        }
    }

    @Test
    fun detail_is_appended_in_parentheses() {
        assertTrue(CaptureErrors.message(CaptureErrorKind.UNKNOWN, "错误码 9").contains("（错误码 9）"))
    }

    @Test
    fun fatal_errors_stop_the_preview_loop() {
        assertTrue(CaptureErrors.isFatalForLoop(CaptureErrorKind.SERVICE_NOT_CONNECTED))
        assertTrue(CaptureErrors.isFatalForLoop(CaptureErrorKind.PROJECTION_REVOKED))
        assertFalse(CaptureErrors.isFatalForLoop(CaptureErrorKind.SECURE_WINDOW))
        assertFalse(CaptureErrors.isFatalForLoop(CaptureErrorKind.INTERVAL_TOO_SHORT))
    }
}

class PermissionSnapshotTest {

    private fun snapshot(a11y: Boolean, projection: ProjectionState) =
        PermissionSnapshot(a11y, overlayGranted = false, notificationsGranted = false, projection = projection)

    @Test
    fun accessibility_backend_needs_the_service() {
        assertTrue(snapshot(true, ProjectionState.NONE).backendReady(CaptureBackend.ACCESSIBILITY))
        assertFalse(snapshot(false, ProjectionState.ACTIVE).backendReady(CaptureBackend.ACCESSIBILITY))
    }

    @Test
    fun projection_backend_needs_an_active_projection() {
        assertTrue(snapshot(false, ProjectionState.ACTIVE).backendReady(CaptureBackend.MEDIA_PROJECTION))
        assertFalse(snapshot(true, ProjectionState.REVOKED).backendReady(CaptureBackend.MEDIA_PROJECTION))
        assertFalse(snapshot(true, ProjectionState.NONE).backendReady(CaptureBackend.MEDIA_PROJECTION))
    }
}
