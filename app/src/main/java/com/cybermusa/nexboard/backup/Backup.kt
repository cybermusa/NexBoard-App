package com.cybermusa.nexboard.backup

import android.content.Context
import android.net.Uri
import android.os.Build
import com.cybermusa.nexboard.ai.SecureStore
import com.cybermusa.nexboard.ai.SecureStore.Secret
import com.cybermusa.nexboard.suggest.DictionaryData
import com.cybermusa.nexboard.suggest.UserDictionary
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Backup and sync. One file format for both ([BackupFile]): settings, AI settings, learned words
 * with their pairs, removed words, and, only when locked, the Gemini key. Never the clipboard,
 * the tap log or recordings.
 *
 * Sync works on one file in NexBoard's own hidden folder in the user's Google Drive ([DriveFolder]).
 * Each phone reads the file, joins it with its own data, and writes it back if something changed.
 *
 * Everything here blocks: call it on a background thread.
 */
object Backup {

    private const val SETTINGS = "settings"
    private const val DICTIONARY = "dictionary"
    private const val KEY = "gemini_key"
    private const val ROUNDS = "rounds"

    /** What a file holds, to show before restoring it. */
    class Info(val device: String, val saved: Long, val words: Int, val opened: BackupFile.Opened)

    // ---------------------------------------------------------------- a file on the phone

    /** Saves a backup into [file]. */
    fun save(context: Context, file: Uri) = guarded {
        val dictionary = UserDictionary.get(context).merge(null)
        val password = password(context, BackupState(context))
        val key = SecureStore.get(context).get(Secret.GEMINI_KEY).ifEmpty { null }
        write(context, file, BackupFile.write(content(SettingsData.read(context), dictionary, key.takeIf { password != null }), password))
    }

    /** Opens [file] with the saved password or [password]; throws NEED_PASSWORD when neither fits. */
    fun open(context: Context, file: Uri, password: String? = null): Info = guarded { info(context, read(context, file), password) }

    private fun info(context: Context, bytes: ByteArray, password: String?): Info {
        val opened = BackupFile.read(bytes, listOfNotNull(password) + passwords(context))
        val c = opened.content
        return Info(c.optString("device"), c.optLong("saved"), c.optJSONObject(DICTIONARY)?.optJSONArray("words")?.length() ?: 0, opened)
    }

    /** Adds the words of a backup to this phone's and takes its settings. */
    fun restore(context: Context, info: Info) = guarded {
        val c = info.opened.content
        UserDictionary.get(context).merge(dictionary(c), restore = true)
        SettingsData.write(context, settings(c))
        c.optString(KEY).ifEmpty { null }?.let { SecureStore.get(context).set(Secret.GEMINI_KEY, it) }
    }

    // ---------------------------------------------------------------- the file in Google Drive

    /** Like [open], for the file another phone left in [drive]; null when there is none. */
    fun open(context: Context, drive: DriveFolder, password: String?): Info? = guarded {
        drive.find()?.let { info(context, drive.read(it), password) }
    }

    /** One sync with the file in Drive. The outcome is also kept in [BackupState]. */
    @Synchronized
    fun sync(context: Context) {
        val state = BackupState(context)
        val account = state.account ?: return
        try {
            guarded { sync(context, state, DriveFolder { refused -> GoogleAccess.token(context, account, refused) }) }
        } catch (e: BackupException) {
            state.problem = e.problem
            throw e
        }
    }

    private fun sync(context: Context, state: BackupState, drive: DriveFolder) {
        val secrets = SecureStore.get(context)
        // No file yet: this is the first phone, or the user deleted NexBoard's data in Drive.
        val file = drive.find()
        val opened = file?.let { BackupFile.read(drive.read(it), passwords(context)) }
        val base = state.base
        // Another phone locked it: lock here too. Only turning the switch off here unlocks it.
        if (opened?.locked == true && base?.locked != true) state.lock = true
        val password = password(context, state)

        val fromFile = opened?.let { dictionary(it.content) } ?: DictionaryData()
        val before = fromFile.toJson().toString()
        val dictionary = UserDictionary.get(context).merge(fromFile)

        val fileSettings = opened?.let { settings(it.content) }.orEmpty()
        val phoneSettings = SettingsData.read(context)
        val rounds = opened?.content?.optJSONObject(ROUNDS) ?: JSONObject()
        // This phone's last sync is not in the file (two phones wrote at the same time): then its
        // settings must not be taken for unchanged ones.
        val lost = base != null && rounds.optInt(state.phoneId) < base.round
        val first = base == null || lost
        val preferFile = !lost && state.preferFile
        val settings = when {
            opened == null -> phoneSettings
            !first -> SettingsMerge.merge(SettingsData.names, phoneSettings, fileSettings, base!!.settings)
            preferFile -> fileSettings
            else -> SettingsMerge.whole(SettingsData.names, phoneSettings, fileSettings)
        }
        SettingsData.write(context, settings)

        val phoneKey = secrets.get(Secret.GEMINI_KEY).ifEmpty { null }
        val fileKey = opened?.content?.optString(KEY)?.ifEmpty { null }
        val key = when {
            opened == null || !opened.locked -> phoneKey // an unlocked file never says anything about the key
            secrets.unreadable(Secret.GEMINI_KEY) -> fileKey
            first -> if (preferFile) fileKey ?: phoneKey else phoneKey ?: fileKey
            hash(phoneKey) == base!!.keyHash -> fileKey
            else -> phoneKey
        }
        if (key != phoneKey) secrets.set(Secret.GEMINI_KEY, key.orEmpty())

        var round = base?.round ?: 0
        val sameLock = opened != null && opened.password == password
        val sameKey = password == null || key == fileKey
        if (!sameLock || !sameKey || lost || settings != fileSettings || dictionary.toJson().toString() != before) {
            round = maxOf(round, rounds.optInt(state.phoneId)) + 1
            rounds.put(state.phoneId, round)
            val content = content(settings, dictionary, key.takeIf { password != null }).put(ROUNDS, rounds)
            drive.write(file, BackupFile.write(content, password))
        }
        secrets.set(Secret.OLD_BACKUP_PASSWORD, "")
        state.synced(BackupState.Base(settings, if (password != null) hash(key) else null, password != null, round))
    }

    // ---------------------------------------------------------------- parts

    private fun content(settings: Map<String, String>, dictionary: DictionaryData, key: String?): JSONObject =
        JSONObject()
            .put("device", Build.MODEL)
            .put("saved", System.currentTimeMillis())
            .put(SETTINGS, JSONObject(settings))
            .put(DICTIONARY, dictionary.toJson())
            .apply { if (key != null) put(KEY, key) }

    private fun settings(content: JSONObject) = content.optJSONObject(SETTINGS)?.toStringMap().orEmpty()

    private fun dictionary(content: JSONObject) =
        DictionaryData.fromJson(content.optJSONObject(DICTIONARY) ?: JSONObject(), System.currentTimeMillis())

    /** The password to lock with, null when the lock is off. */
    private fun password(context: Context, state: BackupState): String? =
        if (!state.lock) {
            null
        } else {
            SecureStore.get(context).get(Secret.BACKUP_PASSWORD).ifEmpty { throw BackupException(BackupProblem.NEED_PASSWORD) }
        }

    private fun passwords(context: Context): List<String> =
        listOf(Secret.BACKUP_PASSWORD, Secret.OLD_BACKUP_PASSWORD).map { SecureStore.get(context).get(it) }.filter { it.isNotEmpty() }

    private fun hash(value: String?): String? = value?.let { v ->
        MessageDigest.getInstance("SHA-256").digest(v.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun read(context: Context, file: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(file) ?: throw FileNotFoundException()
        return input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > BackupFile.MAX_BYTES) throw BackupFile.BadFileException("too big")
            }
            out.toByteArray()
        }
    }

    /** Replaces the file's content and reads it back: some places do not cut off an old, longer file. */
    private fun write(context: Context, file: Uri, bytes: ByteArray) {
        for (mode in listOf("wt", "rwt")) {
            val written = runCatching {
                context.contentResolver.openOutputStream(file, mode)!!.use { it.write(bytes) }
            }
            if (written.isSuccess && read(context, file).contentEquals(bytes)) return
        }
        throw IOException("not written")
    }

    private inline fun <T> guarded(work: () -> T): T =
        try {
            work()
        } catch (e: BackupException) {
            throw e
        } catch (e: BackupFile.LockedException) {
            throw BackupException(BackupProblem.NEED_PASSWORD, e)
        } catch (e: BackupFile.BadFileException) {
            throw BackupException(BackupProblem.BAD_FILE, e)
        } catch (e: FileNotFoundException) {
            throw BackupException(BackupProblem.NO_ACCESS, e)
        } catch (e: SecurityException) {
            throw BackupException(BackupProblem.NO_ACCESS, e)
        } catch (e: Exception) {
            throw BackupException(BackupProblem.FAILED, e)
        }
}
