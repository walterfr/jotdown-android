package br.com.jotdown.data.sync.onedrive

import android.content.Context
import android.content.Intent
import android.net.Uri
import br.com.jotdown.BuildConfig
import br.com.jotdown.util.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.NoClientAuthentication
import net.openid.appauth.ResponseTypeValues
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Microsoft account sign-in for OneDrive: OAuth 2.0 + PKCE through AppAuth
 * (public client, no secret). The serialized [AuthState] lives in [SecureStore].
 */
object OneDriveAuth {

    private const val AUTHORIZATION_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    private const val TOKEN_ENDPOINT = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    private const val REDIRECT_URI = "br.com.jotdown://oauth2redirect"
    private const val SCOPES = "Files.ReadWrite.AppFolder offline_access User.Read"

    private const val STATE_KEY = "onedrive_auth_state"
    private const val PREFS = "jotdown_onedrive"
    private const val KEY_ACCOUNT_LABEL = "account_label"

    // Serializes reads and writes of the persisted AuthState (refresh rotates the refresh token).
    private val stateLock = Mutex()

    private val serviceConfig by lazy {
        AuthorizationServiceConfiguration(Uri.parse(AUTHORIZATION_ENDPOINT), Uri.parse(TOKEN_ENDPOINT))
    }

    fun isConfigured(): Boolean = BuildConfig.ONEDRIVE_CLIENT_ID.isNotBlank()

    fun isSignedIn(context: Context): Boolean = readState(context)?.isAuthorized == true

    fun accountLabel(context: Context): String? =
        prefs(context).getString(KEY_ACCOUNT_LABEL, null)

    fun getSignInIntent(context: Context): Intent? {
        if (!isConfigured()) return null
        val request = AuthorizationRequest.Builder(
            serviceConfig,
            BuildConfig.ONEDRIVE_CLIENT_ID,
            ResponseTypeValues.CODE,
            Uri.parse(REDIRECT_URI)
        )
            .setScope(SCOPES)
            .setPrompt("select_account")
            .build()
        val service = AuthorizationService(context.applicationContext)
        return try {
            service.getAuthorizationRequestIntent(request)
        } catch (_: Exception) {
            null // e.g. no browser installed
        } finally {
            service.dispose()
        }
    }

    suspend fun handleSignInResult(context: Context, data: Intent?): Result<Unit> {
        val app = context.applicationContext
        if (data == null) return Result.failure(IOException("Sign-in cancelled"))
        val response = AuthorizationResponse.fromIntent(data)
        val error = AuthorizationException.fromIntent(data)
        if (response == null) return Result.failure(error ?: IOException("Sign-in cancelled"))

        val state = AuthState(response, null)
        val service = AuthorizationService(app)
        try {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Unit> { cont ->
                    service.performTokenRequest(
                        response.createTokenExchangeRequest(),
                        NoClientAuthentication.INSTANCE
                    ) { tokenResponse, ex ->
                        state.update(tokenResponse, ex)
                        if (tokenResponse != null) cont.resume(Unit)
                        else cont.resumeWithException(ex ?: IOException("Token exchange failed"))
                    }
                }
            }
            stateLock.withLock { writeState(app, state) }
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            service.dispose()
        }

        refreshAccountLabel(app)
        return Result.success(Unit)
    }

    /** A valid access token, refreshed through the refresh token when needed. */
    suspend fun freshAccessToken(context: Context): String = stateLock.withLock {
        val app = context.applicationContext
        val state = readState(app) ?: throw IOException("Not signed in to OneDrive")
        val service = AuthorizationService(app)
        try {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<String> { cont ->
                    state.performActionWithFreshTokens(service, NoClientAuthentication.INSTANCE) { accessToken, _, ex ->
                        if (accessToken != null) cont.resume(accessToken)
                        else cont.resumeWithException(ex ?: IOException("No OneDrive access token"))
                    }
                }
            }
        } finally {
            writeState(app, state)
            service.dispose()
        }
    }

    /** Forces the next [freshAccessToken] call to refresh (after a 401). */
    suspend fun markTokenStale(context: Context) = stateLock.withLock {
        val app = context.applicationContext
        val state = readState(app) ?: return@withLock
        state.setNeedsTokenRefresh(true)
        writeState(app, state)
    }

    /** Fetches and caches the account label; failures keep the previous value. */
    suspend fun refreshAccountLabel(context: Context): String? {
        val app = context.applicationContext
        val label = OneDriveBackend.graphClient(app).me().getOrNull() ?: return accountLabel(app)
        prefs(app).edit().putString(KEY_ACCOUNT_LABEL, label).apply()
        return label
    }

    fun signOut(context: Context) {
        val app = context.applicationContext
        SecureStore.putString(app, STATE_KEY, null)
        prefs(app).edit().clear().apply()
    }

    private fun readState(context: Context): AuthState? {
        val json = SecureStore.getString(context.applicationContext, STATE_KEY) ?: return null
        return runCatching { AuthState.jsonDeserialize(json) }.getOrNull()
    }

    private fun writeState(context: Context, state: AuthState) {
        SecureStore.putString(context.applicationContext, STATE_KEY, state.jsonSerializeString())
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
