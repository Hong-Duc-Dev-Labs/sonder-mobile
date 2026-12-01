package dev.sonder.mobile.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.pairingDataStore by preferencesDataStore(name = "sonder_pairing_secure")

@Serializable
data class PairedServerConfig(
    val host: String,
    val port: Int,
    val fingerprint: String,
    val serverName: String,
    val deviceId: String,
    val token: String,
) {
    val baseUrl: String get() = "https://$host:$port"
}

/**
 * Android Keystore AES-256-GCM encrypted DataStore for paired server credentials
 * (replaces deprecated EncryptedSharedPreferences).
 */
class PairingStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val encryptedBlobKey = stringPreferencesKey("paired_server_gcm_v1")

    val configFlow: Flow<PairedServerConfig?> = context.pairingDataStore.data.map { prefs ->
        val encoded = prefs[encryptedBlobKey] ?: return@map null
        runCatching {
            val plaintext = decrypt(encoded)
            json.decodeFromString<PairedServerConfig>(plaintext)
        }.getOrNull()
    }

    suspend fun save(config: PairedServerConfig) {
        val serialized = json.encodeToString(config)
        val encrypted = encrypt(serialized)
        context.pairingDataStore.edit { prefs ->
            prefs[encryptedBlobKey] = encrypted
        }
    }

    suspend fun clear() {
        context.pairingDataStore.edit { prefs ->
            prefs.remove(encryptedBlobKey)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > GCM_IV_LEN) { "Corrupt encrypted pairing blob" }
        val iv = combined.copyOfRange(0, GCM_IV_LEN)
        val ciphertext = combined.copyOfRange(GCM_IV_LEN, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = cipher.doFinal(ciphertext)
        return String(plaintext, Charsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sonder_pairing_aes256_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
    }
}
