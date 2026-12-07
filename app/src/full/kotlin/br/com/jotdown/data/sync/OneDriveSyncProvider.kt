package br.com.jotdown.data.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OneDrive via Microsoft identity platform (AppAuth, auth code + PKCE) and Graph REST.
 * App registration: tenant walterfr.onmicrosoft.com, multitenant + personal accounts,
 * redirect `<applicationId>://auth`.
 *
 * Step 1 of the rollout: sign-in/out only. Backup and library land in later steps.
 */
class OneDriveSyncProvider : SyncProvider {

    private val notYet = UnsupportedOperationException("OneDrive: not available yet")

    // ── Auth ───────────────────────────────────────────────────────────────────

    override fun getSignInIntent(context: Context): Intent {
        val request = AuthorizationRequest.Builder(
            SERVICE_CONFIG, CLIENT_ID, ResponseTypeValues.CODE, Uri.parse("${context.packageName}://auth")
        )
            .setScope(SCOPES)
            .setPrompt("select_account")
            .build()
        val service = AuthorizationService(context)
        return try {
            service.getAuthorizationRequestIntent(request)
        } finally {
            service.dispose()
        }
    }

    override suspend fun handleSignInResult(context: Context, intent: Intent?): Result<Unit> = runCatching {
        if (intent == null) throw IllegalStateException("cancelled")
        AuthorizationException.fromIntent(intent)?.let { throw it }
        val response = AuthorizationResponse.fromIntent(intent) ?: throw IllegalStateException("cancelled")
        val state = AuthState(response, null)

        val service = AuthorizationService(context)
        try {
            suspendCancellableCoroutine { cont ->
                service.performTokenRequest(response.createTokenExchangeRequest()) { tokenResponse, ex ->
                    state.update(tokenResponse, ex)
                    if (tokenResponse != null) cont.resume(Unit)
                    else cont.resumeWithException(ex ?: IllegalStateException("token request failed"))
                }
            }
        } finally {
            service.dispose()
        }

        val email = withContext(Dispatchers.IO) { fetchEmail(state.accessToken!!) }
        prefs(context).edit()
            .putString(KEY_STATE, state.jsonSerializeString())
            .putString(KEY_EMAIL, email)
            .apply()
    }

    override fun getSignedInAccountEmail(context: Context): String? = prefs(context).getString(KEY_EMAIL, null)

    override fun signOut(context: Context) {
        prefs(context).edit().clear().apply()
    }

    private fun fetchEmail(accessToken: String): String {
        val request = Request.Builder()
            .url("https://graph.microsoft.com/v1.0/me?\$select=mail,userPrincipalName")
            .header("Authorization", "Bearer $accessToken")
            .build()
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Graph /me HTTP ${resp.code()}")
            val json = JSONObject(resp.body()!!.string())
            // Personal accounts often have no `mail`; the UPN is their address.
            return if (!json.isNull("mail")) json.getString("mail") else json.optString("userPrincipalName")
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ── Not yet implemented (later rollout steps) ─────────────────────────────

    override suspend fun backupNow(context: Context): Result<Unit> = Result.failure(notYet)
    override suspend fun restoreNow(context: Context): Result<Unit> = Result.failure(notYet)
    override fun hasDriveReadAccess(context: Context): Boolean = getSignedInAccountEmail(context) != null
    override fun getDriveLibraryIntent(context: Context): Intent? = null
    override suspend fun findDriveFolderByName(context: Context, name: String): Result<CloudFileInfo?> = Result.failure(notYet)
    override suspend fun listCloudDocuments(context: Context, folderId: String): Result<List<CloudFileInfo>> = Result.failure(notYet)
    override suspend fun downloadDriveFile(context: Context, fileId: String, destFile: File, onProgress: (Int) -> Unit): Result<Unit> = Result.failure(notYet)
    override suspend fun listDriveFolders(context: Context, parentId: String): Result<List<CloudFileInfo>> = Result.failure(notYet)

    private companion object {
        const val CLIENT_ID = "4f6ea029-9a5a-45fa-aa4d-789837e1177b"
        const val SCOPES = "openid profile offline_access User.Read Files.Read Files.ReadWrite.AppFolder"
        const val PREFS = "onedrive_auth"
        const val KEY_STATE = "auth_state"
        const val KEY_EMAIL = "email"

        val SERVICE_CONFIG = AuthorizationServiceConfiguration(
            Uri.parse("https://login.microsoftonline.com/common/oauth2/v2.0/authorize"),
            Uri.parse("https://login.microsoftonline.com/common/oauth2/v2.0/token")
        )
        val http = OkHttpClient()
    }
}
