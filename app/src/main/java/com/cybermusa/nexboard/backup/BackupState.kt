package com.cybermusa.nexboard.backup

import android.content.Context
import java.util.UUID
import org.json.JSONObject

/** Why the last sync did not work. */
enum class BackupProblem {
    /** The file is locked with a password this phone does not have, or none is set yet. */
    NEED_PASSWORD,
    /** The file on the phone cannot be opened. */
    NO_ACCESS,
    BAD_FILE,
    OFFLINE,
    /** The user has to allow NexBoard in Google's window (again). */
    NEED_GOOGLE,
    /** Google does not know this app: its package name and signing key are in no Google Cloud project. */
    NOT_REGISTERED,
    /** A phone without Google Play services, or with old ones. */
    NO_GOOGLE,
    DRIVE_FULL,
    FAILED,
}

class BackupException(val problem: BackupProblem, cause: Throwable? = null) : Exception(problem.name, cause)

/** What this phone remembers about its backups: the lock switch, the Google account, the last sync. */
class BackupState(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("barta_backup", Context.MODE_PRIVATE)

    /** Lock backups with the password. On unless the user turns it off. */
    var lock: Boolean
        get() = prefs.getBoolean("lock", true)
        set(v) = prefs.edit().putBoolean("lock", v).apply()

    /** The Gmail address whose Drive is used, or null when sync is not set up. Only on this phone, never in a file. */
    val account: String? get() = prefs.getString("account", null)
    val connected get() = account != null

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

    fun connect(account: String, preferFile: Boolean) {
        disconnect()
        prefs.edit().putString("account", account).putBoolean("prefer_file", preferFile).apply()
    }

    /** ("file" is from v0.7.4–0.7.6, when the user picked the file in Drive.) */
    fun disconnect() =
        prefs.edit().remove("account").remove("file").remove("base").remove("last_sync").remove("problem").apply()

    fun synced(base: Base) {
        val o = JSONObject().put("settings", JSONObject(base.settings)).put("key", base.keyHash.orEmpty())
            .put("locked", base.locked).put("round", base.round)
        prefs.edit().putString("base", o.toString()).putLong("last_sync", System.currentTimeMillis()).remove("problem").apply()
    }
}

fun JSONObject.toStringMap(): Map<String, String> = keys().asSequence().associateWith { getString(it) }
