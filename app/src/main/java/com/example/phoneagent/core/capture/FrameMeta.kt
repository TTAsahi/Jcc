package com.example.phoneagent.core.capture

import com.example.phoneagent.core.settings.CaptureBackend

/** 一帧的元数据（SPEC 二.1）：时间戳、真实屏幕宽高、原始截屏尺寸、发送图尺寸、涂黑矩形、落盘路径。 */
data class FrameMeta(
    val timestampMs: Long,
    val screenWidth: Int,
    val screenHeight: Int,
    val originalWidth: Int,
    val originalHeight: Int,
    val sentWidth: Int,
    val sentHeight: Int,
    /** 已换算到截图坐标系、并已涂黑的矩形。 */
    val maskRects: List<PixelRect>,
    val backend: CaptureBackend,
    /** 疑似受保护窗口或黑屏；这样的帧不得送模型。 */
    val suspectedBlack: Boolean,
    val originalPath: String,
    val sentPath: String,
)

enum class ProjectionState { NONE, ACTIVE, REVOKED }

/** 授权体检的快照（SPEC 八.1）。 */
data class PermissionSnapshot(
    val accessibilityConnected: Boolean,
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val projection: ProjectionState,
) {
    /** 当前所选后端是否具备采集条件。 */
    fun backendReady(backend: CaptureBackend): Boolean = when (backend) {
        CaptureBackend.ACCESSIBILITY -> accessibilityConnected
        CaptureBackend.MEDIA_PROJECTION -> projection == ProjectionState.ACTIVE
    }
}
