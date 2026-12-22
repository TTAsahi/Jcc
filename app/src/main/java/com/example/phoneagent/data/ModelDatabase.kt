package com.example.phoneagent.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import com.example.phoneagent.core.model.ProviderConfig
import com.example.phoneagent.core.model.RoleBinding
import com.example.phoneagent.core.model.UsageRecord
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderDao {
    @Query("SELECT * FROM provider_config ORDER BY id")
    fun observeAll(): Flow<List<ProviderConfig>>

    @Query("SELECT * FROM provider_config WHERE id = :id")
    suspend fun get(id: Long): ProviderConfig?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(provider: ProviderConfig): Long

    @Query("DELETE FROM provider_config WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface RoleBindingDao {
    @Query("SELECT * FROM role_binding")
    fun observeAll(): Flow<List<RoleBinding>>

    @Query("SELECT * FROM role_binding WHERE roleKey = :roleKey")
    suspend fun get(roleKey: String): RoleBinding?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(binding: RoleBinding)

    /** 删除 Provider 时，把绑定到它的角色解绑（保留各角色自己的覆盖值）。 */
    @Query("UPDATE role_binding SET providerId = NULL WHERE providerId = :providerId")
    suspend fun unbindProvider(providerId: Long)
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(record: UsageRecord): Long

    @Query("SELECT * FROM usage_record ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<UsageRecord>>
}

/**
 * 模型层独立的数据库文件：与 M0 的设置库分开，避免手写迁移；
 * 对话库（M2-B）同样单独建，各自从 v1 开始。
 */
@Database(
    entities = [ProviderConfig::class, RoleBinding::class, UsageRecord::class],
    version = 1,
    exportSchema = false,
)
abstract class ModelDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun roleBindingDao(): RoleBindingDao
    abstract fun usageDao(): UsageDao
}
