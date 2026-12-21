package com.example.phoneagent.ui.screens

import com.example.phoneagent.core.settings.CaptureBackend

fun CaptureBackend.label(): String = when (this) {
    CaptureBackend.ACCESSIBILITY -> "无障碍截图（默认）"
    CaptureBackend.MEDIA_PROJECTION -> "录屏 MediaProjection（备选）"
}
