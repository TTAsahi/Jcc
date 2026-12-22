package com.example.phoneagent.ui.screens.health

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phoneagent.core.capture.PermissionSnapshot
import com.example.phoneagent.core.capture.ProjectionState
import com.example.phoneagent.core.settings.CaptureBackend
import com.example.phoneagent.ui.screens.label

/** 系统级授权动作；由 MainActivity 实现（需要 Activity 才能启动系统页面和授权弹窗）。 */
class PermissionActions(
    val openAccessibilitySettings: () -> Unit,
    val openOverlaySettings: () -> Unit,
    val requestNotifications: () -> Unit,
    val requestProjection: () -> Unit,
    val stopProjection: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(
    vm: CaptureViewModel,
    actions: PermissionActions,
    backend: CaptureBackend?,
    onBack: () -> Unit,
) {
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val capture by vm.capture.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    // 离开本页就停止预览循环；延时抓拍运行在应用级作用域，不受影响
    DisposableEffect(Unit) { onDispose { vm.stopPreview() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("授权体检与预览") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PermissionCard(permissions, actions)
            PreviewCard(vm, backend, capture)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("风险提示", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "《金铲铲之战》有反作弊机制，自动点击与录屏可能违反用户协议，" +
                            "建议使用小号。本工具不提供任何规避检测的功能。",
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(p: PermissionSnapshot, actions: PermissionActions) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("授权状态", style = MaterialTheme.typography.titleMedium)
            StatusRow(
                title = "无障碍服务（默认采集后端必需）",
                ok = p.accessibilityConnected,
                statusText = if (p.accessibilityConnected) "已开启" else "未开启",
                buttonText = "去开启",
                onClick = actions.openAccessibilitySettings,
            )
            StatusRow(
                title = "悬浮窗权限（M4 悬浮球需要）",
                ok = p.overlayGranted,
                statusText = if (p.overlayGranted) "已授权" else "未授权",
                buttonText = "去授权",
                onClick = actions.openOverlaySettings,
            )
            StatusRow(
                title = "通知权限（录屏前台服务的通知）",
                ok = p.notificationsGranted,
                statusText = if (p.notificationsGranted) "已授权" else "未授权",
                buttonText = "去授权",
                onClick = actions.requestNotifications,
            )
            val projectionText = when (p.projection) {
                ProjectionState.ACTIVE -> "授权有效"
                ProjectionState.REVOKED -> "已失效，需要重新授权"
                ProjectionState.NONE -> "未授权"
            }
            StatusRow(
                title = "录屏授权（备选采集后端必需）",
                ok = p.projection == ProjectionState.ACTIVE,
                statusText = projectionText,
                buttonText = if (p.projection == ProjectionState.ACTIVE) "停止" else "授权录屏",
                onClick = if (p.projection == ProjectionState.ACTIVE) actions.stopProjection else actions.requestProjection,
            )
        }
    }
}

@Composable
private fun StatusRow(
    title: String,
    ok: Boolean,
    statusText: String,
    buttonText: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(
                statusText,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OutlinedButton(onClick = onClick) { Text(buttonText) }
    }
}

@Composable
private fun PreviewCard(
    vm: CaptureViewModel,
    backend: CaptureBackend?,
    capture: com.example.phoneagent.capture.CaptureUiState,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("实时预览与延时抓拍", style = MaterialTheme.typography.titleMedium)
            Text("当前采集后端：${backend?.label() ?: "读取中"}（可在设置页切换）")
            Text(
                "实时预览拍到的是本 App 自己的界面。要验证金铲铲能否被截到，请点下面的「延时抓拍」，" +
                    "然后立刻切到游戏，等倒计时结束再回到本页查看结果。",
                style = MaterialTheme.typography.bodySmall,
            )

            if (capture.previewRunning) {
                Button(onClick = vm::stopPreview) { Text("停止预览") }
            } else {
                Button(onClick = vm::startPreview) { Text("开始预览") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.snapshotAfter(5) }) { Text("5 秒后抓拍") }
                OutlinedButton(onClick = { vm.snapshotAfter(10) }) { Text("10 秒后抓拍") }
            }

            capture.countdownSec?.let {
                Text("倒计时 $it 秒，请切到游戏…", color = MaterialTheme.colorScheme.primary)
            }

            capture.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            capture.last?.let { frame ->
                val m = frame.meta
                Text(if (frame.isSnapshot) "最近一次：延时抓拍" else "最近一次：实时预览")
                Image(
                    bitmap = frame.thumbnail.asImageBitmap(),
                    contentDescription = "采集到的画面",
                    modifier = Modifier.fillMaxWidth(),
                    contentScale = ContentScale.Fit,
                )
                if (m.suspectedBlack) {
                    Text(
                        "疑似受保护窗口或黑屏，该帧不会送给模型。",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "原始截屏：${m.originalWidth}×${m.originalHeight}（屏幕 ${m.screenWidth}×${m.screenHeight}）\n" +
                        "发送图：${m.sentWidth}×${m.sentHeight}\n" +
                        "涂黑区域：${m.maskRects.size} 个\n" +
                        "原图：${m.originalPath}\n" +
                        "发送图：${m.sentPath}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
