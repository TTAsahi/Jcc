package com.example.phoneagent.core.capture

enum class CaptureErrorKind {
    SECURE_WINDOW,
    NO_ACCESSIBILITY_ACCESS,
    INVALID_WINDOW,
    INTERVAL_TOO_SHORT,
    INTERNAL_ERROR,
    SERVICE_NOT_CONNECTED,
    PROJECTION_NOT_AUTHORIZED,
    PROJECTION_REVOKED,
    NO_IMAGE,
    STORAGE_ERROR,
    UNKNOWN,
}

/** 采集错误的中文提示（SPEC 九：失败要有用户可见的中文错误提示）。 */
object CaptureErrors {
    fun message(kind: CaptureErrorKind, detail: String? = null): String {
        val suffix = if (detail.isNullOrBlank()) "" else "（$detail）"
        return when (kind) {
            // SPEC：受保护窗口两个后端都拿不到画面，不要建议切换后端
            CaptureErrorKind.SECURE_WINDOW ->
                "该应用禁止截屏，两个采集后端都无法获取画面。$suffix"
            CaptureErrorKind.NO_ACCESSIBILITY_ACCESS ->
                "无障碍服务没有截屏权限。请在系统「无障碍」里重新开启本应用的服务，或切换到录屏后端。$suffix"
            CaptureErrorKind.INVALID_WINDOW ->
                "没有找到可截取的窗口。请确认屏幕已点亮、目标应用在前台；也可以切换到录屏后端。$suffix"
            CaptureErrorKind.INTERVAL_TOO_SHORT ->
                "截屏过于频繁，系统拒绝了请求，自动重试后仍然失败。$suffix"
            CaptureErrorKind.INTERNAL_ERROR ->
                "系统截屏失败（内部错误）。可以重试，或切换到录屏后端。$suffix"
            CaptureErrorKind.SERVICE_NOT_CONNECTED ->
                "无障碍服务未开启。请到系统设置里开启「金铲铲 AI 测试台」无障碍服务。$suffix"
            CaptureErrorKind.PROJECTION_NOT_AUTHORIZED ->
                "尚未授权录屏。请先点「授权录屏」。$suffix"
            CaptureErrorKind.PROJECTION_REVOKED ->
                "录屏授权已失效（被系统或用户停止）。请重新授权录屏。$suffix"
            CaptureErrorKind.NO_IMAGE ->
                "录屏后端没有取到画面，请重试。$suffix"
            CaptureErrorKind.STORAGE_ERROR ->
                "保存画面文件失败，请检查存储空间。$suffix"
            CaptureErrorKind.UNKNOWN ->
                "采集失败。$suffix"
        }
    }

    /** 提示里是否建议切换备选后端；受保护窗口绝不建议。 */
    fun suggestsSwitchingBackend(kind: CaptureErrorKind): Boolean = when (kind) {
        CaptureErrorKind.NO_ACCESSIBILITY_ACCESS,
        CaptureErrorKind.INVALID_WINDOW,
        CaptureErrorKind.INTERNAL_ERROR -> true
        else -> false
    }

    /** 这些错误重试没有意义，预览循环应当停下来等用户处理。 */
    fun isFatalForLoop(kind: CaptureErrorKind): Boolean = when (kind) {
        CaptureErrorKind.SERVICE_NOT_CONNECTED,
        CaptureErrorKind.PROJECTION_NOT_AUTHORIZED,
        CaptureErrorKind.PROJECTION_REVOKED,
        CaptureErrorKind.NO_ACCESSIBILITY_ACCESS -> true
        else -> false
    }
}
