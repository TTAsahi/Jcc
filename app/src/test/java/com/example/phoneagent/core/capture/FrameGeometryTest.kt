package com.example.phoneagent.core.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownsampleTest {

    @Test
    fun landscape_is_limited_by_width() {
        assertEquals(1024 to 461, Downsample.targetSize(2400, 1080, 1024))
    }

    @Test
    fun portrait_is_limited_by_height() {
        assertEquals(461 to 1024, Downsample.targetSize(1080, 2400, 1024))
    }

    @Test
    fun never_upscales() {
        assertEquals(800 to 600, Downsample.targetSize(800, 600, 1024))
    }

    @Test
    fun square_image() {
        assertEquals(500 to 500, Downsample.targetSize(1000, 1000, 500))
    }

    @Test
    fun long_side_equal_to_limit_is_unchanged() {
        assertEquals(1024 to 576, Downsample.targetSize(1024, 576, 1024))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejects_non_positive_sizes() {
        Downsample.targetSize(0, 100, 1024)
    }
}

class MaskPlannerTest {

    @Test
    fun same_size_keeps_rect_and_clamps_to_bounds() {
        val out = MaskPlanner.plan(listOf(PixelRect(1000, 100, 1100, 200)), 1080, 2400, 1080, 2400)
        assertEquals(listOf(PixelRect(1000, 100, 1080, 200)), out)
    }

    @Test
    fun scales_between_coordinate_systems() {
        val out = MaskPlanner.plan(listOf(PixelRect(100, 100, 200, 200)), 1000, 2000, 500, 1000)
        assertEquals(listOf(PixelRect(50, 50, 100, 100)), out)
    }

    @Test
    fun scaling_rounds_outward_so_the_mask_never_shrinks() {
        val out = MaskPlanner.plan(listOf(PixelRect(101, 101, 201, 201)), 1000, 1000, 500, 500)
        // 101*0.5=50.5 → floor 50；201*0.5=100.5 → ceil 101
        assertEquals(listOf(PixelRect(50, 50, 101, 101)), out)
    }

    @Test
    fun rect_outside_the_frame_is_dropped() {
        val out = MaskPlanner.plan(listOf(PixelRect(2000, 0, 2100, 10)), 1080, 2400, 1080, 2400)
        assertTrue(out.isEmpty())
    }

    @Test
    fun empty_rect_is_dropped() {
        val out = MaskPlanner.plan(listOf(PixelRect(10, 10, 10, 50)), 1080, 2400, 1080, 2400)
        assertTrue(out.isEmpty())
    }

    @Test
    fun invalid_sizes_yield_nothing() {
        assertTrue(MaskPlanner.plan(listOf(PixelRect(0, 0, 10, 10)), 0, 100, 100, 100).isEmpty())
    }

    @Test
    fun clamp_returns_null_for_empty_result() {
        assertNull(PixelRect(-50, -50, -10, -10).clampTo(100, 100))
    }
}
