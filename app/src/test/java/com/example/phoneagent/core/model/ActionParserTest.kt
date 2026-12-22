package com.example.phoneagent.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionParserTest {

    private fun parse(text: String, layout: (ModelAction) -> Boolean = { false }) =
        ActionParser.parse(text, CoordinateMode.NORM_1000, 1024, 461, layout)

    @Test
    fun plain_json_is_parsed() {
        val r = parse("""{"thought":"买牌","actions":[{"action":"tap","x":500,"y":250},{"action":"wait","ms":300}],"confidence":0.8}""")
        assertTrue(r.parseErrors.isEmpty())
        assertEquals("买牌", r.thought)
        assertEquals(0.8, r.confidence!!, 1e-9)
        assertEquals(listOf(ModelAction.Tap(500, 250), ModelAction.Wait(300)), r.actions)
    }

    @Test
    fun markdown_fence_and_surrounding_text_are_tolerated() {
        val text = "好的，这是结果：\n```json\n{\"thought\":\"t\",\"actions\":[{\"action\":\"tap\",\"x\":1,\"y\":2}]}\n```\n以上。"
        val r = parse(text)
        assertTrue(r.parseErrors.isEmpty())
        assertEquals(listOf<ModelAction>(ModelAction.Tap(1, 2)), r.actions)
    }

    @Test
    fun braces_inside_strings_do_not_break_extraction() {
        val r = parse("""前言 {"thought":"含 } 和 { 的文字","actions":[]} 尾巴""")
        assertTrue(r.parseErrors.isEmpty())
        assertEquals("含 } 和 { 的文字", r.thought)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun a_stray_brace_before_the_real_object_is_skipped() {
        val r = parse("""思路 { 未闭合 然后 {"actions":[{"action":"wait","ms":10}]}""")
        assertEquals(listOf<ModelAction>(ModelAction.Wait(10)), r.actions)
    }

    @Test
    fun empty_actions_is_legal() {
        val r = parse("""{"thought":"不操作","actions":[],"confidence":0.9}""")
        assertTrue(r.parseErrors.isEmpty())
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun no_json_is_a_parse_error() {
        val r = parse("我不知道")
        assertEquals(1, r.parseErrors.size)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun missing_actions_array_is_a_parse_error() {
        assertEquals(1, parse("""{"thought":"x"}""").parseErrors.size)
    }

    @Test
    fun out_of_range_coordinates_are_rejected_in_norm_mode() {
        val r = parse("""{"actions":[{"action":"tap","x":1200,"y":10}]}""")
        assertEquals(1, r.parseErrors.size)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun pixel_mode_bounds_use_sent_image_size() {
        val ok = ActionParser.parse("""{"actions":[{"action":"tap","x":1023,"y":460}]}""", CoordinateMode.PIXEL, 1024, 461)
        assertTrue(ok.parseErrors.isEmpty())
        val bad = ActionParser.parse("""{"actions":[{"action":"tap","x":1024,"y":10}]}""", CoordinateMode.PIXEL, 1024, 461)
        assertEquals(1, bad.parseErrors.size)
    }

    @Test
    fun unknown_action_and_missing_fields_are_errors() {
        val r = parse("""{"actions":[{"action":"swipe"},{"action":"tap","x":5},{"action":"wait"}]}""")
        assertEquals(3, r.parseErrors.size)
        assertTrue(r.actions.isEmpty())
    }

    @Test
    fun drag_defaults_duration_and_validates() {
        val r = parse("""{"actions":[{"action":"drag","x":1,"y":2,"to_x":3,"to_y":4}]}""")
        assertEquals(listOf<ModelAction>(ModelAction.Drag(1, 2, 3, 4, 400)), r.actions)
        val bad = parse("""{"actions":[{"action":"drag","x":1,"y":2,"to_x":3,"to_y":4,"durationMs":0}]}""")
        assertEquals(1, bad.parseErrors.size)
    }

    @Test
    fun float_coordinates_are_rounded() {
        val r = parse("""{"actions":[{"action":"tap","x":100.6,"y":200.4}]}""")
        assertEquals(listOf<ModelAction>(ModelAction.Tap(101, 200)), r.actions)
    }

    @Test
    fun actions_after_a_layout_action_are_truncated() {
        val text = """{"actions":[{"action":"tap","x":1,"y":1},{"action":"tap","x":2,"y":2},{"action":"tap","x":3,"y":3}]}"""
        val r = parse(text) { it is ModelAction.Tap && it.x == 2 }
        assertEquals(listOf<ModelAction>(ModelAction.Tap(1, 1), ModelAction.Tap(2, 2)), r.actions)
        assertTrue(r.truncated)
        assertEquals(1, r.warnings.size)
        assertTrue(r.parseErrors.isEmpty())
    }

    @Test
    fun two_layout_actions_keep_only_the_first() {
        val text = """{"actions":[{"action":"tap","x":1,"y":1},{"action":"tap","x":2,"y":2}]}"""
        val r = parse(text) { true }
        assertEquals(listOf<ModelAction>(ModelAction.Tap(1, 1)), r.actions)
        assertTrue(r.truncated)
    }

    @Test
    fun a_trailing_layout_action_is_not_truncation() {
        val text = """{"actions":[{"action":"tap","x":1,"y":1},{"action":"tap","x":2,"y":2}]}"""
        val r = parse(text) { it is ModelAction.Tap && it.x == 2 }
        assertEquals(2, r.actions.size)
        assertFalse(r.truncated)
        assertTrue(r.warnings.isEmpty())
    }

    @Test
    fun more_than_five_actions_are_capped() {
        val items = (1..7).joinToString(",") { """{"action":"wait","ms":$it}""" }
        val r = parse("""{"actions":[$items]}""")
        assertEquals(5, r.actions.size)
        assertTrue(r.truncated)
    }

    @Test
    fun extract_returns_null_when_nothing_parses() {
        assertNull(ActionParser.extractFirstJsonObject("没有大括号"))
        assertNull(ActionParser.extractFirstJsonObject("{未闭合"))
        assertNotNull(ActionParser.extractFirstJsonObject("{}"))
    }
}

class CoordinateMapperTest {

    @Test
    fun norm_1000_maps_through_to_original_pixels() {
        assertEquals(1200 to 540, CoordinateMapper.toOriginal(500, 500, CoordinateMode.NORM_1000, 1024, 461, 2400, 1080))
    }

    @Test
    fun norm_1000_edge_is_clamped_to_the_last_pixel() {
        assertEquals(2399 to 1079, CoordinateMapper.toOriginal(1000, 1000, CoordinateMode.NORM_1000, 1024, 461, 2400, 1080))
    }

    @Test
    fun pixel_mode_scales_by_the_size_ratio() {
        assertEquals(1200 to 539, CoordinateMapper.toOriginal(512, 230, CoordinateMode.PIXEL, 1024, 461, 2400, 1080))
    }

    @Test
    fun same_size_pixel_mapping_is_identity() {
        assertEquals(10 to 20, CoordinateMapper.toOriginal(10, 20, CoordinateMode.PIXEL, 100, 100, 100, 100))
    }

    @Test
    fun drag_maps_both_points_and_keeps_duration() {
        val a = ModelAction.Drag(0, 0, 1000, 1000, 300)
        val m = CoordinateMapper.mapAction(a, CoordinateMode.NORM_1000, 1024, 461, 2400, 1080)
        assertEquals(ModelAction.Drag(0, 0, 2399, 1079, 300), m)
    }

    @Test
    fun wait_is_unchanged() {
        val w = ModelAction.Wait(250)
        assertEquals(w, CoordinateMapper.mapAction(w, CoordinateMode.PIXEL, 10, 10, 20, 20))
    }
}

class PromptBuilderTest {

    private fun req(mode: CoordinateMode) = DecisionRequest(
        imageJpeg = ByteArray(0), sentWidth = 1024, sentHeight = 461,
        originalWidth = 2400, originalHeight = 1080,
        systemPrompt = "你是助手", userPrompt = "怎么操作", history = listOf("tap(1,2)", "wait(300)"),
        screenWidth = 2400, screenHeight = 1080, coordinateMode = mode,
    )

    @Test
    fun norm_mode_note_mentions_range_size_and_black_rectangles() {
        val p = PromptBuilder.build(req(CoordinateMode.NORM_1000))
        assertTrue(p.system.startsWith("你是助手"))
        assertTrue(p.system.contains("1024×461"))
        assertTrue(p.system.contains("0~1000"))
        assertTrue(p.system.contains("黑色矩形"))
        assertTrue(p.system.contains("左→右"))
    }

    @Test
    fun pixel_mode_note_mentions_pixel_ranges() {
        val p = PromptBuilder.build(req(CoordinateMode.PIXEL))
        assertTrue(p.system.contains("0~1023"))
        assertTrue(p.system.contains("0~460"))
    }

    @Test
    fun history_is_appended_to_the_user_prompt() {
        val p = PromptBuilder.build(req(CoordinateMode.NORM_1000))
        assertTrue(p.user.startsWith("怎么操作"))
        assertTrue(p.user.contains("1. tap(1,2)"))
        assertTrue(p.user.contains("2. wait(300)"))
    }
}
