package com.example.phoneagent

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.example.phoneagent.data.AppDatabase
import com.example.phoneagent.data.SettingsRepository

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}

/** 手写的最小依赖容器；单 module，不引入 DI 框架。 */
class AppContainer(context: Context) {
    private val database: AppDatabase by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "phoneagent.db").build()
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(database.settingDao()) }
}
