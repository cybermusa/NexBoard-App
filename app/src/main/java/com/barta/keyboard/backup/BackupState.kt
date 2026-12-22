package com.barta.keyboard.backup

import android.content.Context
import android.net.Uri
import java.util.UUID
import org.json.JSONObject

/** Why the last sync did not work. */
enum class BackupProblem {
    /** The file is locked with a password this phone does not have, or none is set yet. */
    NEED_PASSWORD,
    /** The file cannot be opened: offline, deleted, or the permission is gone. */
    NO_ACCESS,
    BAD_FILE,
    FAILED,
}

class BackupException(val problem: BackupProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** What this phone remembers about its backups: the lock switch, the Drive file, the last sync. */
class BackupState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("barta_backup", Context.MODE_PRIVATE)

    /** Lock backups with the password. On unless the user turns it off. */
    var lock: Boolean
        get() = prefs.getBoolean("lock", true)
        set(v) = prefs.edit().putBoolean("lock", v).apply()

    /** The file in Google Drive, or null when sync is not set up. */
    val file: Uri? get() = prefs.getString("file", null)?.let(Uri::parse)
    val connected get() = file != null

    var daily: Boolean
        get() = prefs.getBoolean("daily", true)
        set(v) = prefs.edit().putBoolean("daily", v).apply()

    /** When the last sync worked; 0 = never. */
    val lastSync: Long get() = prefs.getLong("last_sync", 0L)

    var problem: BackupProblem?
        get() = BackupProblem.entries.firstOrNull { it.name == prefs.getString("problem", null) }
        set(v) = prefs.edit().putString("problem", v?.name).apply()

    /** For the first sync: take the file's settings (true) or keep this phone's. */
    val preferFile: Boolean get() = prefs.getBoolean("prefer_file", true)

    /** A random name for this phone inside the file, to see whether its last sync is still in it. */
    val phoneId: String
        get() = prefs.getString("phone_id", null)
            ?: UUID.randomUUID().toString().take(8).also { prefs.edit().putString("phone_id", it).apply() }

    /** What the file held after this phone's last sync (see [SettingsMerge]). */
    class Base(val settings: Map<String, String>, val keyHash: String?, val locked: Boolean, val round: Int)

    val base: Base?
        get() {
            val o = prefs.getString("base", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
            return Base(
                o.getJSONObject("settings").toStringMap(),
                o.optString("key").ifEmpty { null },
                o.getBoolean("locked"),
                o.getInt("round"),
            )
        }

    fun connect(file: Uri, preferFile: Boolean) =
        prefs.edit().putString("file", file.toString()).putBoolean("prefer_file", preferFile)
            .remove("base").remove("last_sync").remove("problem").apply()

    fun disconnect() =
        prefs.edit().remove("file").remove("base").remove("last_sync").remove("problem").apply()

    fun synced(base: Base) {
        val o = JSONObject().put("settings", JSONObject(base.settings)).put("key", base.keyHash.orEmpty())
            .put("locked", base.locked).put("round", base.round)
        prefs.edit().putString("base", o.toString()).putLong("last_sync", System.currentTimeMillis()).remove("problem").apply()
    }
}

fun JSONObject.toStringMap(): Map<String, String> = keys().asSequence().associateWith { getString(it) }
