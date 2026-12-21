package com.example.phoneagent.core.settings

/** 画面采集后端（SPEC 二.1）。默认是无障碍截图。 */
enum class CaptureBackend(val key: String) {
    ACCESSIBILITY("accessibility"),
    MEDIA_PROJECTION("media_projection"),
}

/**
 * 应用设置。这里只放 SPEC 已经给出默认值、且 M0 就能定义的项；
 * 其余设置项（经济下限、阶段预算、费用上限等）在使用它们的里程碑再加入。
 */
data class AppSettings(
    val captureBackend: CaptureBackend = CaptureBackend.ACCESSIBILITY,
    /** 发送图长边，SPEC 二.1：可选 768/1024/1280/1536，默认 1024。 */
    val imageLongSide: Int = 1024,
    /** 同一批次内动作间隔，SPEC 五B：默认 200ms。 */
    val actionIntervalMs: Int = 200,
    /** 批次结束后等待，SPEC 五B：默认 500ms。 */
    val postBatchWaitMs: Int = 500,
    /** 手势安全边距，SPEC 二.2：默认 24dp。 */
    val safeMarginDp: Int = 24,
    /** 同帧对比并发上限，SPEC 七：默认 3。 */
    val evalConcurrency: Int = 3,
    /** 每阶段最大调用次数，SPEC 五B：默认 2。 */
    val maxCallsPerStage: Int = 2,
    /** 「点选-点选」替代拖拽的回退模式，SPEC 二.2。 */
    val dragFallbackTapTap: Boolean = false,
    /** 允许 http（明文），SPEC 一。 */
    val allowCleartextHttp: Boolean = false,
    /** 首页一次性风险提示是否已确认，SPEC 零。 */
    val riskAcknowledged: Boolean = false,
) {
    companion object {
        val IMAGE_LONG_SIDE_OPTIONS: List<Int> = listOf(768, 1024, 1280, 1536)

        // 以下范围只是输入保护，防止界面或导入的脏数据产生荒谬值；SPEC 没有规定这些上下限。
        val ACTION_INTERVAL_MS_RANGE: IntRange = 0..5000
        val POST_BATCH_WAIT_MS_RANGE: IntRange = 0..5000
        val SAFE_MARGIN_DP_RANGE: IntRange = 0..96
        val EVAL_CONCURRENCY_RANGE: IntRange = 1..8
        val MAX_CALLS_PER_STAGE_RANGE: IntRange = 1..10
    }
}
