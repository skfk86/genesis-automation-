package com.genesis.app.security

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the user's AI key encrypted on the phone. The encryption key lives in the Android
 * Keystore and never leaves it; the app's backup rules exclude this file, so the key is not
 * copied to any cloud backup.
 */
class SecretStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("genesis_secrets", Context.MODE_PRIVATE)

    @SuppressLint("ApplySharedPref")
    fun put(name: String, value: String?) {
        // commit(), not apply(): the write is on disk before we return, so killing the app right
        // after saving (or an update that restarts it) cannot lose the key.
        // A pasted key can carry spaces, line breaks or invisible marks (RTL marks, zero-width spaces);
        // HTTP refuses those in a header ("Malformed authentication credential"). Keys are plain ASCII.
        val clean = if (isApiKey(name)) value?.let { com.genesis.extensions.KeyText.clean(it) } else value
        if (clean.isNullOrBlank()) { prefs.edit().remove(name).commit(); return }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).commit()
    }

    /** Saved and readable, saved but can no longer be decrypted, or not saved at all. */
    enum class State { OK, UNREADABLE, MISSING }

    fun state(name: String): State = when {
        !has(name) -> State.MISSING
        get(name) != null -> State.OK
        else -> State.UNREADABLE
    }

    fun get(name: String): String? = runCatching {
        val data = Base64.decode(prefs.getString(name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_SIZE))
        }
        // Keys saved before cleaning existed are cleaned when read.
        String(cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE), Charsets.UTF_8)
            .let { if (isApiKey(name)) com.genesis.extensions.KeyText.clean(it) else it }
    }.getOrNull()

    /** AI and connector API keys (plain ASCII); OAuth tokens are JSON and kept exactly as given. */
    private fun isApiKey(name: String) = name.endsWith("_api_key") || name.startsWith("mcp_key_")

    fun has(name: String): Boolean = prefs.contains(name)

    // Synchronized: two first-time callers must not each create a key (the second would replace
    // the first in the Keystore, and whatever the first encrypted could never be read again).
    private fun key(): SecretKey = lock.let { synchronized(it) { keyLocked() } }

    private fun keyLocked(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        private val lock = Any()
        const val CLAUDE_KEY = "claude_api_key"
        const val GROQ_KEY = "groq_api_key"
        const val OPENROUTER_KEY = "openrouter_api_key"
        const val GEMINI_KEY = "gemini_api_key"
        const val DEEPSEEK_KEY = "deepseek_api_key"
        const val CUSTOM_KEY = "custom_api_key"
        const val CEREBRAS_KEY = "cerebras_api_key"
        const val MISTRAL_KEY = "mistral_api_key"
        const val ZAI_KEY = "zai_api_key"
        const val NVIDIA_KEY = "nvidia_api_key"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "genesis_secret_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
    }
}
