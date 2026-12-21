package com.example.phoneagent.data

import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.core.settings.SettingsCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class SettingsRepository(
    private val dao: SettingDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val writeLock = Mutex()

    /** 当前设置；表中缺失的项取默认值。 */
    val settings: Flow<AppSettings> = dao.observeAll().map { rows ->
        SettingsCodec.decode(rows.associate { it.key to it.value })
    }

    /**
     * 读取最新值 → 变换 → 收敛到合法范围 → 只写入发生变化的键。
     * 用互斥锁串行化，避免连点步进按钮时后一次覆盖前一次。
     */
    suspend fun update(transform: (AppSettings) -> AppSettings) {
        writeLock.withLock {
            val current = SettingsCodec.decode(dao.getAll().associate { it.key to it.value })
            val before = SettingsCodec.encode(current)
            val after = SettingsCodec.encode(SettingsCodec.normalize(transform(current)))
            val changed = after.filter { (k, v) -> before[k] != v }
            if (changed.isEmpty()) return
            val ts = now()
            dao.upsertAll(changed.map { (k, v) -> SettingEntry(k, v, ts) })
        }
    }
}
