package com.barta.keyboard.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONException
import org.json.JSONObject

/**
 * The backup file: a small JSON wrapper around the content (JSON, zipped).
 *
 * Locked, the content is encrypted with AES-256-GCM; the key comes from the password (PBKDF2, a
 * new salt for every file written). Whoever has the file sees only that it is a Barta backup.
 * Nothing about the password is in the file, so a forgotten password cannot be recovered.
 */
object BackupFile {

    /** The file is locked and none of the passwords given opens it. */
    class LockedException : Exception("locked")

    /** Not a Barta backup, damaged, or from a newer Barta. */
    class BadFileException(message: String, cause: Throwable? = null) : Exception(message, cause)

    /** [password]: the one that opened the file; null when it was not locked. */
    class Opened(val content: JSONObject, val password: String?) {
        val locked get() = password != null
    }

    fun write(content: JSONObject, password: String?): ByteArray {
        val zipped = zip(content.toString().toByteArray(Charsets.UTF_8))
        val out = JSONObject().put("app", APP).put("format", FORMAT).put("locked", password != null)
        if (password == null) {
            out.put("data", encode(zipped))
        } else {
            val random = SecureRandom()
            val salt = ByteArray(16).also(random::nextBytes)
            val iv = ByteArray(12).also(random::nextBytes)
            val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, iv, ITERATIONS)
            out.put("kdf", KDF).put("iterations", ITERATIONS).put("salt", encode(salt)).put("iv", encode(iv))
                .put("data", encode(cipher.doFinal(zipped)))
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    /** Opens a file; when it is locked, tries [passwords] in turn. */
    fun read(bytes: ByteArray, passwords: List<String>): Opened {
        try {
            val file = JSONObject(String(bytes, Charsets.UTF_8))
            if (file.optString("app") != APP) throw BadFileException("not a Barta backup")
            if (file.getInt("format") > FORMAT) throw BadFileException("made by a newer Barta")
            val data = decode(file.getString("data"))
            if (!file.getBoolean("locked")) return Opened(content(data), null)

            if (file.getString("kdf") != KDF) throw BadFileException("unknown lock")
            val iterations = file.getInt("iterations")
            if (iterations !in 1..MAX_ITERATIONS) throw BadFileException("unknown lock")
            val salt = decode(file.getString("salt"))
            val iv = decode(file.getString("iv"))
            for (password in passwords.distinct()) {
                // GCM checks the content: a wrong password fails here, it never gives wrong data.
                val plain = try {
                    cipher(Cipher.DECRYPT_MODE, password, salt, iv, iterations).doFinal(data)
                } catch (_: GeneralSecurityException) {
                    continue
                }
                return Opened(content(plain), password)
            }
        } catch (e: JSONException) {
            throw BadFileException("damaged", e)
        } catch (e: IOException) {
            throw BadFileException("damaged", e)
        } catch (e: IllegalArgumentException) {
            throw BadFileException("damaged", e)
        }
        throw LockedException()
    }

    private fun content(zipped: ByteArray) = JSONObject(String(unzip(zipped), Charsets.UTF_8))

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray, iterations: Int): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val key = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        spec.clearPassword()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD("$APP $FORMAT".toByteArray())
        }
    }

    private fun zip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun unzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw BadFileException("too big")
            }
        }
        return out.toByteArray()
    }

    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)

    /** No backup is near this size; a bigger file is something else. */
    const val MAX_BYTES = 40 * 1024 * 1024
    const val MIN_PASSWORD = 8

    private const val APP = "barta-backup"
    private const val FORMAT = 1
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 5_000_000
}
