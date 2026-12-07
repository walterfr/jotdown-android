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
import br.com.jotdown.util.BackupUtil
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OneDrive via Microsoft identity platform (AppAuth, auth code + PKCE) and Graph REST.
 * App registration: tenant walterfr.onmicrosoft.com, multitenant + personal accounts,
 * redirect `<applicationId>://auth`.
 *
 * Rollout: sign-in (step 1), backup/restore (step 2). Library lands in step 3.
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

    /** Valid access token, refreshing it if needed; the refreshed state is persisted. */
    private suspend fun accessToken(context: Context): String {
        val json = prefs(context).getString(KEY_STATE, null) ?: throw IllegalStateException("not signed in")
        val state = AuthState.jsonDeserialize(json)
        val service = AuthorizationService(context)
        try {
            val token = suspendCancellableCoroutine { cont ->
                state.performActionWithFreshTokens(service) { accessToken, _, ex ->
                    if (accessToken != null) cont.resume(accessToken)
                    else cont.resumeWithException(ex ?: IllegalStateException("token refresh failed"))
                }
            }
            prefs(context).edit().putString(KEY_STATE, state.jsonSerializeString()).apply()
            return token
        } finally {
            service.dispose()
        }
    }

    // ── Backup (app folder: OneDrive/Apps/<app name>/jotdown_backup.zip) ───────

    override suspend fun backupNow(context: Context): Result<Unit> = runCatching {
        val token = accessToken(context)
        val zip = BackupUtil.createZipBackupFile(context) ?: throw IllegalStateException("zip failed")
        try {
            withContext(Dispatchers.IO) { upload(token, zip) }
        } finally {
            zip.delete()
        }
    }

    /** Resumable upload session: works for any size, unlike the 4 MB simple PUT. */
    private fun upload(token: String, file: File) {
        val sessionBody = """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}"""
        val sessionReq = Request.Builder()
            .url("$APPROOT:/$BACKUP_NAME:/createUploadSession")
            .header("Authorization", "Bearer $token")
            .post(RequestBody.create(JSON, sessionBody))
            .build()
        val uploadUrl = http.newCall(sessionReq).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("createUploadSession HTTP ${resp.code()}")
            JSONObject(resp.body()!!.string()).getString("uploadUrl")
        }

        val total = file.length()
        val buf = ByteArray(CHUNK)
        RandomAccessFile(file, "r").use { raf ->
            var start = 0L
            while (start < total) {
                val n = minOf(CHUNK.toLong(), total - start).toInt()
                raf.readFully(buf, 0, n)
                // uploadUrl is pre-authenticated: no Authorization header.
                val chunkReq = Request.Builder()
                    .url(uploadUrl)
                    .header("Content-Range", "bytes $start-${start + n - 1}/$total")
                    .put(RequestBody.create(OCTET, buf, 0, n))
                    .build()
                http.newCall(chunkReq).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("upload HTTP ${resp.code()}")
                }
                start += n
            }
        }
    }

    override suspend fun restoreNow(context: Context): Result<Unit> = runCatching {
        val token = accessToken(context)
        val dest = File(context.cacheDir, "onedrive_restore.zip")
        try {
            withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("$APPROOT:/$BACKUP_NAME:/content")
                    .header("Authorization", "Bearer $token")
                    .build()
                // Graph answers 302 to a pre-authenticated URL; OkHttp follows it and
                // drops Authorization on the cross-host hop.
                http.newCall(req).execute().use { resp ->
                    if (resp.code() == 404) throw IllegalStateException("no backup found on OneDrive")
                    if (!resp.isSuccessful) throw IllegalStateException("download HTTP ${resp.code()}")
                    dest.outputStream().use { out -> resp.body()!!.byteStream().copyTo(out) }
                }
            }
            if (!BackupUtil.restoreFromZipFile(context, dest)) throw IllegalStateException("invalid backup archive")
        } finally {
            dest.delete()
        }
    }

    // ── Not yet implemented (later rollout steps) ─────────────────────────────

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
        const val APPROOT = "https://graph.microsoft.com/v1.0/me/drive/special/approot"
        const val BACKUP_NAME = "jotdown_backup.zip"
        const val CHUNK = 320 * 1024 * 32 // 10 MiB; Graph requires multiples of 320 KiB

        val JSON: MediaType = MediaType.parse("application/json")!!
        val OCTET: MediaType = MediaType.parse("application/octet-stream")!!
        val http = OkHttpClient()
    }
}
