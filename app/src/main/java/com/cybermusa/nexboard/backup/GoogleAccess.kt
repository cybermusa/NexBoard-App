package com.cybermusa.nexboard.backup

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The permission for [DriveFolder], given by the user in Google's own window ("Connect Google
 * Drive"). Google knows NexBoard by its package name and signing key, registered once in the Google
 * Cloud project of whoever publishes the app; a copy signed with another key needs its own project.
 *
 * Never call revokeAccess here: it would cut off the user's other phones and delete the folder.
 */
object GoogleAccess {

    fun client(context: Context): AuthorizationClient = Identity.getAuthorizationClient(context)

    /** For the window: lets the user pick the account. */
    fun choose(): AuthorizationRequest = request().setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT).build()

    /** An access token for [email] without any window. Blocks. [refused]: a token Google did not take. */
    fun token(context: Context, email: String, refused: String?): String = try {
        val client = client(context)
        if (refused != null) {
            Tasks.await(client.clearToken(ClearTokenRequest.builder().setToken(refused).build()), WAIT_S, TimeUnit.SECONDS)
        }
        val request = request().setAccount(Account(email, "com.google")).build()
        val result = Tasks.await(client.authorize(request), WAIT_S, TimeUnit.SECONDS)
        result.accessToken.takeUnless { result.hasResolution() } ?: throw BackupException(BackupProblem.NEED_GOOGLE)
    } catch (e: ExecutionException) {
        throw BackupException(problem(e.cause) ?: BackupProblem.NEED_GOOGLE, e)
    } catch (e: TimeoutException) {
        throw BackupException(BackupProblem.OFFLINE, e)
    }

    /** What went wrong at Google's side; null when the user closed the window. */
    fun problem(error: Throwable?): BackupProblem? {
        val code = (error as? ApiException)?.statusCode
        Log.w("NexBoardSync", "google: code $code ${error?.message}")
        return when (code) {
            CommonStatusCodes.CANCELED -> null
            CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> BackupProblem.OFFLINE
            CommonStatusCodes.DEVELOPER_ERROR -> BackupProblem.NOT_REGISTERED
            CommonStatusCodes.SIGN_IN_REQUIRED, CommonStatusCodes.INVALID_ACCOUNT, CommonStatusCodes.RESOLUTION_REQUIRED -> BackupProblem.NEED_GOOGLE
            CommonStatusCodes.API_NOT_CONNECTED, CommonStatusCodes.SERVICE_DISABLED, CommonStatusCodes.SERVICE_VERSION_UPDATE_REQUIRED -> BackupProblem.NO_GOOGLE
            else -> BackupProblem.FAILED
        }
    }

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DriveFolder.SCOPE)))

    private const val WAIT_S = 30L
}
