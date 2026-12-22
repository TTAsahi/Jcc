package com.example.phoneagent.core.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePolicyTest {

    @Test
    fun first_capture_does_not_wait() {
        assertEquals(0L, CapturePolicy.waitBeforeNextMs(null, 1_000L))
    }

    @Test
    fun waits_for_the_remaining_part_of_the_interval() {
        assertEquals(300L, CapturePolicy.waitBeforeNextMs(1_000L, 1_200L))
    }

    @Test
    fun does_not_wait_once_interval_has_elapsed() {
        assertEquals(0L, CapturePolicy.waitBeforeNextMs(1_000L, 1_500L))
        assertEquals(0L, CapturePolicy.waitBeforeNextMs(1_000L, 1_600L))
    }

    @Test
    fun clock_going_backwards_waits_at_most_one_interval() {
        assertEquals(CapturePolicy.MIN_INTERVAL_MS, CapturePolicy.waitBeforeNextMs(1_000L, 500L))
    }

    @Test
    fun constants_follow_the_spec() {
        assertEquals(500L, CapturePolicy.MIN_INTERVAL_MS)
        assertEquals(500L, CapturePolicy.INTERVAL_RETRY_BACKOFF_MS)
        assertEquals(2, CapturePolicy.MAX_INTERVAL_RETRIES)
        assertTrue(CapturePolicy.PREVIEW_INTERVAL_MS >= CapturePolicy.MIN_INTERVAL_MS)
    }
}

class RetentionTest {

    @Test
    fun deletes_the_oldest_files_beyond_the_limit() {
        val names = listOf("20260101_000003_orig.jpg", "20260101_000001_orig.jpg", "20260101_000002_orig.jpg")
        assertEquals(listOf("20260101_000001_orig.jpg"), Retention.filesToDelete(names, 2))
    }

    @Test
    fun keeps_everything_when_under_the_limit() {
        assertEquals(emptyList<String>(), Retention.filesToDelete(listOf("a", "b"), 2))
        assertEquals(emptyList<String>(), Retention.filesToDelete(listOf("a", "b"), 10))
    }

    @Test
    fun zero_limit_deletes_everything() {
        assertEquals(listOf("a", "b"), Retention.filesToDelete(listOf("b", "a"), 0))
    }
}

class ImageStrideTest {

    @Test
    fun padding_widens_the_buffer() {
        assertEquals(1088, ImageStride.paddedWidth(1080, 4352, 4))
    }

    @Test
    fun no_padding_keeps_the_width() {
        assertEquals(1080, ImageStride.paddedWidth(1080, 4320, 4))
    }

    @Test
    fun a_stride_smaller_than_the_width_never_shrinks_it() {
        assertEquals(1080, ImageStride.paddedWidth(1080, 4000, 4))
    }

    @Test
    fun invalid_pixel_stride_falls_back_to_the_width() {
        assertEquals(1080, ImageStride.paddedWidth(1080, 4352, 0))
    }
}
