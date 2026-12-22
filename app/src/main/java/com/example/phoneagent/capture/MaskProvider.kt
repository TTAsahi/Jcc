package com.example.phoneagent.capture

import com.example.phoneagent.core.capture.PixelRect

/**
 * 需要在截图上涂黑的区域（屏幕坐标）。悬浮球在 M4 才出现，
 * M1 先把涂黑机制和元数据记录做好，默认没有任何区域。
 */
fun interface MaskProvider {
    fun currentRects(): List<PixelRect>
}

object NoMask : MaskProvider {
    override fun currentRects(): List<PixelRect> = emptyList()
}
