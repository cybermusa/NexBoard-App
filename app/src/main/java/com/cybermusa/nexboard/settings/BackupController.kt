package com.cybermusa.nexboard.settings

import android.net.Uri
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.cybermusa.nexboard.R
import com.cybermusa.nexboard.ai.SecureStore
import com.cybermusa.nexboard.ai.SecureStore.Secret
import com.cybermusa.nexboard.backup.Backup
import com.cybermusa.nexboard.backup.BackupException
import com.cybermusa.nexboard.backup.BackupFile
import com.cybermusa.nexboard.backup.BackupProblem
import com.cybermusa.nexboard.backup.BackupState
import com.cybermusa.nexboard.backup.DriveFolder
import com.cybermusa.nexboard.backup.GoogleAccess
import com.cybermusa.nexboard.backup.SyncJob
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The steps behind the Backup & sync settings: file and Google windows, password and choice dialogs, and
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
    private val googleWindow = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { window ->
        runCatching { GoogleAccess.client(activity).getAuthorizationResultFromIntent(window.data) }.onSuccess(::allowed).onFailure(::refused)
    }

    // ---------------------------------------------------------------- what the rows call

    fun save() = withPassword {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        pick { saveTo.launch("nexboard_backup_$day.nexboard") }
    }

    fun restore() = pick { restoreFrom.launch(arrayOf("*/*")) }

    /** "Connect Google Drive": Google's window with the accounts, then the first sync. */
    fun connect() {
        if (busy != null) return toast(R.string.sync_busy)
        busy = Step.SYNC
        rows.refreshAll()
        GoogleAccess.client(activity).authorize(GoogleAccess.choose()).addOnCompleteListener(activity) { asked ->
            busy = null
            rows.refreshAll()
            val result = asked.exception?.let { return@addOnCompleteListener refused(it) } ?: asked.result
            val window = result.pendingIntent.takeIf { result.hasResolution() } ?: return@addOnCompleteListener allowed(result)
            runCatching { googleWindow.launch(IntentSenderRequest.Builder(window.intentSender).build()) }.onFailure(::refused)
        }
    }

    fun syncNow() = when (state.problem) {
        BackupProblem.NEED_GOOGLE -> connect()
        // Another phone changed the password, or none is set here.
        BackupProblem.NEED_PASSWORD -> if (hasPassword) askPassword(onPassword = ::checkPassword) else withPassword { runSync() }
        else -> withPassword { runSync() }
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

    /** Google's window did not end with a yes. Closing it is no mistake and needs no message. */
    private fun refused(error: Throwable) {
        GoogleAccess.problem(error)?.let { tell(message(it)) }
    }

    private fun allowed(result: AuthorizationResult) {
        val token = result.accessToken
        if (token == null || DriveFolder.SCOPE !in result.grantedScopes) return tell(message(BackupProblem.NEED_GOOGLE))
        join(DriveFolder { refused -> if (refused == null) token else throw BackupException(BackupProblem.NEED_GOOGLE) }, null)
    }

    /** Looks whether another phone synced to this account before. */
    private fun join(drive: DriveFolder, password: String?): Unit =
        work(
            Step.SYNC,
            { drive.email() to Backup.open(activity.applicationContext, drive, password) },
            needPassword = { askPassword(wrong = password != null) { join(drive, it) } },
        ) { (account, info) ->
            info?.opened?.password?.let {
                secrets.set(Secret.BACKUP_PASSWORD, it)
                state.lock = true
            }
            withPassword {
                when {
                    account == state.account -> runSync() // only allowed again
                    info == null -> start(account, preferFile = false)
                    else -> MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.join_settings_title)
                        .setMessage(activity.getString(R.string.join_settings_message, info.device, time(info.saved)))
                        .setNegativeButton(R.string.join_settings_phone) { _, _ -> start(account, preferFile = false) }
                        .setPositiveButton(R.string.join_settings_file) { _, _ -> start(account, preferFile = true) }
                        .show()
                }
            }
        }

    private fun start(account: String, preferFile: Boolean) {
        state.connect(account, preferFile)
        SyncJob.update(activity)
        runSync()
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

    /** Keeps [password] only when it opens the file in Drive, then syncs. */
    private fun checkPassword(password: String) {
        val app = activity.applicationContext
        val account = state.account ?: return
        work(
            Step.SYNC,
            { Backup.open(app, DriveFolder { refused -> GoogleAccess.token(app, account, refused) }, password) },
            needPassword = { askPassword(wrong = true, onPassword = ::checkPassword) },
        ) { info ->
            info?.opened?.password?.let { secrets.set(Secret.BACKUP_PASSWORD, it) }
            runSync()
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
        // With "No password" there is a choice to see first: on a small screen the keyboard covers it.
        if (neutral == null) {
            first.requestFocus()
            dialog.window?.let { WindowCompat.getInsetsController(it, first).show(WindowInsetsCompat.Type.ime()) }
        }
        // Set here, not in the builder: a mistake must not close the dialog.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = first.text?.toString().orEmpty()
            when {
                value.isEmpty() -> toast(R.string.password_empty)
                repeat && value != second.text?.toString() -> toast(R.string.password_different)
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
        }, "NexBoardBackup").start()
    }

    private fun pick(open: () -> Unit) {
        runCatching(open).onFailure { toast(R.string.backup_no_picker) }
    }

    @StringRes
    private fun message(problem: BackupProblem): Int = when (problem) {
        BackupProblem.NEED_PASSWORD -> R.string.problem_password
        BackupProblem.NO_ACCESS -> R.string.problem_access
        BackupProblem.BAD_FILE -> R.string.problem_bad_file
        BackupProblem.OFFLINE -> R.string.problem_offline
        BackupProblem.NEED_GOOGLE -> R.string.problem_need_google
        BackupProblem.NOT_REGISTERED -> R.string.problem_not_registered
        BackupProblem.NO_GOOGLE -> R.string.problem_no_google
        BackupProblem.DRIVE_FULL -> R.string.problem_drive_full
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
    }
}
