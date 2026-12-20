package com.dictatoreg.teleconnect.telegram

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores TDLib credentials and database key encrypted with an Android Keystore AES-GCM key. */
class TelegramCredentialsStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("telegram_user_secure", Context.MODE_PRIVATE)
    data class Credentials(val apiId: Int, val apiHash: String)
    fun save(credentials: Credentials) {
        require(credentials.apiId > 0 && credentials.apiHash.isNotBlank())
        val payload = (credentials.apiId.toString() + "\n" + credentials.apiHash).toByteArray(Charsets.UTF_8)
        preferences.edit().putString("credentials", encrypt(payload)).apply()
    }

    fun load(): Credentials? = runCatching {
        val encoded = preferences.getString("credentials", null) ?: return null
        val values = decrypt(encoded).toString(Charsets.UTF_8).split("\n", limit = 2)
        Credentials(values[0].toInt(), values[1])
    }.getOrNull()

    fun databaseKey(): ByteArray {
        val existing = preferences.getString("database_key", null)
        if (existing != null) return decrypt(existing)
        val generated = ByteArray(32).also(java.security.SecureRandom()::nextBytes)
        preferences.edit().putString("database_key", encrypt(generated)).apply()
        return generated
    }

    /** Pending channel metadata is encrypted with the Android Keystore AES-GCM key. */
    fun savePendingStorageChannel(channel: TelegramUserSession.StorageChannel) {
        val payload = listOf(
            channel.chatId.toString(),
            channel.telegramUserId.toString(),
            channel.inviteLink
        ).joinToString("\n").toByteArray(Charsets.UTF_8)
        preferences.edit().remove("pending_owner_storage_channel").putString("pending_owner_storage_channel_v2", encrypt(payload)).apply()
    }

    fun loadPendingStorageChannel(): TelegramUserSession.StorageChannel? = runCatching {
        val encoded = preferences.getString("pending_owner_storage_channel_v2", null) ?: return null
        val parts = decrypt(encoded).toString(Charsets.UTF_8).split("\n", limit = 3)
        require(parts.size == 3 && parts[2].startsWith("https://t.me/"))
        TelegramUserSession.StorageChannel(parts[0].toLong(), parts[1].toLong(), parts[2])
    }.getOrNull()

    fun clearPendingStorageChannel() {
        preferences.edit().remove("pending_owner_storage_channel").remove("pending_owner_storage_channel_v2").apply()
    }

    fun clearCredentials() { preferences.edit().remove("credentials").apply() }

    fun clearDatabaseKey() { preferences.edit().remove("database_key").apply() }

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray {
        val raw = Base64.decode(encoded, Base64.NO_WRAP)
        require(raw.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return cipher.doFinal(raw.copyOfRange(12, raw.size))
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private companion object { const val KEY_ALIAS = "teleconnect.telegram.user.v1" }
}
