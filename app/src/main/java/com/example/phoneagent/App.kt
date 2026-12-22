package com.example.phoneagent

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.example.phoneagent.capture.AccessibilityScreenshotSource
import com.example.phoneagent.capture.CaptureController
import com.example.phoneagent.capture.FramePipeline
import com.example.phoneagent.capture.FrameStore
import com.example.phoneagent.capture.MediaProjectionSource
import com.example.phoneagent.capture.NoMask
import com.example.phoneagent.capture.PermissionReader
import com.example.phoneagent.data.AppDatabase
import com.example.phoneagent.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}

/** 手写的最小依赖容器；单 module，不引入 DI 框架。 */
class AppContainer(private val context: Context) {
    private val database: AppDatabase by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "phoneagent.db").build()
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(database.settingDao()) }

    /** 应用级协程作用域：延时抓拍要在 App 切到后台（用户去玩游戏）之后继续运行。 */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val permissionReader: PermissionReader by lazy { PermissionReader(context) }

    private val frameStore: FrameStore by lazy { FrameStore(context.filesDir) }

    // M4 悬浮球出现后，把真实的 MaskProvider 换到这里
    private val framePipeline: FramePipeline by lazy { FramePipeline(frameStore, NoMask) }

    val captureController: CaptureController by lazy {
        val settings = suspend { settingsRepository.settings.first() }
        CaptureController(
            scope = appScope,
            settingsRepository = settingsRepository,
            accessibilitySource = AccessibilityScreenshotSource(context, framePipeline, settings),
            projectionSource = MediaProjectionSource(context, framePipeline, settings),
        )
    }
}
