package com.example.phoneagent.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.core.settings.CaptureBackend
import com.example.phoneagent.ui.components.ErrorSnackbarEffect
import com.example.phoneagent.ui.screens.label

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: SettingsViewModel, onBack: () -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val loadError by vm.loadError.collectAsStateWithLifecycle()
    val actionError by vm.actionError.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmReset by remember { mutableStateOf(false) }
    ErrorSnackbarEffect(actionError, snackbar, vm::dismissActionError)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val s = settings
        if (s == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loadError != null) {
                    Text(loadError.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(24.dp))
                } else {
                    CircularProgressIndicator()
                }
            }
        } else {
            SettingsContent(
                s = s,
                onUpdate = vm::update,
                onResetClick = { confirmReset = true },
                modifier = Modifier.padding(padding),
            )
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认设置？") },
            text = { Text("本页所有设置将恢复为默认值。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    vm.resetToDefaults()
                }) { Text("恢复默认") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SettingsContent(
    s: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onResetClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SectionTitle("画面采集")
        RadioGroupRow(
            title = "采集后端",
            subtitle = "默认使用无障碍截图；失败时可切换为录屏。",
            options = CaptureBackend.entries.map { it to it.label() },
            selected = s.captureBackend,
            onSelect = { v -> onUpdate { it.copy(captureBackend = v) } },
        )
        IntChoiceRow(
            title = "发送图长边（px）",
            subtitle = "上传前降采样的长边。卡牌名、装备等小字需要足够分辨率。",
            options = AppSettings.IMAGE_LONG_SIDE_OPTIONS,
            selected = s.imageLongSide,
            onSelect = { v -> onUpdate { it.copy(imageLongSide = v) } },
        )

        SectionTitle("手势与执行")
        StepperRow(
            title = "动作间隔",
            subtitle = "同一批次内相邻动作的间隔。",
            value = s.actionIntervalMs, unit = "ms",
            range = AppSettings.ACTION_INTERVAL_MS_RANGE, step = 50,
            onChange = { v -> onUpdate { it.copy(actionIntervalMs = v) } },
        )
        StepperRow(
            title = "批后等待",
            subtitle = "批次执行完成后，等待多久再做画面变化检测。",
            value = s.postBatchWaitMs, unit = "ms",
            range = AppSettings.POST_BATCH_WAIT_MS_RANGE, step = 100,
            onChange = { v -> onUpdate { it.copy(postBatchWaitMs = v) } },
        )
        StepperRow(
            title = "安全边距",
            subtitle = "手势坐标距屏幕四周的最小距离，超出会被收敛。",
            value = s.safeMarginDp, unit = "dp",
            range = AppSettings.SAFE_MARGIN_DP_RANGE, step = 4,
            onChange = { v -> onUpdate { it.copy(safeMarginDp = v) } },
        )
        SwitchRow(
            title = "点选-点选 替代拖拽",
            subtitle = "拖拽不生效时，改为先点选起点、再点选终点。",
            checked = s.dragFallbackTapTap,
            onChange = { v -> onUpdate { it.copy(dragFallbackTapTap = v) } },
        )

        SectionTitle("调用与评测")
        StepperRow(
            title = "每阶段最大调用次数",
            subtitle = "一个阶段内最多向模型发起几次决策。",
            value = s.maxCallsPerStage, unit = " 次",
            range = AppSettings.MAX_CALLS_PER_STAGE_RANGE, step = 1,
            onChange = { v -> onUpdate { it.copy(maxCallsPerStage = v) } },
        )
        StepperRow(
            title = "同帧对比并发上限",
            subtitle = "同时向多少个模型发请求，超出的排队，避免被限流。",
            value = s.evalConcurrency, unit = "",
            range = AppSettings.EVAL_CONCURRENCY_RANGE, step = 1,
            onChange = { v -> onUpdate { it.copy(evalConcurrency = v) } },
        )

        SectionTitle("网络")
        SwitchRow(
            title = "允许 http（明文）",
            subtitle = "允许模型与搜索请求使用 http 明文地址（如局域网 Ollama）。关闭时会提示改用 https。",
            checked = s.allowCleartextHttp,
            onChange = { v -> onUpdate { it.copy(allowCleartextHttp = v) } },
        )

        OutlinedButton(
            onClick = onResetClick,
            modifier = Modifier.padding(vertical = 24.dp),
        ) { Text("恢复默认设置") }
    }
}
