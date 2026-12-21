package com.example.phoneagent.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 设置键值表的一行。值统一存字符串，类型转换由 SettingsCodec 负责。 */
@Entity(tableName = "app_setting")
data class SettingEntry(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long,
)
