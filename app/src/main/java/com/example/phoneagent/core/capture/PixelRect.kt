package com.example.phoneagent.core.capture

import kotlin.math.ceil
import kotlin.math.floor

/** 像素矩形，右、下边界为开区间（和 Android Rect 一致）。 */
data class PixelRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val isEmpty: Boolean get() = width <= 0 || height <= 0

    /** 收敛到 [0,w]×[0,h]；收敛后为空则返回 null。 */
    fun clampTo(w: Int, h: Int): PixelRect? {
        val r = PixelRect(
            left.coerceIn(0, w),
            top.coerceIn(0, h),
            right.coerceIn(0, w),
            bottom.coerceIn(0, h),
        )
        return if (r.isEmpty) null else r
    }
}

/** 悬浮球涂黑矩形的换算（SPEC 二.1）。 */
object MaskPlanner {
    /**
     * 把屏幕坐标系下的矩形换算到截图坐标系，并收敛到截图范围内。
     * 缩放时左上取下整、右下取上整，保证涂黑区域只会多不会少；落在画面之外的矩形丢弃。
     */
    fun plan(rects: List<PixelRect>, fromW: Int, fromH: Int, toW: Int, toH: Int): List<PixelRect> {
        if (fromW <= 0 || fromH <= 0 || toW <= 0 || toH <= 0) return emptyList()
        val sx = toW.toDouble() / fromW
        val sy = toH.toDouble() / fromH
        return rects.mapNotNull { r ->
            PixelRect(
                floor(r.left * sx).toInt(),
                floor(r.top * sy).toInt(),
                ceil(r.right * sx).toInt(),
                ceil(r.bottom * sy).toInt(),
            ).clampTo(toW, toH)
        }
    }
}
