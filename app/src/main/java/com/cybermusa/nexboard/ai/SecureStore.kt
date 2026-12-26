package com.cybermusa.nexboard.ai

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
 * Secret keys (Gemini key, the backup password), encrypted with an AES key that lives in the
 * Android Keystore and never leaves the phone. Kept apart from the normal settings and out of
 * Android's own backup (allowBackup=false). The Gemini key goes into a NexBoard backup only when that
 * is locked with the user's password; the password itself never leaves the phone.
 */
class SecureStore private constructor(context: Context) {

    enum class Secret(val pref: String) {
        GEMINI_KEY("gemini_key"),
        BACKUP_PASSWORD("backup_password"),
        /** The one before a change: the file in Drive is still locked with it until the next sync. */
        OLD_BACKUP_PASSWORD("old_backup_password"),
    }

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    init {
        // The Google Translate key was dropped (v0.6.2): do not keep it on the phone.
        if (prefs.contains(OLD_TRANSLATE_KEY)) prefs.edit().remove(OLD_TRANSLATE_KEY).apply()
    }

    fun get(secret: Secret): String {
        val stored = prefs.getString(secret.pref, null) ?: return ""
        return runCatching {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun has(secret: Secret): Boolean = get(secret).isNotEmpty()

    /** Something is stored but cannot be read (the Keystore lost its key): not the same as not set. */
    fun unreadable(secret: Secret): Boolean = prefs.contains(secret.pref) && !has(secret)

    fun set(secret: Secret, value: String) {
        val v = value.trim()
        if (v.isEmpty()) {
            prefs.edit().remove(secret.pref).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val out = cipher.iv + cipher.doFinal(v.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(secret.pref, Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    private fun key(): SecretKey {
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
        private const val FILE = "barta_secure"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "barta_secrets"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val OLD_TRANSLATE_KEY = "translate_key"

        /** Shows the first and last characters only, e.g. "AIza…x9Q". */
        fun mask(value: String): String =
            if (value.length <= 8) "••••" else value.take(4) + "••••" + value.takeLast(3)

        @Volatile
        private var instance: SecureStore? = null

        fun get(context: Context): SecureStore =
            instance ?: synchronized(this) {
                instance ?: SecureStore(context).also { instance = it }
            }
    }
}
