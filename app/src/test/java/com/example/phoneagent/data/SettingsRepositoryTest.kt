package com.example.phoneagent.data

import com.example.phoneagent.core.settings.AppSettings
import com.example.phoneagent.core.settings.SettingsKeys
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/** 内存假实现。getAll / upsertAll 里 yield 一次，模拟真实 IO 的挂起点以暴露竞态。 */
private class FakeSettingDao : SettingDao {
    val rows = MutableStateFlow<Map<String, SettingEntry>>(emptyMap())
    var upsertCalls = 0

    override fun observeAll(): Flow<List<SettingEntry>> = rows.map { it.values.toList() }

    override suspend fun getAll(): List<SettingEntry> {
        yield()
        return rows.value.values.toList()
    }

    override suspend fun upsertAll(entries: List<SettingEntry>) {
        yield()
        upsertCalls++
        rows.value = rows.value + entries.associateBy { it.key }
    }
}

class SettingsRepositoryTest {

    private val clock = { 1_700_000_000_000L }

    @Test
    fun `空库读取得到默认设置`() = runTest {
        val repo = SettingsRepository(FakeSettingDao(), clock)
        assertEquals(AppSettings(), repo.settings.first())
    }

    @Test
    fun `更新只写入发生变化的键并记录时间`() = runTest {
        val dao = FakeSettingDao()
        val repo = SettingsRepository(dao, clock)

        repo.update { it.copy(imageLongSide = 1280) }

        assertEquals(setOf(SettingsKeys.IMAGE_LONG_SIDE), dao.rows.value.keys)
        assertEquals("1280", dao.rows.value.getValue(SettingsKeys.IMAGE_LONG_SIDE).value)
        assertEquals(1_700_000_000_000L, dao.rows.value.getValue(SettingsKeys.IMAGE_LONG_SIDE).updatedAt)
        assertEquals(1280, repo.settings.first().imageLongSide)
    }

    @Test
    fun `没有变化时不写库`() = runTest {
        val dao = FakeSettingDao()
        val repo = SettingsRepository(dao, clock)

        repo.update { it }
        repo.update { it.copy(imageLongSide = 1024) }

        assertEquals(0, dao.upsertCalls)
    }

    @Test
    fun `越界值写入前被收敛`() = runTest {
        val dao = FakeSettingDao()
        val repo = SettingsRepository(dao, clock)

        repo.update { it.copy(actionIntervalMs = 999_999, imageLongSide = 7) }

        val s = repo.settings.first()
        assertEquals(5000, s.actionIntervalMs)
        assertEquals(1024, s.imageLongSide)
    }

    @Test
    fun `并发更新不丢失任何一次增量`() = runTest {
        val dao = FakeSettingDao()
        val repo = SettingsRepository(dao, clock)

        (1..20).map {
            async { repo.update { s -> s.copy(actionIntervalMs = s.actionIntervalMs + 50) } }
        }.awaitAll()

        assertEquals(200 + 20 * 50, repo.settings.first().actionIntervalMs)
    }

    @Test
    fun `恢复默认时保留风险提示已确认状态`() = runTest {
        val repo = SettingsRepository(FakeSettingDao(), clock)
        repo.update { it.copy(riskAcknowledged = true, imageLongSide = 768, allowCleartextHttp = true) }

        repo.update { AppSettings(riskAcknowledged = it.riskAcknowledged) }

        val s = repo.settings.first()
        assertEquals(AppSettings(riskAcknowledged = true), s)
    }
}
