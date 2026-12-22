package com.example.phoneagent.core.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * ProviderConfig（SPEC 四）。apiKey 不放在这里：它保存在 EncryptedSharedPreferences，按 id 存取。
 * 默认值里 SPEC 没有规定的（coordinateMode、timeoutSec 等）是我自己取的，记录在 PROGRESS.md。
 */
@Entity(tableName = "provider_config")
data class ProviderConfig(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val protocol: ProtocolType = ProtocolType.OPENAI,
    val baseUrl: String = "",
    /** 留空使用协议默认路径；以 http:// 或 https:// 开头则视为完整 URL。 */
    val chatPath: String = "",
    val modelId: String = "",
    val supportsVision: Boolean = true,
    /** 该 Provider 的图片长边上限（SPEC 四）。 */
    val imageLongSide: Int = 1024,
    val supportsMultiImage: Boolean = false,
    val maxImagesPerRequest: Int? = null,
    val perceiveMode: PerceiveMode = PerceiveMode.FULL_FRAME,
    val coordinateMode: CoordinateMode = CoordinateMode.NORM_1000,
    /** 每百万 token 的单价；币种由用户自己约定，App 不做换算。 */
    val inputPricePerM: Double? = null,
    val outputPricePerM: Double? = null,
    /** 留空则请求里不发送该字段。 */
    val temperature: Double? = null,
    val maxTokens: Int = 800,
    val maxTokensField: MaxTokensField = MaxTokensField.MAX_TOKENS,
    val timeoutSec: Int = 60,
    val enabled: Boolean = true,
    val extraHeadersJson: String = "",
    val extraBodyJson: String = "",
    val reasoningTag: ReasoningTag = ReasoningTag.NORMAL,
    val supportsJsonMode: Boolean = false,
    val toolProtocol: ToolProtocol = ToolProtocol.AUTO,
    val supportsStreaming: Boolean = true,
)

/** 角色绑定；null 的覆盖项表示沿用 Provider 的值。主键用角色名字符串，避免依赖枚举主键转换。 */
@Entity(tableName = "role_binding")
data class RoleBinding(
    @PrimaryKey val roleKey: String,
    val providerId: Long? = null,
    val maxTokens: Int? = null,
    val timeoutSec: Int? = null,
    /** 目前只存储；评测分组在 M9 使用。 */
    val allowThinking: Boolean = false,
    val temperature: Double? = null,
) {
    val role: Role? get() = Role.values().firstOrNull { it.name == roleKey }
}

/** 每次模型调用的用量记录（SPEC 四·usage 记账）。token 缺失时为 null，不用 0 冒充。 */
@Entity(tableName = "usage_record")
data class UsageRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val providerId: Long,
    val providerName: String,
    val modelId: String,
    val roleKey: String?,
    /** decide / complete / stream / probe */
    val kind: String,
    val inputTokens: Int?,
    /** 总输出 token，已包含 reasoning/thinking。 */
    val outputTokens: Int?,
    /** 其中的 reasoning/thinking 部分，单独一列。 */
    val reasoningTokens: Int?,
    val latencyMs: Long,
    /** 按单价估算的成本；缺 usage 或缺单价时为 null。 */
    val cost: Double?,
    val success: Boolean,
    val errorTag: String?,
    val reasoningTag: ReasoningTag,
)
