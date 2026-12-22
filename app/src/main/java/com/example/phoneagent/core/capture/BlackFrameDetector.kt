package com.example.phoneagent.core.capture

/**
 * 黑屏检测（SPEC 二.1：帧平均亮度极低且方差极小 → 疑似受保护窗口或黑屏）。
 * SPEC 没给阈值，下面两个数是输入保护性的取值，记录在 PROGRESS.md，真机上不合适再调。
 */
object BlackFrameDetector {
    const val MEAN_THRESHOLD: Double = 8.0
    const val VARIANCE_THRESHOLD: Double = 4.0

    fun lumaOf(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    /** luma 是均匀抽样得到的亮度值（0~255）；没有样本时不判定为黑屏。 */
    fun isNearBlack(luma: IntArray): Boolean {
        if (luma.isEmpty()) return false
        var sum = 0.0
        for (v in luma) sum += v
        val mean = sum / luma.size
        var sq = 0.0
        for (v in luma) {
            val d = v - mean
            sq += d * d
        }
        val variance = sq / luma.size
        return mean < MEAN_THRESHOLD && variance < VARIANCE_THRESHOLD
    }
}
