package com.example.auth

import android.app.Activity
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val AUTH_TAG = "Auth"

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun createCredentialManagerSafely(context: Context): CredentialManager? {
    return runCatching { CredentialManager.create(context) }
        .onFailure { Log.w(AUTH_TAG, "CredentialManager unavailable on this device", it) }
        .getOrNull()
}

fun isAndroidTv(context: Context): Boolean {
    val pm = context.packageManager
    if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
    @Suppress("DEPRECATION")
    if (pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION)) return true
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}

private fun isCredentialProviderUnavailable(error: Throwable): Boolean {
    if (error is GetCredentialProviderConfigurationException ||
        error is GetCredentialUnsupportedException ||
        error is NoClassDefFoundError ||
        error is UnsatisfiedLinkError
    ) {
        return true
    }
    val msg = error.message.orEmpty().lowercase()
    return msg.contains("no provider") ||
        msg.contains("provider dependencies") ||
        msg.contains("no credentials provider") ||
        msg.contains("credential manager not supported") ||
        msg.contains("not supported on this device")
}

private fun buildGoogleOAuthProvider(): OAuthProvider {
    return OAuthProvider.newBuilder("google.com")
        .setScopes(listOf("email", "profile"))
        .addCustomParameter("prompt", "select_account")
        .build()
}

private fun isInstantOrProviderCancellation(error: GetCredentialCancellationException, elapsedMs: Long): Boolean {
    val msg = error.message.orEmpty().lowercase()
    return elapsedMs < 900L ||
        msg.contains("provider") ||
        msg.contains("reauth") ||
        msg.contains("developer") ||
        msg.contains("config") ||
        msg.contains("no credential") ||
        msg.contains("cannot find") ||
        msg.contains("28444") ||
        msg.contains("mismatch")
}

private fun formatAuthError(error: Throwable): String {
    if (error is ActivityNotFoundException) {
        return "No web browser found on this device. Install Chrome or update Google Play Services to sign in with Google."
    }
    val code = (error as? FirebaseAuthException)?.errorCode.orEmpty()
    val raw = error.message.orEmpty().lowercase()
    return when {
        code == "ERROR_NETWORK_REQUEST_FAILED" || raw.contains("network error") ->
            "Network error. Check your internet connection and try again."
        code == "ERROR_OPERATION_NOT_ALLOWED" ->
            "Browser Google Sign-In is disabled in Firebase Console. Enable the Google provider and update Google Play Services."
        code == "ERROR_WEB_STORAGE_UNSUPPORTED" ->
            "This browser does not support sign-in cookies. Try updating Chrome or using an Android phone."
        code == "ERROR_WEB_INTERNAL_ERROR" || raw.contains("no browser") ->
            "Browser sign-in couldn't open on this device. Install or update Chrome and Google Play Services."
        raw.contains("28444") || raw.contains("developer error") || raw.contains("sha") ->
            "Google Sign-In SHA-1 fingerprint is not registered for this build in Firebase Console. Tap \"Continue with Browser\" below or register the signing SHA-1."
        isCredentialProviderUnavailable(error) ->
            "Google Credential Manager is unavailable on this device. Tap \"Continue with Browser\" below or update Google Play Services."
        else -> error.localizedMessage ?: "Sign in failed. Please try again."
    }
}

/**
 * Checks whether Firebase Auth has a pending browser OAuth sign-in result after the
 * Activity was recreated (common on low-RAM Android 11 Smart TVs).
 */
fun checkPendingOAuthSignIn(
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit = {}
) {
    val pending = Firebase.auth.pendingAuthResult ?: return
    scope.launch {
        try {
            pending.await()
            if (Firebase.auth.currentUser != null) {
                onAuthSuccess()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(AUTH_TAG, "Pending OAuth sign-in did not complete", e)
            val msg = e.message.orEmpty().lowercase()
            if (!msg.contains("cancel")) {
                onAuthError(formatAuthError(e))
            }
        }
    }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager?,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    if (credentialManager == null || isAndroidTv(context)) {
        onUnauthenticated()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Silently stay on sign-in screen when auto sign-in isn't supported (e.g. Android 11 TV).
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager?,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    // On Android 11 Smart TVs (e.g. Vitron TV) or devices without Credential Manager providers,
    // skip CredentialManager directly to avoid "getCredentialAsync no provider dependencies found".
    if (credentialManager == null || isAndroidTv(context)) {
        scope.launch {
            launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
        }
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        // Even if default_web_client_id is missing, fall back cleanly to Firebase web OAuth.
        onGoogleBrowserSignInClicked(
            context = context,
            onAuthSuccess = onAuthSuccess,
            onAuthError = onAuthError,
            scope = scope,
            onAuthCancelled = onAuthCancelled
        )
        return
    }

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        val startedAtMs = System.currentTimeMillis()
        try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                Log.w(AUTH_TAG, "Unexpected credential type returned; falling back to browser OAuth")
                launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
            }
        } catch (e: GetCredentialCancellationException) {
            val elapsedMs = System.currentTimeMillis() - startedAtMs
            if (isInstantOrProviderCancellation(e, elapsedMs)) {
                Log.w(
                    AUTH_TAG,
                    "Credential Manager dismissed immediately (${elapsedMs}ms: ${e.message}); falling back to browser OAuth",
                    e
                )
                launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
            } else {
                Log.w(AUTH_TAG, "Google Sign-In flow cancelled by user (${elapsedMs}ms): ${e.message}", e)
                onAuthCancelled()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w(AUTH_TAG, "No Credential Manager account found; trying browser fallback", e)
            launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
        } catch (e: GetCredentialException) {
            Log.w(AUTH_TAG, "Credential Manager error (${e.javaClass.simpleName}); falling back to browser OAuth", e)
            launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
        } catch (e: Throwable) {
            if (isCredentialProviderUnavailable(e)) {
                Log.w(AUTH_TAG, "Credential Manager unavailable; falling back to Firebase OAuth", e)
                launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
            } else {
                Log.e(AUTH_TAG, "Google Sign-In failed", e)
                onAuthError(formatAuthError(e))
            }
        }
    }
}

/**
 * Browser-based Google Sign-In using Firebase Auth's built-in OAuthProvider.
 * Works on Android 11 Smart TVs (such as Vitron TV) and older devices where
 * Jetpack Credential Manager has no Play Services provider installed.
 */
fun onGoogleBrowserSignInClicked(
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch browser sign-in without an Activity context.")
        return
    }
    scope.launch {
        launchBrowserGoogleSignIn(activity, onAuthSuccess, onAuthError, onAuthCancelled)
    }
}

private suspend fun launchBrowserGoogleSignIn(
    activity: Activity,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit
) {
    try {
        val pending = Firebase.auth.pendingAuthResult
        if (pending != null) {
            pending.await()
            if (Firebase.auth.currentUser != null) {
                onAuthSuccess()
                return
            }
        }
        Firebase.auth
            .startActivityForSignInWithProvider(activity, buildGoogleOAuthProvider())
            .await()
        onAuthSuccess()
    } catch (e: CancellationException) {
        throw e
    } catch (e: FirebaseAuthException) {
        val msg = e.message.orEmpty().lowercase()
        if (e.errorCode == "ERROR_WEB_CONTEXT_CANCELED" || msg.contains("canceled by the user")) {
            onAuthCancelled()
        } else {
            Log.e(AUTH_TAG, "Browser Google OAuth failed (${e.errorCode})", e)
            onAuthError(formatAuthError(e))
        }
    } catch (e: Exception) {
        Log.e(AUTH_TAG, "Browser Google OAuth failed", e)
        onAuthError(formatAuthError(e))
    }
}

fun signOut(
    credentialManager: CredentialManager?,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager?.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Throwable) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
