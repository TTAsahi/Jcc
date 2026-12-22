package com.example.phoneagent.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** API Key 存取（按 Provider id）。密钥只存这里，不进 Room、不进日志。 */
interface ApiKeyStore {
    fun get(providerId: Long): String?
    fun set(providerId: Long, key: String)
    fun remove(providerId: Long)
}

class EncryptedApiKeyStore(private val context: Context) : ApiKeyStore {

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun get(providerId: Long): String? = prefs.getString(keyOf(providerId), null)

    override fun set(providerId: Long, key: String) {
        prefs.edit().putString(keyOf(providerId), key).apply()
    }

    override fun remove(providerId: Long) {
        prefs.edit().remove(keyOf(providerId)).apply()
    }

    private fun keyOf(providerId: Long) = "provider_$providerId"

    private companion object {
        const val FILE_NAME = "provider_keys"
    }
}
