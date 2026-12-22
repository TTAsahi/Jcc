package com.example.phoneagent.core.model

import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

data class ParseOutcome(
    val thought: String?,
    val confidence: Double?,
    /** 合法且已通过顺序校验的动作（模型输出的坐标系）。 */
    val actions: List<ModelAction>,
    val warnings: List<String>,
    /** 因布局动作顺序规则或数量上限被截断。 */
    val truncated: Boolean,
    /** 非空表示有解析失败 / 字段非法 / 坐标越界（SPEC 三：记 parse_error）。 */
    val parseErrors: List<String>,
)

/** 模型输出契约的解析层（SPEC 三）：容错提取第一个完整 JSON 对象，再做字段校验与顺序校验。 */
object ActionParser {
    const val MAX_ACTIONS = 5
    const val DEFAULT_DRAG_MS = 400
    const val MAX_WAIT_MS = 30_000
    const val MAX_DRAG_MS = 10_000

    /**
     * 提取文本里第一个能解析成功的完整 JSON 对象（忽略前后的说明文字与 markdown 围栏）。
     * 按括号配平扫描，字符串内的括号与转义不参与配平。
     */
    fun extractFirstJsonObject(text: String): JsonObject? {
        var from = text.indexOf('{')
        while (from >= 0) {
            val end = findObjectEnd(text, from)
            if (end > from) {
                val parsed = parseJsonOrNull(text.substring(from, end + 1))
                if (parsed is JsonObject) return parsed
            }
            from = text.indexOf('{', from + 1)
        }
        return null
    }

    private fun findObjectEnd(text: String, start: Int): Int {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    /**
     * isLayout：判断一个动作是不是「布局动作」（刷新、开关面板、拖拽到另一区域等）。
     * 热区配置在 M8 才有，这里由调用方注入；默认全部视为稳定动作。
     */
    fun parse(
        rawText: String,
        mode: CoordinateMode,
        sentWidth: Int,
        sentHeight: Int,
        isLayout: (ModelAction) -> Boolean = { false },
    ): ParseOutcome {
        val root = extractFirstJsonObject(rawText)
            ?: return ParseOutcome(null, null, emptyList(), emptyList(), false, listOf("输出里没有找到完整的 JSON 对象"))

        val thought = root["thought"].asStr()
        val confidence = root["confidence"].asDouble()
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val array = root["actions"].asArr()
        if (array == null) {
            errors.add("缺少 actions 数组")
            return ParseOutcome(thought, confidence, emptyList(), warnings, false, errors)
        }

        val valid = mutableListOf<ModelAction>()
        array.forEachIndexed { i, el ->
            val obj = el.asObj()
            if (obj == null) {
                errors.add("actions[$i] 不是对象")
                return@forEachIndexed
            }
            val result = parseOne(i, obj, mode, sentWidth, sentHeight)
            result.first?.let { valid.add(it) }
            result.second?.let { errors.add(it) }
        }

        var truncated = false
        val ordered = mutableListOf<ModelAction>()
        for ((index, action) in valid.withIndex()) {
            ordered.add(action)
            if (isLayout(action)) {
                val rest = valid.size - index - 1
                if (rest > 0) {
                    truncated = true
                    warnings.add("布局动作之后还有 $rest 个动作，已截断到该布局动作（含它）为止")
                }
                break
            }
        }
        val capped = if (ordered.size > MAX_ACTIONS) {
            truncated = true
            warnings.add("actions 超过 $MAX_ACTIONS 个，已截断到前 $MAX_ACTIONS 个")
            ordered.take(MAX_ACTIONS)
        } else {
            ordered
        }
        return ParseOutcome(thought, confidence, capped, warnings, truncated, errors)
    }

    private fun parseOne(
        index: Int,
        obj: JsonObject,
        mode: CoordinateMode,
        w: Int,
        h: Int,
    ): Pair<ModelAction?, String?> {
        val name = obj["action"].asStr()?.trim()?.lowercase()
        fun fail(msg: String): Pair<ModelAction?, String?> = null to "actions[$index] $msg"

        fun coord(key: String, isX: Boolean): Int? {
            val v = obj[key].asDouble() ?: return null
            val max = if (mode == CoordinateMode.NORM_1000) 1000.0 else (if (isX) w else h) - 1.0
            if (v < 0.0 || v > max) return null
            return v.roundToInt()
        }

        return when (name) {
            "tap" -> {
                val x = coord("x", true) ?: return fail("tap 的 x 缺失或越界")
                val y = coord("y", false) ?: return fail("tap 的 y 缺失或越界")
                ModelAction.Tap(x, y) to null
            }
            "drag" -> {
                val x = coord("x", true) ?: return fail("drag 的 x 缺失或越界")
                val y = coord("y", false) ?: return fail("drag 的 y 缺失或越界")
                val toX = coord("to_x", true) ?: return fail("drag 的 to_x 缺失或越界")
                val toY = coord("to_y", false) ?: return fail("drag 的 to_y 缺失或越界")
                val duration = obj["durationMs"].asInt() ?: DEFAULT_DRAG_MS
                if (duration <= 0 || duration > MAX_DRAG_MS) return fail("drag 的 durationMs 不合法")
                ModelAction.Drag(x, y, toX, toY, duration) to null
            }
            "wait" -> {
                val ms = obj["ms"].asInt() ?: return fail("wait 缺少 ms")
                if (ms < 0 || ms > MAX_WAIT_MS) return fail("wait 的 ms 不合法")
                ModelAction.Wait(ms) to null
            }
            else -> fail("未知动作：${name ?: "（缺少 action 字段）"}")
        }
    }
}

/** 把模型坐标映射回原图像素（SPEC 三）：发送图 → 原图按缩放比统一换算，上层不得出现厂商判断。 */
object CoordinateMapper {

    fun toOriginal(
        x: Int,
        y: Int,
        mode: CoordinateMode,
        sentW: Int,
        sentH: Int,
        origW: Int,
        origH: Int,
    ): Pair<Int, Int> {
        require(sentW > 0 && sentH > 0 && origW > 0 && origH > 0) { "尺寸必须为正数" }
        val sentX = if (mode == CoordinateMode.NORM_1000) x / 1000.0 * sentW else x.toDouble()
        val sentY = if (mode == CoordinateMode.NORM_1000) y / 1000.0 * sentH else y.toDouble()
        val ox = (sentX * origW / sentW).roundToInt().coerceIn(0, origW - 1)
        val oy = (sentY * origH / sentH).roundToInt().coerceIn(0, origH - 1)
        return ox to oy
    }

    fun mapAction(
        a: ModelAction,
        mode: CoordinateMode,
        sentW: Int,
        sentH: Int,
        origW: Int,
        origH: Int,
    ): ModelAction = when (a) {
        is ModelAction.Tap -> {
            val (x, y) = toOriginal(a.x, a.y, mode, sentW, sentH, origW, origH)
            ModelAction.Tap(x, y)
        }
        is ModelAction.Drag -> {
            val (x, y) = toOriginal(a.x, a.y, mode, sentW, sentH, origW, origH)
            val (tx, ty) = toOriginal(a.toX, a.toY, mode, sentW, sentH, origW, origH)
            ModelAction.Drag(x, y, tx, ty, a.durationMs)
        }
        is ModelAction.Wait -> a
    }
}

/** 提示词构建器：按坐标模式自动注入「坐标说明」（SPEC 三）。 */
object PromptBuilder {
    data class Built(val system: String, val user: String)

    fun coordinateNote(mode: CoordinateMode, w: Int, h: Int): String {
        val range = when (mode) {
            CoordinateMode.NORM_1000 ->
                "x、y 取值 0~1000，相对于发送图的宽高：(0,0) 是左上角，(1000,1000) 是右下角。"
            CoordinateMode.PIXEL ->
                "x、y 是发送图上的像素坐标：x 范围 0~${w - 1}，y 范围 0~${h - 1}。"
        }
        return "坐标说明：x 为水平方向（左→右），y 为垂直方向（上→下），发送图宽高为 ${w}×${h}。" +
            range +
            "图中可能有黑色矩形遮挡，那是系统悬浮按钮，忽略即可；坐标仍按整张发送图计算。"
    }

    fun build(req: DecisionRequest): Built {
        val system = buildString {
            if (req.systemPrompt.isNotBlank()) {
                append(req.systemPrompt.trim())
                append("\n\n")
            }
            append(coordinateNote(req.coordinateMode, req.sentWidth, req.sentHeight))
        }
        val user = buildString {
            append(req.userPrompt.trim())
            if (req.history.isNotEmpty()) {
                append("\n\n最近已执行的动作（由旧到新）：")
                req.history.forEachIndexed { i, line -> append("\n${i + 1}. $line") }
            }
        }
        return Built(system, user)
    }
}
