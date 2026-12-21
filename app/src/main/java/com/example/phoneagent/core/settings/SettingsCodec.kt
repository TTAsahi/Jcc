package com.example.phoneagent.core.settings

object SettingsKeys {
    const val CAPTURE_BACKEND = "capture_backend"
    const val IMAGE_LONG_SIDE = "image_long_side"
    const val ACTION_INTERVAL_MS = "action_interval_ms"
    const val POST_BATCH_WAIT_MS = "post_batch_wait_ms"
    const val SAFE_MARGIN_DP = "safe_margin_dp"
    const val EVAL_CONCURRENCY = "eval_concurrency"
    const val MAX_CALLS_PER_STAGE = "max_calls_per_stage"
    const val DRAG_FALLBACK_TAP_TAP = "drag_fallback_tap_tap"
    const val ALLOW_CLEARTEXT_HTTP = "allow_cleartext_http"
    const val RISK_ACKNOWLEDGED = "risk_acknowledged"
}

/**
 * AppSettings 与键值表之间的转换。纯 Kotlin，可 JVM 单测。
 * 解码时缺失或非法的值一律回落到默认值，数值越界则收敛到范围内。
 */
object SettingsCodec {

    fun encode(s: AppSettings): Map<String, String> = mapOf(
        SettingsKeys.CAPTURE_BACKEND to s.captureBackend.key,
        SettingsKeys.IMAGE_LONG_SIDE to s.imageLongSide.toString(),
        SettingsKeys.ACTION_INTERVAL_MS to s.actionIntervalMs.toString(),
        SettingsKeys.POST_BATCH_WAIT_MS to s.postBatchWaitMs.toString(),
        SettingsKeys.SAFE_MARGIN_DP to s.safeMarginDp.toString(),
        SettingsKeys.EVAL_CONCURRENCY to s.evalConcurrency.toString(),
        SettingsKeys.MAX_CALLS_PER_STAGE to s.maxCallsPerStage.toString(),
        SettingsKeys.DRAG_FALLBACK_TAP_TAP to s.dragFallbackTapTap.toString(),
        SettingsKeys.ALLOW_CLEARTEXT_HTTP to s.allowCleartextHttp.toString(),
        SettingsKeys.RISK_ACKNOWLEDGED to s.riskAcknowledged.toString(),
    )

    fun decode(raw: Map<String, String>): AppSettings {
        val d = AppSettings()
        return AppSettings(
            captureBackend = CaptureBackend.entries
                .firstOrNull { it.key == raw[SettingsKeys.CAPTURE_BACKEND] } ?: d.captureBackend,
            imageLongSide = raw[SettingsKeys.IMAGE_LONG_SIDE]?.toIntOrNull()
                ?.takeIf { it in AppSettings.IMAGE_LONG_SIDE_OPTIONS } ?: d.imageLongSide,
            actionIntervalMs = intOr(raw, SettingsKeys.ACTION_INTERVAL_MS, d.actionIntervalMs, AppSettings.ACTION_INTERVAL_MS_RANGE),
            postBatchWaitMs = intOr(raw, SettingsKeys.POST_BATCH_WAIT_MS, d.postBatchWaitMs, AppSettings.POST_BATCH_WAIT_MS_RANGE),
            safeMarginDp = intOr(raw, SettingsKeys.SAFE_MARGIN_DP, d.safeMarginDp, AppSettings.SAFE_MARGIN_DP_RANGE),
            evalConcurrency = intOr(raw, SettingsKeys.EVAL_CONCURRENCY, d.evalConcurrency, AppSettings.EVAL_CONCURRENCY_RANGE),
            maxCallsPerStage = intOr(raw, SettingsKeys.MAX_CALLS_PER_STAGE, d.maxCallsPerStage, AppSettings.MAX_CALLS_PER_STAGE_RANGE),
            dragFallbackTapTap = boolOr(raw, SettingsKeys.DRAG_FALLBACK_TAP_TAP, d.dragFallbackTapTap),
            allowCleartextHttp = boolOr(raw, SettingsKeys.ALLOW_CLEARTEXT_HTTP, d.allowCleartextHttp),
            riskAcknowledged = boolOr(raw, SettingsKeys.RISK_ACKNOWLEDGED, d.riskAcknowledged),
        )
    }

    /** 把任意 AppSettings 收敛为合法值（编码再解码）。 */
    fun normalize(s: AppSettings): AppSettings = decode(encode(s))

    private fun intOr(raw: Map<String, String>, key: String, default: Int, range: IntRange): Int =
        raw[key]?.toIntOrNull()?.coerceIn(range) ?: default

    private fun boolOr(raw: Map<String, String>, key: String, default: Boolean): Boolean =
        raw[key]?.toBooleanStrictOrNull() ?: default
}
