package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val DIAGNOSTIC_TIMEOUT_MS = 8_000L

@Volatile
private var appCheckStatus: String = "uninitialized"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        if (BuildConfig.DEBUG) {
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                // Synchronous commit() ensures the debug token is persisted before provider init.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                appCheckStatus = "debug (intent token)"
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else if (!prefs.getString(DEBUG_SECRET_KEY, null).isNullOrEmpty()) {
                appCheckStatus = "debug (stored local token)"
                Log.w(TAG, "No debug token in Intent extra; reusing stored debug secret.")
            } else {
                appCheckStatus = "debug (unregistered local token)"
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            val siteKey = if (resId != 0) {
                context.getString(resId)
            } else {
                runCatching { context.getString(R.string.recaptcha_site_key) }.getOrDefault("")
            }.trim()
            if (siteKey.isNotEmpty()) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                appCheckStatus = "release (reCAPTCHA)"
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
            } else {
                appCheckStatus = "release (missing site key)"
                Log.e(TAG, "recaptcha_site_key resource string is missing or blank.")
            }
        }
    } catch (e: Exception) {
        appCheckStatus = "init error: ${e.localizedMessage ?: e::class.java.simpleName}"
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

suspend fun formatAppCheckError(originalMessage: String): String {
    if (!originalMessage.contains("app check", ignoreCase = true)) {
        return originalMessage
    }
    val detail = try {
        val tokenResult = withTimeoutOrNull(DIAGNOSTIC_TIMEOUT_MS) {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await()
        }
        when {
            tokenResult == null -> "token check timed out"
            tokenResult.token.isBlank() -> "provider returned an empty token"
            else -> "token obtained locally, rejected by Firebase"
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "App Check token fetch failed ($appCheckStatus)", e)
        buildString {
            append(e.localizedMessage ?: e::class.java.simpleName)
            val causeMsg = e.cause?.localizedMessage
            if (!causeMsg.isNullOrBlank() && causeMsg !in this) {
                append(" (").append(causeMsg).append(")")
            }
        }
    }
    return "$originalMessage\n\nDetails: $appCheckStatus — $detail"
}
