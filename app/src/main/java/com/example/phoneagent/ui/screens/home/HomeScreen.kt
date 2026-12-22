package com.example.phoneagent.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phoneagent.core.capture.PermissionSnapshot
import com.example.phoneagent.core.capture.ProjectionState
import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.ui.components.ErrorSnackbarEffect
import com.example.phoneagent.ui.screens.label
import com.example.phoneagent.ui.screens.settings.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    vm: SettingsViewModel,
    permissions: PermissionSnapshot,
    onOpenHealth: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val actionError by vm.actionError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    ErrorSnackbarEffect(actionError, snackbar, vm::dismissActionError)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("金铲铲 AI 测试台") },
                actions = { TextButton(onClick = onOpenSettings) { Text("设置") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val s = settings
            when {
                s != null -> HomeContent(s, permissions, onOpenHealth)
                loadError != null -> Text(
                    text = loadError.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        }
    }

    if (settings?.riskAcknowledged == false) {
        RiskDialog(onConfirm = { vm.update { it.copy(riskAcknowledged = true) } })
    }
}

@Composable
private fun HomeContent(s: AppSettings, permissions: PermissionSnapshot, onOpenHealth: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PermissionStatusBar(permissions, onOpenHealth)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("当前配置", style = MaterialTheme.typography.titleMedium)
                Text("采集后端：${s.captureBackend.label()}")
                Text("发送图长边：${s.imageLongSide}px")
                Text("动作间隔 / 批后等待：${s.actionIntervalMs}ms / ${s.postBatchWaitMs}ms")
                Text("手势安全边距：${s.safeMarginDp}dp")
                Text("同帧对比并发上限：${s.evalConcurrency}")
                Text("每阶段最大调用次数：${s.maxCallsPerStage}")
                Text("点选-点选拖拽回退：${if (s.dragFallbackTapTap) "开" else "关"}")
                Text("允许 http 明文：${if (s.allowCleartextHttp) "开" else "关"}")
            }
        }
    }
}

/** 一次性风险提示（SPEC 零）。确认前不可关闭。 */
@Composable
private fun RiskDialog(onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("使用前请知悉") },
        text = {
            Text(
                "《金铲铲之战》有反作弊机制，自动点击与录屏可能违反用户协议，" +
                    "存在封号风险，建议使用小号。\n\n" +
                    "本工具不提供任何规避检测的功能。",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("我已了解") } },
    )
}

/** 顶部授权状态条（SPEC 八.1）；点击进入体检详情。 */
@Composable
private fun PermissionStatusBar(p: PermissionSnapshot, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("授权状态（点击查看详情与预览）", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatusChip("无障碍", p.accessibilityConnected)
                StatusChip("悬浮窗", p.overlayGranted)
                StatusChip("录屏", p.projection == ProjectionState.ACTIVE)
            }
        }
    }
}

@Composable
private fun StatusChip(name: String, ok: Boolean) {
    Text(
        text = "$name ${if (ok) "✓" else "✗"}",
        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}
