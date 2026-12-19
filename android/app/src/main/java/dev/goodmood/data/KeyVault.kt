package dev.goodmood.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Расшифрованные ключи текущего пользователя (только в памяти). */
class KeyRing(
    val master: ByteArray,
    val personal: ByteArray,
    val couple: ByteArray?,
    val archive: List<ByteArray>,
) {
    val coupleKeys: List<ByteArray> get() = listOfNotNull(couple) + archive
}

/**
 * Мастер-ключ на устройстве. Сам он зашифрован ключом из Android Keystore
 * (аппаратное хранилище): извлечь его из файлов приложения нельзя.
 */
class KeyVault(context: Context) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val alias = "goodmood_vault"

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun saveMaster(userId: String, raw: ByteArray) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        val blob = Crypto.b64url(c.iv + c.doFinal(raw))
        prefs.edit().clear().putString("uid", userId).putString("master", blob).apply()
    }

    fun loadMaster(userId: String): ByteArray? {
        if (prefs.getString("uid", null) != userId) return null
        val blob = prefs.getString("master", null) ?: return null
        return runCatching {
            val raw = Crypto.unb64url(blob)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, raw, 0, 12))
            c.doFinal(raw, 12, raw.size - 12)
        }.getOrNull()
    }

    fun clear() = prefs.edit().clear().apply()
}

class NeedsUnlockException : Exception("Нужно ввести пароль")
