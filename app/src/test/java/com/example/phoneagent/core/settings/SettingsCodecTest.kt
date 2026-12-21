package com.example.phoneagent.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCodecTest {

    @Test
    fun `空表解码得到全部默认值`() {
        assertEquals(AppSettings(), SettingsCodec.decode(emptyMap()))
    }

    @Test
    fun `默认值与 SPEC 一致`() {
        val d = AppSettings()
        assertEquals(CaptureBackend.ACCESSIBILITY, d.captureBackend)
        assertEquals(1024, d.imageLongSide)
        assertEquals(200, d.actionIntervalMs)
        assertEquals(500, d.postBatchWaitMs)
        assertEquals(24, d.safeMarginDp)
        assertEquals(3, d.evalConcurrency)
        assertEquals(2, d.maxCallsPerStage)
        assertEquals(false, d.dragFallbackTapTap)
        assertEquals(false, d.allowCleartextHttp)
        assertEquals(false, d.riskAcknowledged)
    }

    @Test
    fun `非默认值编码再解码保持不变`() {
        val s = AppSettings(
            captureBackend = CaptureBackend.MEDIA_PROJECTION,
            imageLongSide = 1536,
            actionIntervalMs = 350,
            postBatchWaitMs = 1200,
            safeMarginDp = 40,
            evalConcurrency = 5,
            maxCallsPerStage = 4,
            dragFallbackTapTap = true,
            allowCleartextHttp = true,
            riskAcknowledged = true,
        )
        assertEquals(s, SettingsCodec.decode(SettingsCodec.encode(s)))
    }

    @Test
    fun `编码的键互不重复且数量等于字段数`() {
        val keys = SettingsCodec.encode(AppSettings()).keys
        assertEquals(10, keys.size)
    }

    @Test
    fun `非法枚举与非数字回落到默认值`() {
        val s = SettingsCodec.decode(
            mapOf(
                SettingsKeys.CAPTURE_BACKEND to "xyz",
                SettingsKeys.ACTION_INTERVAL_MS to "abc",
                SettingsKeys.ALLOW_CLEARTEXT_HTTP to "yes",
            ),
        )
        assertEquals(CaptureBackend.ACCESSIBILITY, s.captureBackend)
        assertEquals(200, s.actionIntervalMs)
        assertEquals(false, s.allowCleartextHttp)
    }

    @Test
    fun `发送图长边不在可选集合内时回落默认`() {
        assertEquals(1024, SettingsCodec.decode(mapOf(SettingsKeys.IMAGE_LONG_SIDE to "999")).imageLongSide)
        for (v in AppSettings.IMAGE_LONG_SIDE_OPTIONS) {
            assertEquals(v, SettingsCodec.decode(mapOf(SettingsKeys.IMAGE_LONG_SIDE to v.toString())).imageLongSide)
        }
    }

    @Test
    fun `数值越界时收敛到范围边界`() {
        val s = SettingsCodec.decode(
            mapOf(
                SettingsKeys.ACTION_INTERVAL_MS to "99999",
                SettingsKeys.POST_BATCH_WAIT_MS to "-5",
                SettingsKeys.SAFE_MARGIN_DP to "1000",
                SettingsKeys.EVAL_CONCURRENCY to "0",
                SettingsKeys.MAX_CALLS_PER_STAGE to "50",
            ),
        )
        assertEquals(5000, s.actionIntervalMs)
        assertEquals(0, s.postBatchWaitMs)
        assertEquals(96, s.safeMarginDp)
        assertEquals(1, s.evalConcurrency)
        assertEquals(10, s.maxCallsPerStage)
    }

    @Test
    fun `normalize 把越界对象收敛为合法值`() {
        val n = SettingsCodec.normalize(AppSettings(imageLongSide = 5, evalConcurrency = 100))
        assertEquals(1024, n.imageLongSide)
        assertEquals(8, n.evalConcurrency)
        assertTrue(n == SettingsCodec.normalize(n))
    }
}
