package com.example.phoneagent

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.example.phoneagent.capture.ProjectionHolder
import com.example.phoneagent.capture.ProjectionService
import com.example.phoneagent.ui.nav.AppNav
import com.example.phoneagent.ui.screens.health.CaptureViewModel
import com.example.phoneagent.ui.screens.health.PermissionActions
import com.example.phoneagent.ui.screens.settings.SettingsViewModel
import com.example.phoneagent.ui.theme.PhoneAgentTheme

class MainActivity : ComponentActivity() {

    private val settingsViewModel: SettingsViewModel by viewModels {
        SettingsViewModel.factory((application as App).container.settingsRepository)
    }

    private val captureViewModel: CaptureViewModel by viewModels {
        CaptureViewModel.factory((application as App).container)
    }

    // 授权弹窗的结果：只有用户同意（RESULT_OK 且带 data）才启动前台服务
    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                ProjectionService.start(this, result.resultCode, data)
            } else {
                Toast.makeText(this, "未授权录屏", Toast.LENGTH_SHORT).show()
            }
        }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // 被永久拒绝时系统不再弹窗，改为跳转应用通知设置
            if (!granted) {
                safeStart(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                )
            }
            captureViewModel.refresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = PermissionActions(
            openAccessibilitySettings = { safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            openOverlaySettings = {
                safeStart(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                )
            },
            requestNotifications = {
                if (Build.VERSION.SDK_INT >= 33) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            requestProjection = {
                val manager = getSystemService(MediaProjectionManager::class.java)
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            },
            stopProjection = { ProjectionHolder.requestStop() },
        )
        setContent {
            PhoneAgentTheme {
                AppNav(settingsViewModel, captureViewModel, actions)
            }
        }
    }

    private fun safeStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "无法打开该系统设置页，请手动前往系统设置", Toast.LENGTH_LONG).show()
        }
    }
}
