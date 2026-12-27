package com.example

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.auth.AuthScreen
import com.example.auth.attemptAutoSignIn
import com.example.auth.checkPendingOAuthSignIn
import com.example.auth.createCredentialManagerSafely
import com.example.auth.findActivity
import com.example.auth.isAndroidTv
import com.example.firebase.configureAppCheck
import com.example.security.IntegrityProtectionNoticeScreen
import com.example.security.IntegrityReport
import com.example.security.RuntimeIntegrityLockScreen
import com.example.security.SecurityGuard
import com.example.ui.XmarketsApp
import com.example.ui.components.StartupSplashOverlay
import com.example.ui.theme.XmarketsTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Block screenshots, screen recording, and recents previews on release builds.
        if (!BuildConfig.DEBUG) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels.
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        setContent {
            XmarketsTheme {
                AppContent()
            }
        }
    }
}

@Composable
private fun AppContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialManager = remember(context) {
        if (isAndroidTv(context)) null else createCredentialManagerSafely(context)
    }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var autoSignInAttempted by rememberSaveable { mutableStateOf(false) }

    var noticeAccepted by remember {
        mutableStateOf(SecurityGuard.hasAcceptedIntegrityNotice(context))
    }
    var persistedFromExit by remember {
        mutableStateOf(SecurityGuard.isExitLockActive(context))
    }
    var integrityReport by remember {
        mutableStateOf<IntegrityReport?>(
            if (SecurityGuard.isExitLockActive(context)) {
                IntegrityReport(
                    isBlocked = true,
                    criticalFindings = SecurityGuard.getLastLockReasons(context),
                    warnings = emptyList(),
                    checkedAtMillis = System.currentTimeMillis()
                )
            } else {
                null
            }
        )
    }
    var isScanningIntegrity by remember { mutableStateOf(false) }
    var unresolvedExternalNotice by remember { mutableStateOf(false) }

    // Continuous background security scan while the app stays open (RESUMED).
    // Pauses automatically when the user backgrounds or closes the app.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                if (!isScanningIntegrity) {
                    val report = SecurityGuard.runIntegrityScan(context.applicationContext)
                    integrityReport = report
                    if (report.isBlocked) {
                        SecurityGuard.setExitLockActive(
                            context.applicationContext,
                            locked = true,
                            reasons = report.criticalFindings
                        )
                    } else {
                        if (persistedFromExit) {
                            SecurityGuard.setExitLockActive(context.applicationContext, locked = false)
                            persistedFromExit = false
                        }
                        unresolvedExternalNotice = false
                    }
                }
                delay(SecurityGuard.CONTINUOUS_SCAN_INTERVAL_MS)
            }
        }
    }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(showSplash, noticeAccepted, integrityReport?.isBlocked) {
        val blocked = integrityReport?.isBlocked == true
        if (!blocked && !showSplash && noticeAccepted && !autoSignInAttempted && currentUser == null) {
            autoSignInAttempted = true
            // First finish any pending browser OAuth sign-in after activity recreation (Android 11 TV).
            checkPendingOAuthSignIn(
                scope = this,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
            delay(250)
            if (Firebase.auth.currentUser == null) {
                attemptAutoSignIn(
                    context = context,
                    credentialManager = credentialManager,
                    onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                    onUnauthenticated = {},
                    scope = this
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val report = integrityReport
        val isBlocked = report?.isBlocked == true
        when {
            isBlocked && report != null -> {
                RuntimeIntegrityLockScreen(
                    report = report,
                    isScanning = isScanningIntegrity,
                    persistedFromExit = persistedFromExit,
                    unresolvedExternalNotice = unresolvedExternalNotice,
                    onOptionACloseThreats = {
                        if (!isScanningIntegrity) {
                            isScanningIntegrity = true
                            scope.launch {
                                val result = SecurityGuard.attemptCloseThreatsAndRescan(
                                    context.applicationContext
                                )
                                integrityReport = result.report
                                if (!result.report.isBlocked) {
                                    persistedFromExit = false
                                    unresolvedExternalNotice = false
                                } else {
                                    unresolvedExternalNotice = result.unresolvedExternalThreats
                                }
                                isScanningIntegrity = false
                            }
                        }
                    },
                    onOptionBExitLocked = {
                        SecurityGuard.setExitLockActive(
                            context.applicationContext,
                            locked = true,
                            reasons = report.criticalFindings
                        )
                        persistedFromExit = true
                        context.findActivity()?.finishAffinity()
                    },
                    onOpenSettings = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                )
            }
            !noticeAccepted && !showSplash -> {
                IntegrityProtectionNoticeScreen(
                    isScanning = isScanningIntegrity,
                    onAcceptAndScan = {
                        scope.launch {
                            isScanningIntegrity = true
                            val fresh = SecurityGuard.runIntegrityScan(context.applicationContext)
                            integrityReport = fresh
                            if (!fresh.isBlocked) {
                                SecurityGuard.markIntegrityNoticeAccepted(context.applicationContext)
                                noticeAccepted = true
                            }
                            isScanningIntegrity = false
                        }
                    }
                )
            }
            else -> {
                val user = currentUser
                if (user == null) {
                    AuthScreen(
                        onAuthSuccess = { currentUser = Firebase.auth.currentUser }
                    )
                } else {
                    key(user.uid) {
                        XmarketsApp(
                            currentUserId = user.uid,
                            userEmail = user.email.orEmpty(),
                            userDisplayName = user.displayName.orEmpty(),
                            isEmailVerified = user.isEmailVerified
                        )
                    }
                }
            }
        }

        StartupSplashOverlay(
            visible = showSplash && !isBlocked,
            onFinished = { showSplash = false }
        )
    }
}
