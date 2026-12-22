package com.barta.keyboard.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.barta.keyboard.R
import com.barta.keyboard.ai.SecureStore
import com.barta.keyboard.ai.SecureStore.Secret
import com.barta.keyboard.backup.Backup
import com.barta.keyboard.backup.BackupException
import com.barta.keyboard.backup.BackupFile
import com.barta.keyboard.backup.BackupProblem
import com.barta.keyboard.backup.BackupState
import com.barta.keyboard.backup.SyncJob
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The steps behind the Backup & sync settings: file windows, password and choice dialogs, and
 * running [Backup] in the background. Make it in onCreate (it registers for results).
 */
class BackupController(private val activity: AppCompatActivity, private val rows: SettingsRows) {

    val state = BackupState(activity)
    private val secrets = SecureStore.get(activity)

    enum class Step { SAVE, RESTORE, SYNC }

    /** What is running, shown under its row: locking or opening a file takes seconds on a slow phone. */
    var busy: Step? = null
        private set

    val hasPassword get() = secrets.has(Secret.BACKUP_PASSWORD)

    private val saveTo = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(TYPE)) { it?.let(::saveFile) }
    private val restoreFrom = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { file -> openForRestore(file, null) } }
    private val startIn = activity.registerForActivityResult(ActivityResultContracts.CreateDocument(TYPE)) { it?.let(::start) }
    private val joinWith = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { file -> if (usable(file)) join(file, null) } }

    // ---------------------------------------------------------------- what the rows call

    fun save() = withPassword {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        pick { saveTo.launch("barta_backup_$day.barta") }
    }

    fun restore() = pick { restoreFrom.launch(arrayOf("*/*")) }

    fun startSync() = withPassword { pick { startIn.launch("barta_sync.barta") } }

    fun joinSync() = pick { joinWith.launch(arrayOf("*/*")) }

    fun syncNow() {
        if (state.problem == BackupProblem.NEED_PASSWORD) {
            // Another phone changed the password, or none is set here.
            val file = state.file ?: return
            if (hasPassword) askPassword { checkPassword(file, it) { runSync() } } else withPassword { runSync() }
        } else {
            withPassword { runSync() }
        }
    }

    fun setLock(on: Boolean) {
        state.lock = on
        rows.refreshAll()
        // The file in Drive is locked or unlocked right away.
        if (state.connected) syncNow()
    }

    fun setDaily(on: Boolean) {
        state.daily = on
        SyncJob.update(activity)
    }

    fun changePassword() = newPassword {
        state.lock = true
        rows.refreshAll()
        if (state.connected) runSync()
    }

    fun stopSync() {
        state.file?.let { runCatching { activity.contentResolver.releasePersistableUriPermission(it, READ_WRITE) } }
        state.disconnect()
        SyncJob.update(activity)
        rows.refreshAll()
    }

    /** The line under "Sync now". */
    fun status(): String = when {
        busy == Step.SYNC -> str(R.string.sync_working)
        state.problem != null -> str(message(state.problem!!))
        state.lastSync == 0L -> str(R.string.sync_never)
        else -> activity.getString(R.string.sync_last, time(state.lastSync))
    }

    // ---------------------------------------------------------------- file

    private fun saveFile(file: Uri) = work(Step.SAVE, { Backup.save(activity.applicationContext, file) }) { toast(R.string.backup_saved) }

    private fun openForRestore(file: Uri, password: String?): Unit =
        work(
            Step.RESTORE,
            { Backup.open(activity.applicationContext, file, password) },
            needPassword = { askPassword(wrong = password != null) { openForRestore(file, it) } },
        ) { info ->
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.restore_title)
                .setMessage(activity.getString(R.string.restore_message, info.device, time(info.saved), info.words))
                .setNegativeButton(R.string.dialog_cancel, null)
                .setPositiveButton(R.string.restore_yes) { _, _ ->
                    work(Step.RESTORE, { Backup.restore(activity.applicationContext, info) }) { toast(R.string.restore_done) }
                }
                .show()
        }

    // ---------------------------------------------------------------- Google Drive

    /** A new file in Drive: this phone is the first one. */
    private fun start(file: Uri) {
        if (usable(file)) {
            connect(file, preferFile = false)
        } else {
            // Made a moment ago by this very step, and still empty.
            runCatching { DocumentsContract.deleteDocument(activity.contentResolver, file) }
        }
    }

    /** A file another phone started. */
    private fun join(file: Uri, password: String?): Unit =
        work(
            Step.SYNC,
            { Backup.open(activity.applicationContext, file, password) },
            needPassword = { askPassword(wrong = password != null) { join(file, it) } },
        ) { info ->
            info.opened.password?.let {
                secrets.set(Secret.BACKUP_PASSWORD, it)
                state.lock = true
            }
            withPassword {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.join_settings_title)
                    .setMessage(activity.getString(R.string.join_settings_message, info.device, time(info.saved)))
                    .setNegativeButton(R.string.join_settings_phone) { _, _ -> connect(file, preferFile = false) }
                    .setPositiveButton(R.string.join_settings_file) { _, _ -> connect(file, preferFile = true) }
                    .show()
            }
        }

    private fun connect(file: Uri, preferFile: Boolean) {
        val kept = runCatching { activity.contentResolver.takePersistableUriPermission(file, READ_WRITE) }.isSuccess
        if (!kept) return tell(R.string.sync_not_allowed)
        state.connect(file, preferFile)
        SyncJob.update(activity)
        runSync()
    }

    /** A file on the phone itself never reaches another phone. */
    private fun usable(file: Uri): Boolean {
        if (file.authority !in ON_THIS_PHONE) return true
        tell(R.string.sync_not_drive)
        return false
    }

    private fun runSync() = work(Step.SYNC, { Backup.sync(activity.applicationContext) }, needPassword = { rows.refreshAll() }) { toast(R.string.sync_done) }

    // ---------------------------------------------------------------- password

    /** Runs [then] when the lock has a password, or is off; asks for a new password first when needed. */
    private fun withPassword(then: () -> Unit) {
        if (!state.lock || hasPassword) then() else newPassword(offerNone = true, then)
    }

    private fun newPassword(offerNone: Boolean = false, then: () -> Unit) =
        passwordDialog(
            R.string.password_new_title, R.string.password_new_message, repeat = true,
            neutral = if (offerNone) R.string.password_none else null,
            onNeutral = {
                state.lock = false
                rows.refreshAll()
                then()
            },
        ) {
            // The file in Drive keeps the old lock until the next sync.
            if (state.connected && !secrets.has(Secret.OLD_BACKUP_PASSWORD)) {
                secrets.set(Secret.OLD_BACKUP_PASSWORD, secrets.get(Secret.BACKUP_PASSWORD))
            }
            secrets.set(Secret.BACKUP_PASSWORD, it)
            rows.refreshAll()
            then()
        }

    private fun askPassword(wrong: Boolean = false, onPassword: (String) -> Unit) =
        passwordDialog(R.string.password_ask_title, if (wrong) R.string.password_wrong else R.string.password_ask_message, repeat = false, onPassword = onPassword)

    /** Keeps [password] only when it opens [file]. */
    private fun checkPassword(file: Uri, password: String, then: () -> Unit) {
        work(
            Step.SYNC,
            { Backup.open(activity.applicationContext, file, password) },
            needPassword = { askPassword(wrong = true) { checkPassword(file, it, then) } },
        ) { info ->
            info.opened.password?.let { secrets.set(Secret.BACKUP_PASSWORD, it) }
            then()
        }
    }

    private fun passwordDialog(
        @StringRes title: Int,
        @StringRes message: Int,
        repeat: Boolean,
        @StringRes neutral: Int? = null,
        onNeutral: () -> Unit = {},
        onPassword: (String) -> Unit,
    ) {
        val (firstBox, first) = rows.textField(singleLine = true, password = true)
        first.hint = str(R.string.password_field)
        val (secondBox, second) = rows.textField(singleLine = true, password = true)
        second.hint = str(R.string.password_repeat)
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(firstBox)
            if (repeat) addView(secondBox)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(message)
            .setView(fields)
            .setNegativeButton(R.string.dialog_cancel, null)
            .setPositiveButton(R.string.dialog_ok, null)
            .apply { if (neutral != null) setNeutralButton(neutral) { _, _ -> onNeutral() } }
            .show()
        first.requestFocus()
        dialog.window?.let { WindowCompat.getInsetsController(it, first).show(WindowInsetsCompat.Type.ime()) }
        // Set here, not in the builder: a mistake must not close the dialog.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = first.text?.toString().orEmpty()
            when {
                repeat && value.length < BackupFile.MIN_PASSWORD -> toast(R.string.password_short)
                repeat && value != second.text?.toString() -> toast(R.string.password_different)
                value.isEmpty() -> toast(R.string.password_ask_message)
                else -> {
                    dialog.dismiss()
                    onPassword(value)
                }
            }
        }
        dialog.setOnDismissListener { rows.refreshAll() }
    }

    // ---------------------------------------------------------------- small things

    /** Runs [job] off the main thread, then [done] with its result, or tells what went wrong. */
    private fun <T> work(step: Step, job: () -> T, needPassword: (() -> Unit)? = null, done: (T) -> Unit) {
        if (busy != null) return toast(R.string.sync_busy)
        busy = step
        rows.refreshAll()
        Thread({
            val result = runCatching(job)
            activity.runOnUiThread {
                busy = null
                if (activity.isDestroyed) return@runOnUiThread
                rows.refreshAll()
                result.onSuccess(done).onFailure {
                    val problem = (it as? BackupException)?.problem ?: BackupProblem.FAILED
                    if (problem == BackupProblem.NEED_PASSWORD && needPassword != null) needPassword() else tell(message(problem))
                }
            }
        }, "BartaBackup").start()
    }

    private fun pick(open: () -> Unit) {
        runCatching(open).onFailure { toast(R.string.backup_no_picker) }
    }

    @StringRes
    private fun message(problem: BackupProblem): Int = when (problem) {
        BackupProblem.NEED_PASSWORD -> R.string.problem_password
        BackupProblem.NO_ACCESS -> R.string.problem_access
        BackupProblem.BAD_FILE -> R.string.problem_bad_file
        BackupProblem.FAILED -> R.string.problem_failed
    }

    private fun tell(@StringRes message: Int) {
        MaterialAlertDialogBuilder(activity).setMessage(message).setPositiveButton(R.string.dialog_ok, null).show()
    }

    private fun time(at: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date(at))
    private fun str(@StringRes res: Int) = activity.getString(res)
    private fun toast(@StringRes res: Int) = Toast.makeText(activity, res, Toast.LENGTH_LONG).show()

    private companion object {
        const val TYPE = "application/octet-stream"
        const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val ON_THIS_PHONE = setOf(
            "com.android.externalstorage.documents",
            "com.android.providers.downloads.documents",
            "com.android.providers.media.documents",
        )
    }
}
