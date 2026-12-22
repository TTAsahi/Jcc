package com.example.phoneagent.capture

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.view.Display

data class ScreenSize(val width: Int, val height: Int, val densityDpi: Int)

object ScreenInfo {
    /** 当前真实屏幕尺寸（含状态栏和导航栏区域，随旋转变化）。 */
    @Suppress("DEPRECATION")
    fun read(context: Context): ScreenSize {
        val dm = context.getSystemService(DisplayManager::class.java)
        val display = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        return ScreenSize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }
}
