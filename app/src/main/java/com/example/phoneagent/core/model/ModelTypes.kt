package com.example.phoneagent.core.model

/** 一张图片（JPEG 的 base64）；label 用于 CROP_MULTI 之类需要在图前写区域标签的场景。 */
data class ImagePayload(val base64Jpeg: String, val label: String? = null)

data class ChatTurn(
    val role: TurnRole,
    val text: String,
    val images: List<ImagePayload> = emptyList(),
)

/** complete / stream 共用的请求；images 可以为空（纯文本）。 */
data class ModelRequest(
    val system: String?,
    val turns: List<ChatTurn>,
    val requireJson: Boolean = false,
)

/** 本次请求实际使用的数值参数（已合并 Provider 默认值与角色覆盖）。 */
data class RequestParams(val maxTokens: Int, val temperature: Double?)

data class RoleParams(val maxTokens: Int, val temperature: Double?, val timeoutSec: Int) {
    fun toRequestParams() = RequestParams(maxTokens, temperature)

    companion object {
        fun resolve(provider: ProviderConfig, binding: RoleBinding?) = RoleParams(
            maxTokens = binding?.maxTokens ?: provider.maxTokens,
            temperature = binding?.temperature ?: provider.temperature,
            timeoutSec = binding?.timeoutSec ?: provider.timeoutSec,
        )
    }
}

/** 已经构造好、可以直接发送的请求。body 为 null 表示 GET。 */
data class BuiltRequest(
    val url: String,
    val headers: Map<String, String>,
    val body: String?,
    /** 因为命中保留字段而被忽略的 extraBodyJson 键路径（UI 需要提示）。 */
    val ignoredBodyPaths: List<String> = emptyList(),
)

/**
 * token 用量。outputTokens 是**总输出**（已包含 reasoning/thinking，成本按它算），
 * reasoningTokens 是其中的思考部分，仅用于展示与分列统计。
 */
data class Usage(
    val inputTokens: Int?,
    val outputTokens: Int?,
    val reasoningTokens: Int?,
)

sealed interface ModelAction {
    data class Tap(val x: Int, val y: Int) : ModelAction
    data class Drag(val x: Int, val y: Int, val toX: Int, val toY: Int, val durationMs: Int) : ModelAction
    data class Wait(val ms: Int) : ModelAction
}

/**
 * 端到端直出的一次请求（SPEC 四）。图片用已落盘的发送图 JPEG 字节（质量 80，长边已降采样），
 * 与「实际发送图」完全一致；originalWidth/Height 用于把坐标映射回原图。
 */
class DecisionRequest(
    val imageJpeg: ByteArray,
    val sentWidth: Int,
    val sentHeight: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    val systemPrompt: String,
    val userPrompt: String,
    val history: List<String>,
    val screenWidth: Int,
    val screenHeight: Int,
    val coordinateMode: CoordinateMode,
    val requireJson: Boolean = true,
    val timeoutSec: Int? = null,
)

data class DecisionResult(
    /** 已解析并通过顺序校验的批次；坐标仍是模型输出的坐标系（NORM_1000 或发送图像素）。 */
    val actions: List<ModelAction>,
    /** 同一批次映射回原图像素之后的结果，执行器直接使用它。 */
    val actionsOriginal: List<ModelAction>,
    val thought: String?,
    val confidence: Double?,
    val rawText: String,
    val usage: Usage?,
    /** 含重试在内的总耗时。 */
    val latencyMs: Long,
    val warnings: List<String>,
    /** 因布局动作顺序规则或数量上限被截断。 */
    val truncated: Boolean,
    val error: ModelError?,
)

data class CompleteResult(
    val text: String,
    val usage: Usage?,
    val latencyMs: Long,
    val error: ModelError?,
)

interface VisionClient {
    suspend fun decide(req: DecisionRequest): DecisionResult
}

sealed interface StreamEvent {
    data class Text(val delta: String) : StreamEvent
    data class UsageUpdate(val usage: Usage) : StreamEvent
}
