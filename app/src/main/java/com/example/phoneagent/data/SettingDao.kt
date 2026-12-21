package com.example.phoneagent.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingDao {
    @Query("SELECT * FROM app_setting")
    fun observeAll(): Flow<List<SettingEntry>>

    @Query("SELECT * FROM app_setting")
    suspend fun getAll(): List<SettingEntry>

    @Upsert
    suspend fun upsertAll(entries: List<SettingEntry>)
}
