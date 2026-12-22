package com.example.phoneagent.data

import android.util.Log
import com.example.phoneagent.core.model.ModelClient
import com.example.phoneagent.core.model.ModelError
import com.example.phoneagent.core.model.ModelException
import com.example.phoneagent.core.model.ProviderConfig
import com.example.phoneagent.core.model.Role
import com.example.phoneagent.core.model.RoleBinding
import com.example.phoneagent.core.model.RoleParams
import com.example.phoneagent.core.model.Transport
import com.example.phoneagent.core.model.UsageRecord
import com.example.phoneagent.core.model.UsageSink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Provider、角色绑定、密钥与用量记录的统一入口；上层通过它拿到可用的 ModelClient。 */
class ModelRepository(
    private val db: ModelDatabase,
    private val keys: ApiKeyStore,
    private val transport: Transport,
    private val settings: SettingsRepository,
) {
    val providers: Flow<List<ProviderConfig>> = db.providerDao().observeAll()
    val bindings: Flow<List<RoleBinding>> = db.roleBindingDao().observeAll()
    fun recentUsage(limit: Int): Flow<List<UsageRecord>> = db.usageDao().observeRecent(limit)

    private val usageSink = UsageSink { record ->
        try {
            db.usageDao().insert(record)
        } catch (e: Exception) {
            // 记账失败不能影响主流程，但不静默：写日志（日志里没有密钥）
            Log.e(TAG, "写入用量记录失败", e)
        }
    }

    /** apiKey：null 表示不改动已保存的密钥；空字符串表示清除。返回 Provider 的 id。 */
    suspend fun saveProvider(provider: ProviderConfig, apiKey: String?): Long {
        val id = db.providerDao().upsert(provider)
        val realId = if (provider.id != 0L) provider.id else id
        if (apiKey != null) {
            if (apiKey.isBlank()) keys.remove(realId) else keys.set(realId, apiKey.trim())
        }
        return realId
    }

    suspend fun deleteProvider(id: Long) {
        db.roleBindingDao().unbindProvider(id)
        db.providerDao().delete(id)
        keys.remove(id)
    }

    suspend fun getProvider(id: Long): ProviderConfig? = db.providerDao().get(id)

    /** 编辑页回显「是否已保存密钥」用；不把密钥本身交给界面。 */
    fun hasKey(providerId: Long): Boolean =
        try {
            !keys.get(providerId).isNullOrBlank()
        } catch (e: Exception) {
            Log.e(TAG, "读取密钥存储失败", e)
            false
        }

    suspend fun bindRole(binding: RoleBinding) = db.roleBindingDao().upsert(binding)

    /** 取某个 Provider 的客户端（角色可为空，例如在模型管理页测试连通性）。 */
    suspend fun clientFor(providerId: Long, role: Role?): ModelClient {
        val provider = db.providerDao().get(providerId)
            ?: throw ModelException(ModelError.badConfig("Provider 不存在，可能已被删除。"))
        val key = try {
            keys.get(providerId)
        } catch (e: Exception) {
            Log.e(TAG, "读取密钥存储失败", e)
            throw ModelException(ModelError.badConfig("无法访问加密的密钥存储（系统 Keystore 异常），请重新输入 API Key。"))
        }
        val binding = role?.let { db.roleBindingDao().get(it.name) }
        return ModelClient(
            provider = provider,
            apiKey = key,
            params = RoleParams.resolve(provider, binding),
            role = role,
            transport = transport,
            allowCleartext = settings.settings.first().allowCleartextHttp,
            usageSink = usageSink,
        )
    }

    /** 角色已绑定且 Provider 存在时返回客户端，否则返回 null。 */
    suspend fun clientForRole(role: Role): ModelClient? {
        val binding = db.roleBindingDao().get(role.name) ?: return null
        val providerId = binding.providerId ?: return null
        return clientFor(providerId, role)
    }

    private companion object {
        const val TAG = "ModelRepository"
    }
}
