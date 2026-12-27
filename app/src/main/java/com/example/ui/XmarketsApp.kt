package com.example.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.Api
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.auth.createCredentialManagerSafely
import com.example.auth.isAndroidTv
import com.example.auth.signOut
import com.example.data.DEFAULT_BACKEND_BASE_URL
import com.example.data.DEFAULT_CALLBACK_URL
import com.example.data.GeminiSearchRepository
import com.example.data.MpesaBackendClient
import com.example.data.SafaricomApiClient
import com.example.data.XmarketsRepository
import com.example.data.XmarketsSuiteRepository
import com.example.data.model.AppPath
import com.example.data.normalizeBackendUrl
import com.example.security.DeveloperKeyVault
import com.example.security.ScreenTimeTracker
import com.example.security.isVerifiedAdmin
import com.example.ui.components.XmarketsBrandMark
import com.example.ui.screens.AdminConsoleScreen
import com.example.ui.screens.AiDeskScreen
import com.example.ui.screens.BillSplitAndRemindersScreen
import com.example.ui.screens.CaptchaChallengeScreen
import com.example.ui.screens.CreatePinScreen
import com.example.ui.screens.DarajaScreen
import com.example.ui.screens.DevOptionsBlockedScreen
import com.example.ui.screens.DivisionsScreen
import com.example.ui.screens.EnterPinScreen
import com.example.ui.screens.HelpLegalScreen
import com.example.ui.screens.NotificationsInboxScreen
import com.example.ui.screens.PathPickerScreen
import com.example.ui.screens.PayScreen
import com.example.ui.screens.SecurityGateScaffold
import com.example.ui.screens.SecurityHeroIcon
import com.example.ui.screens.SecurityLockScreen
import com.example.ui.viewmodel.AdminConsoleViewModel
import com.example.ui.viewmodel.CallbackRequestViewModel
import com.example.ui.viewmodel.SecurityGateState
import com.example.ui.viewmodel.SecurityViewModel
import com.example.ui.viewmodel.SuiteViewModel
import com.example.ui.viewmodel.TransferViewModel
import com.example.ui.viewmodel.VendorVaultViewModel
import com.example.ui.viewmodel.XmarketsViewModel
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

const val ROUTE_PAY = "pay"
const val ROUTE_DARAJA = "daraja"
const val ROUTE_INSIGHTS = "insights"
const val ROUTE_DIVISIONS = "divisions"
const val ROUTE_NOTIFICATIONS = "notifications"
const val ROUTE_ADMIN_CONSOLE = "admin_console"
const val ROUTE_HELP_LEGAL = "help_legal"
const val ROUTE_TOOLS_SPLIT = "tools_split"
const val ROUTE_TOOLS_REMINDERS = "tools_reminders"
private const val MAIN_SITE_URL = "https://www.x-markets.co.ke"

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val XMARKETS_DESTINATIONS = listOf(
    NavDestinationItem(
        route = ROUTE_PAY,
        labelRes = R.string.nav_pay,
        selectedIcon = Icons.Filled.CurrencyExchange,
        unselectedIcon = Icons.Outlined.CurrencyExchange,
        testTag = "nav_tab_pay"
    ),
    NavDestinationItem(
        route = ROUTE_DARAJA,
        labelRes = R.string.nav_daraja,
        selectedIcon = Icons.Filled.Api,
        unselectedIcon = Icons.Outlined.Api,
        testTag = "nav_tab_daraja"
    ),
    NavDestinationItem(
        route = ROUTE_INSIGHTS,
        labelRes = R.string.nav_insights,
        selectedIcon = Icons.Filled.TravelExplore,
        unselectedIcon = Icons.Outlined.TravelExplore,
        testTag = "nav_tab_insights"
    ),
    NavDestinationItem(
        route = ROUTE_DIVISIONS,
        labelRes = R.string.nav_divisions,
        selectedIcon = Icons.Filled.Business,
        unselectedIcon = Icons.Outlined.Business,
        testTag = "nav_tab_divisions"
    )
)

private val VENDOR_DESTINATIONS = listOf(
    NavDestinationItem(
        route = ROUTE_PAY,
        labelRes = R.string.nav_vendor_send,
        selectedIcon = Icons.AutoMirrored.Filled.Send,
        unselectedIcon = Icons.AutoMirrored.Outlined.Send,
        testTag = "nav_tab_pay"
    ),
    NavDestinationItem(
        route = ROUTE_INSIGHTS,
        labelRes = R.string.nav_vendor_help,
        selectedIcon = Icons.Filled.TravelExplore,
        unselectedIcon = Icons.Outlined.TravelExplore,
        testTag = "nav_tab_insights"
    ),
    NavDestinationItem(
        route = ROUTE_DIVISIONS,
        labelRes = R.string.nav_vendor_account,
        selectedIcon = Icons.Filled.Person,
        unselectedIcon = Icons.Outlined.Person,
        testTag = "nav_tab_divisions"
    )
)

@Composable
fun XmarketsApp(
    currentUserId: String,
    userEmail: String,
    userDisplayName: String,
    isEmailVerified: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) {
        if (isAndroidTv(context)) null else createCredentialManagerSafely(context)
    }
    val isAdmin = remember(userEmail, isEmailVerified) {
        isVerifiedAdmin(userEmail, isEmailVerified)
    }
    val screenTimeTracker = remember(context) { ScreenTimeTracker(context.applicationContext) }
    val appRepository = remember(context) {
        val databaseId = context.getString(R.string.firestore_database_id)
        XmarketsRepository(FirebaseFirestore.getInstance(databaseId))
    }
    val currentAppPathRef = remember { arrayOf(AppPath.UNSET) }

    val viewModel: XmarketsViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                XmarketsViewModel(
                    repository = XmarketsRepository(db),
                    geminiRepository = GeminiSearchRepository(),
                    safaricomClient = SafaricomApiClient(),
                    currentUserId = currentUserId,
                    keyVault = DeveloperKeyVault(app.applicationContext)
                )
            }
        }
    )

    val transferViewModel: TransferViewModel = viewModel(
        key = "transfer_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                TransferViewModel(
                    repository = XmarketsRepository(db),
                    backendClient = MpesaBackendClient(),
                    currentUserId = currentUserId,
                    onTransferRecorded = { record ->
                        scope.launch {
                            appRepository.recordTransactionLedgerEntry(
                                accountEmail = userEmail,
                                accountName = userDisplayName,
                                appPath = currentAppPathRef[0],
                                entryType = "TRANSFER",
                                mode = record.mode.name,
                                fromPhone = record.fromPhone,
                                toPhone = record.toPhone,
                                grossAmountKes = record.grossAmountKes,
                                feeAmountKes = record.feeAmountKes,
                                netAmountKes = record.netAmountKes,
                                status = record.stage.wireName,
                                reference = record.mpesaReceiptNumber.ifBlank { record.checkoutRequestId }
                            )
                        }
                    }
                )
            }
        }
    )

    val securityViewModel: SecurityViewModel = viewModel(
        key = "security_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SecurityViewModel(
                    repository = XmarketsRepository(db),
                    keyVault = DeveloperKeyVault(app.applicationContext),
                    currentUserId = currentUserId,
                    appContext = app.applicationContext
                )
            }
        }
    )

    val vendorVaultViewModel: VendorVaultViewModel = viewModel(
        key = "vendor_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                VendorVaultViewModel(repository = XmarketsRepository(db))
            }
        }
    )

    val callbackRequestViewModel: CallbackRequestViewModel = viewModel(
        key = "callback_${currentUserId}_${isAdmin}",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                CallbackRequestViewModel(
                    repository = XmarketsRepository(db),
                    currentUserId = currentUserId,
                    isAdmin = isAdmin
                )
            }
        }
    )

    val adminConsoleViewModel: AdminConsoleViewModel = viewModel(
        key = "admin_console_${currentUserId}_${isAdmin}",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                AdminConsoleViewModel(
                    repository = XmarketsRepository(db),
                    isAdmin = isAdmin
                )
            }
        }
    )

    val suiteViewModel: SuiteViewModel = viewModel(
        key = "suite_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SuiteViewModel(
                    repository = XmarketsSuiteRepository(db),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val performSignOut: (Boolean) -> Unit = { wipeKeys ->
        if (wipeKeys) {
            viewModel.clearDarajaDetails()
            securityViewModel.wipeLocalCredentials()
        } else {
            viewModel.wipeInMemorySecrets()
        }
        securityViewModel.lockSession()
        signOut(credentialManager = credentialManager, scope = scope)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, securityViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    screenTimeTracker.onBackground()
                    securityViewModel.onAppBackgrounded()
                }
                Lifecycle.Event.ON_START -> {
                    screenTimeTracker.onForeground(currentUserId)
                    securityViewModel.onAppForegrounded()
                }
                Lifecycle.Event.ON_RESUME -> {
                    screenTimeTracker.onForeground(currentUserId)
                    securityViewModel.recheckEnvironment()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            screenTimeTracker.onBackground()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val gateState by securityViewModel.gateState.collectAsStateWithLifecycle()

    LaunchedEffect(gateState) {
        val unlocked = gateState as? SecurityGateState.Unlocked
        if (unlocked != null) {
            if (unlocked.appPath == AppPath.DEVELOPER) {
                viewModel.loadDeveloperCredentials()
            } else {
                viewModel.wipeInMemorySecrets()
            }
        } else {
            viewModel.wipeInMemorySecrets()
        }
    }

    when (val gate = gateState) {
        is SecurityGateState.Loading -> {
            SecurityGateScaffold {
                CircularProgressIndicator(modifier = Modifier.testTag("security_loading_indicator"))
            }
        }

        is SecurityGateState.LoadError -> {
            SecurityGateScaffold {
                SecurityHeroIcon(icon = Icons.Filled.ErrorOutline, tint = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(id = R.string.security_load_error_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = gate.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = securityViewModel::initialize,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("security_retry_button")
                ) {
                    Text(stringResource(id = R.string.retry_cta))
                }
                TextButton(
                    onClick = { performSignOut(false) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(stringResource(id = R.string.sign_out_cta))
                }
            }
        }

        is SecurityGateState.TamperLocked -> {
            SecurityLockScreen(
                title = stringResource(id = R.string.security_lock_tamper_title),
                reason = stringResource(id = R.string.security_lock_tamper_body),
                reasons = gate.reasons,
                onSignOutAndWipe = { performSignOut(true) },
                onSignOutOnly = { performSignOut(false) }
            )
        }

        is SecurityGateState.BruteForceLocked -> {
            SecurityLockScreen(
                title = stringResource(id = R.string.security_lock_brute_title),
                reason = gate.reason,
                unlockAtMillis = gate.unlockAtMillis,
                onCooldownElapsed = securityViewModel::onCooldownElapsed,
                onSignOutAndWipe = { performSignOut(true) },
                onSignOutOnly = { performSignOut(false) }
            )
        }

        is SecurityGateState.CaptchaRequired -> {
            CaptchaChallengeScreen(
                code = gate.code,
                attemptsLeft = gate.attemptsLeft,
                reason = gate.reason,
                error = gate.error,
                onRefresh = securityViewModel::refreshCaptcha,
                onSubmit = securityViewModel::submitCaptcha,
                onSignOut = { performSignOut(false) }
            )
        }

        is SecurityGateState.CreatePin -> {
            CreatePinScreen(
                isSaving = gate.isSaving,
                error = gate.error,
                onPinCreated = securityViewModel::submitCreatePin,
                onSignOut = { performSignOut(false) }
            )
        }

        is SecurityGateState.EnterPin -> {
            EnterPinScreen(
                userDisplayName = userDisplayName,
                attemptsLeft = gate.attemptsLeft,
                isVerifying = gate.isVerifying,
                error = gate.error,
                onPinSubmitted = securityViewModel::submitEnterPin,
                onSignOut = { performSignOut(false) }
            )
        }

        is SecurityGateState.ChoosePath -> {
            PathPickerScreen(
                isDevOptionsEnabled = gate.isDevOptionsEnabled,
                isSaving = gate.isSaving,
                error = gate.error,
                onSelectPath = securityViewModel::selectPath,
                onSignOut = { performSignOut(false) }
            )
        }

        is SecurityGateState.DevOptionsBlocked -> {
            DevOptionsBlockedScreen(
                onRecheck = securityViewModel::recheckEnvironment,
                onSwitchToDeveloper = { securityViewModel.selectPath(AppPath.DEVELOPER) },
                onSignOut = { performSignOut(false) }
            )
        }

        is SecurityGateState.Unlocked -> {
            currentAppPathRef[0] = gate.appPath
            XmarketsUnlockedShell(
                appPath = gate.appPath,
                isAdmin = isAdmin,
                currentUserId = currentUserId,
                userEmail = userEmail,
                userDisplayName = userDisplayName,
                appRepository = appRepository,
                screenTimeTracker = screenTimeTracker,
                viewModel = viewModel,
                transferViewModel = transferViewModel,
                securityViewModel = securityViewModel,
                vendorVaultViewModel = vendorVaultViewModel,
                callbackRequestViewModel = callbackRequestViewModel,
                adminConsoleViewModel = adminConsoleViewModel,
                suiteViewModel = suiteViewModel,
                onSignOut = { performSignOut(false) }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XmarketsUnlockedShell(
    appPath: AppPath,
    isAdmin: Boolean,
    currentUserId: String,
    userEmail: String,
    userDisplayName: String,
    appRepository: XmarketsRepository,
    screenTimeTracker: ScreenTimeTracker,
    viewModel: XmarketsViewModel,
    transferViewModel: TransferViewModel,
    securityViewModel: SecurityViewModel,
    vendorVaultViewModel: VendorVaultViewModel,
    callbackRequestViewModel: CallbackRequestViewModel,
    adminConsoleViewModel: AdminConsoleViewModel,
    suiteViewModel: SuiteViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowserError = stringResource(id = R.string.main_site_no_browser_error)
    val noLinkAppError = stringResource(id = R.string.contact_no_app_error)
    val vendorUnlinkedMessage = stringResource(id = R.string.vendor_unlinked_message)
    val isVendorMode = appPath == AppPath.VENDOR

    val openMainSite: () -> Unit = {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(MAIN_SITE_URL))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar(noBrowserError) }
        }
    }

    val openExternalUrl: (String) -> Unit = { url ->
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar(noLinkAppError) }
        }
    }

    val openSupportEmail: (String) -> Unit = { email ->
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
            putExtra(Intent.EXTRA_SUBJECT, "XMARKETS Support Inquiry")
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar(noLinkAppError) }
        }
    }

    val dialPhone: (String) -> Unit = { phone ->
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbarHostState.showSnackbar(noLinkAppError) }
        }
    }

    val copyToClipboard: (String, String, String) -> Unit = { label, text, confirmation ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar(confirmation) }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(transferViewModel) {
        transferViewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(vendorVaultViewModel) {
        vendorVaultViewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(callbackRequestViewModel) {
        callbackRequestViewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(suiteViewModel) {
        suiteViewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val conversionsState by viewModel.conversionsState.collectAsStateWithLifecycle()
    val apiRunsState by viewModel.apiRunsState.collectAsStateWithLifecycle()
    val marketNotesState by viewModel.marketNotesState.collectAsStateWithLifecycle()
    val profile by viewModel.profileState.collectAsStateWithLifecycle()
    val payState by viewModel.payState.collectAsStateWithLifecycle()
    val transferState by transferViewModel.uiState.collectAsStateWithLifecycle()
    val transferReceipts by transferViewModel.combinedReceipts.collectAsStateWithLifecycle()
    val darajaState by viewModel.darajaState.collectAsStateWithLifecycle()
    val aiPrompt by viewModel.aiPrompt.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val vendorPublicConfig by vendorVaultViewModel.publicConfig.collectAsStateWithLifecycle()
    val vendorVaultState by vendorVaultViewModel.uiState.collectAsStateWithLifecycle()
    val myCallbackRequests by callbackRequestViewModel.myRequests.collectAsStateWithLifecycle()
    val adminCallbackRequests by callbackRequestViewModel.allRequests.collectAsStateWithLifecycle()
    val callbackRequestState by callbackRequestViewModel.uiState.collectAsStateWithLifecycle()
    val notifications by callbackRequestViewModel.notifications.collectAsStateWithLifecycle()
    val unreadNotificationsCount by callbackRequestViewModel.unreadCount.collectAsStateWithLifecycle()
    val adminConsoleGate by adminConsoleViewModel.gateState.collectAsStateWithLifecycle()
    val adminConsoleData by adminConsoleViewModel.dataState.collectAsStateWithLifecycle()
    val favorites by suiteViewModel.favorites.collectAsStateWithLifecycle()
    val billSplits by suiteViewModel.billSplits.collectAsStateWithLifecycle()
    val reminders by suiteViewModel.reminders.collectAsStateWithLifecycle()
    val suiteSyncError by suiteViewModel.syncErrorMessage.collectAsStateWithLifecycle()

    LaunchedEffect(currentUserId, appPath, transferReceipts.size) {
        val totalVolume = transferReceipts.sumOf { it.grossAmountKes.toLong() }
            .coerceIn(0L, 1_000_000_000L)
            .toInt()
        appRepository.upsertMyAccountSummary(
            email = userEmail,
            displayName = userDisplayName,
            appPath = appPath,
            totalTransfers = transferReceipts.size,
            totalVolumeKes = totalVolume,
            screenTimeMinutes = screenTimeTracker.getTotalMinutes(currentUserId)
        )
    }

    val globalBackendUrl = DEFAULT_BACKEND_BASE_URL
    val globalCallbackUrl = DEFAULT_CALLBACK_URL
    val activeBackendUrl = DEFAULT_BACKEND_BASE_URL
    val effectiveProfile = remember(profile) {
        profile.copy(
            backendUrl = DEFAULT_BACKEND_BASE_URL,
            callbackUrl = DEFAULT_CALLBACK_URL
        )
    }

    LaunchedEffect(activeBackendUrl) {
        transferViewModel.loadLiveTransfers(activeBackendUrl)
    }

    LaunchedEffect(vendorPublicConfig.vendorBackendUrl, isVendorMode, isAdmin) {
        if (isVendorMode || isAdmin) {
            vendorVaultViewModel.refreshStatus(vendorPublicConfig.vendorBackendUrl)
        }
        if (isAdmin) {
            vendorVaultViewModel.refreshReadiness(vendorPublicConfig.vendorBackendUrl)
        }
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_PAY
    val destinations = if (isVendorMode) VENDOR_DESTINATIONS else XMARKETS_DESTINATIONS

    val navigateToTab: (String) -> Unit = { route ->
        if (!(isVendorMode && route == ROUTE_DARAJA)) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(isVendorMode, currentRoute) {
        if (isVendorMode && currentRoute == ROUTE_DARAJA) {
            navigateToTab(ROUTE_PAY)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing.exclude(WindowInsets.ime),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            XmarketsBrandMark(
                                size = 38.dp,
                                cornerRadius = 11.dp,
                                borderWidth = 1.5.dp,
                                animated = true,
                                showAmbientGlow = false,
                                modifier = Modifier.testTag("topbar_brand_logo")
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "XMARKETS",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(id = R.string.brand_domain),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { navController.navigate(ROUTE_NOTIFICATIONS) { launchSingleTop = true } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("topbar_notifications_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (unreadNotificationsCount > 0) {
                                        Badge {
                                            Text(
                                                text = if (unreadNotificationsCount > 9) "9+" else unreadNotificationsCount.toString()
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Notifications,
                                    contentDescription = stringResource(id = R.string.notif_cd_open),
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(id = dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(id = dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = ROUTE_PAY
                    ) {
                        composable(ROUTE_PAY) {
                            PayScreen(
                                payState = payState,
                                conversionsState = conversionsState,
                                transferState = transferState,
                                transferReceipts = transferReceipts,
                                onFromPhoneChanged = transferViewModel::updateFromPhone,
                                onToPhoneChanged = transferViewModel::updateToPhone,
                                onNoteChanged = transferViewModel::updateNote,
                                onTransferAmountChanged = transferViewModel::updateAmountInput,
                                onToggleSimulateCallback = transferViewModel::toggleSimulateCallback,
                                onSelectSimulateOutcome = transferViewModel::setSimulateOutcome,
                                onStartSimulatedTransfer = transferViewModel::startSimulatedTransfer,
                                onStartLiveTransfer = { transferViewModel.startLiveTransfer(activeBackendUrl) },
                                onOpenTransferInSandbox = { from, to, grossKes ->
                                    if (!isVendorMode && viewModel.prepareCustomStkPush(from, grossKes, "Transfer to $to")) {
                                        navigateToTab(ROUTE_DARAJA)
                                    }
                                },
                                onRefreshTransferStatus = { transferViewModel.refreshActiveTransferStatus(activeBackendUrl) },
                                onResetTransfer = transferViewModel::resetTransfer,
                                onRefreshTransferHistory = { transferViewModel.loadLiveTransfers(activeBackendUrl) },
                                onDeleteSimulatedTransfer = transferViewModel::deleteSimulatedTransfer,
                                onUsdChanged = viewModel::updateUsdInput,
                                onRateChanged = viewModel::updateRateInput,
                                onFetchLiveRate = viewModel::fetchLiveUsdKesRate,
                                onSaveConversion = viewModel::logCurrentConversion,
                                onDeleteConversion = viewModel::deleteConversion,
                                onSendToStkPush = { phone ->
                                    if (isVendorMode) {
                                        scope.launch { snackbarHostState.showSnackbar(vendorUnlinkedMessage) }
                                    } else if (viewModel.sendConversionToStkPush(phone)) {
                                        navigateToTab(ROUTE_DARAJA)
                                    }
                                },
                                isLiveBackendConfigured = normalizeBackendUrl(activeBackendUrl) != null,
                                onInitiateLiveStkPush = { phone ->
                                    if (securityViewModel.recordTransferAttempt()) {
                                        viewModel.initiateLiveStkPush(phone, activeBackendUrl)
                                    }
                                },
                                onRefreshLivePaymentStatus = {
                                    viewModel.refreshLivePaymentStatus(activeBackendUrl)
                                },
                                onDismissLivePayment = viewModel::dismissLivePaymentStatus,
                                onOpenMainSite = openMainSite,
                                isVendorMode = isVendorMode,
                                onCheckTransferAllowed = securityViewModel::recordTransferAttempt,
                                onVendorUnlinkedClicked = {
                                    scope.launch { snackbarHostState.showSnackbar(vendorUnlinkedMessage) }
                                },
                                favorites = favorites,
                                onSaveFavorite = suiteViewModel::saveFavorite,
                                onDeleteFavorite = suiteViewModel::deleteFavorite,
                                onOpenBillSplit = {
                                    navController.navigate(ROUTE_TOOLS_SPLIT) { launchSingleTop = true }
                                },
                                onOpenReminders = {
                                    navController.navigate(ROUTE_TOOLS_REMINDERS) { launchSingleTop = true }
                                },
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }
                        composable(ROUTE_DARAJA) {
                            if (!isVendorMode) {
                                DarajaScreen(
                                    state = darajaState,
                                    apiRunsState = apiRunsState,
                                    onCategorySelected = viewModel::selectCategory,
                                    onSearchChanged = viewModel::updateSearchQuery,
                                    onEndpointSelected = viewModel::selectEndpoint,
                                    onConsumerKeyChanged = viewModel::updateConsumerKey,
                                    onConsumerSecretChanged = viewModel::updateConsumerSecret,
                                    onPasskeyChanged = viewModel::updatePasskey,
                                    onBearerTokenChanged = viewModel::updateBearerToken,
                                    onIotApiKeyChanged = viewModel::updateIotApiKey,
                                    onIotMsisdnChanged = viewModel::updateIotMsisdn,
                                    onPayloadChanged = viewModel::updateEditablePayload,
                                    onGenerateToken = viewModel::generateOAuthToken,
                                    onApplyStkHelper = viewModel::applyStkPasswordToPayload,
                                    onExecuteEndpoint = viewModel::executeSelectedEndpoint,
                                    onSaveRun = viewModel::saveLastApiRun,
                                    onDeleteRun = viewModel::deleteApiRun,
                                    onClearDetails = viewModel::clearDarajaDetails,
                                    onEnvironmentSelected = viewModel::selectDarajaEnvironment
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                        composable(ROUTE_INSIGHTS) {
                            AiDeskScreen(
                                prompt = aiPrompt,
                                aiState = aiState,
                                marketNotesState = marketNotesState,
                                onPromptChanged = viewModel::updateAiPrompt,
                                onAskGrounded = viewModel::runGroundedSearchQuery,
                                onSaveBriefing = viewModel::saveCurrentMarketNote,
                                onDeleteBriefing = viewModel::deleteMarketNote
                            )
                        }
                        composable(ROUTE_DIVISIONS) {
                            DivisionsScreen(
                                userEmail = userEmail,
                                userDisplayName = userDisplayName,
                                profile = effectiveProfile,
                                onSaveProfile = viewModel::saveDarajaProfile,
                                onSignOut = onSignOut,
                                onOpenMainSite = openMainSite,
                                appPath = appPath,
                                isAdmin = isAdmin,
                                vendorPublicUrl = globalBackendUrl,
                                vendorVaultState = vendorVaultState,
                                onGenerateVendorBearerKey = {
                                    vendorVaultViewModel.generateBearerToken(globalBackendUrl)
                                },
                                onRefreshVendorStatus = {
                                    vendorVaultViewModel.refreshStatus(globalBackendUrl)
                                },
                                onSaveVendorPublicUrl = vendorVaultViewModel::savePublicBackendUrl,
                                onRefreshVendorReadiness = vendorVaultViewModel::refreshReadiness,
                                onTestVendorPublicUrl = vendorVaultViewModel::testConnection,
                                onSwitchPath = securityViewModel::openPathPicker,
                                onChangePin = { currentPin, newPin, onDone ->
                                    securityViewModel.changePin(currentPin, newPin) { res ->
                                        if (res.isSuccess) {
                                            scope.launch { snackbarHostState.showSnackbar("4-digit PIN updated.") }
                                        }
                                        onDone(res)
                                    }
                                },
                                myCallbackRequests = myCallbackRequests,
                                adminCallbackRequests = adminCallbackRequests,
                                callbackRequestState = callbackRequestState,
                                screenTimeLabel = screenTimeTracker.getFormattedDuration(currentUserId),
                                transferCount = transferReceipts.size,
                                unreadNotificationsCount = unreadNotificationsCount,
                                onVerifyPin = securityViewModel::verifyCurrentPin,
                                onSubmitCallbackRequest = { shortCode, note ->
                                    callbackRequestViewModel.submitRequest(
                                        requesterEmail = userEmail,
                                        requesterName = userDisplayName,
                                        shortCode = shortCode,
                                        note = note,
                                        appPath = appPath,
                                        screenTimeMinutes = screenTimeTracker.getTotalMinutes(currentUserId),
                                        transferReceipts = transferReceipts
                                    )
                                },
                                onApplyCallbackUrl = { url ->
                                    viewModel.saveDarajaProfile(
                                        shortCode = profile.shortCode,
                                        testMsisdn = profile.testMsisdn,
                                        callbackUrl = url,
                                        vpnGroup = profile.vpnGroup,
                                        defaultRateKes = profile.defaultRateKes,
                                        backendUrl = profile.backendUrl
                                    )
                                },
                                onCopyText = copyToClipboard,
                                onOpenNotifications = {
                                    navController.navigate(ROUTE_NOTIFICATIONS) { launchSingleTop = true }
                                },
                                onOpenAdminConsole = {
                                    if (isAdmin) {
                                        adminConsoleViewModel.prepareGate()
                                        navController.navigate(ROUTE_ADMIN_CONSOLE) { launchSingleTop = true }
                                    }
                                },
                                onOpenHelpLegal = {
                                    navController.navigate(ROUTE_HELP_LEGAL) { launchSingleTop = true }
                                },
                                onDeleteCallbackRequest = callbackRequestViewModel::deleteRequest,
                                onApproveCallbackRequest = callbackRequestViewModel::approveRequest,
                                onRejectCallbackRequest = callbackRequestViewModel::rejectRequest
                            )
                        }
                        composable(ROUTE_NOTIFICATIONS) {
                            NotificationsInboxScreen(
                                userEmail = userEmail,
                                notifications = notifications,
                                onBack = { navController.popBackStack() },
                                onMarkRead = callbackRequestViewModel::markNotificationRead,
                                onMarkAllRead = callbackRequestViewModel::markAllNotificationsRead,
                                onDeleteNotification = callbackRequestViewModel::deleteNotification,
                                onApplyCallbackUrl = { url ->
                                    viewModel.saveDarajaProfile(
                                        shortCode = profile.shortCode,
                                        testMsisdn = profile.testMsisdn,
                                        callbackUrl = url,
                                        vpnGroup = profile.vpnGroup,
                                        defaultRateKes = profile.defaultRateKes,
                                        backendUrl = profile.backendUrl
                                    )
                                },
                                onCopyText = copyToClipboard
                            )
                        }
                        composable(ROUTE_ADMIN_CONSOLE) {
                            if (isAdmin) {
                                LaunchedEffect(Unit) {
                                    adminConsoleViewModel.prepareGate()
                                }
                                AdminConsoleScreen(
                                    gateState = adminConsoleGate,
                                    dataState = adminConsoleData,
                                    publicConfig = vendorPublicConfig,
                                    isSavingGlobalUrl = vendorVaultState.isSavingPublicUrl,
                                    globalUrlError = vendorVaultState.adminError,
                                    onSaveGlobalDefaultCallbackUrl = vendorVaultViewModel::saveGlobalDefaultCallbackUrl,
                                    onSetupPassword = adminConsoleViewModel::setInitialPassword,
                                    onUnlock = adminConsoleViewModel::unlockWithPassword,
                                    onLock = adminConsoleViewModel::lock,
                                    onBack = {
                                        adminConsoleViewModel.lock()
                                        navController.popBackStack()
                                    }
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                        composable(ROUTE_HELP_LEGAL) {
                            HelpLegalScreen(
                                onBack = { navController.popBackStack() },
                                onOpenUrl = openExternalUrl,
                                onSendEmail = openSupportEmail,
                                onDialPhone = dialPhone,
                                onCopyText = copyToClipboard
                            )
                        }
                        composable(ROUTE_TOOLS_SPLIT) {
                            BillSplitAndRemindersScreen(
                                initialTab = 0,
                                billSplits = billSplits,
                                reminders = reminders,
                                onBack = { navController.popBackStack() },
                                onCreateSplit = suiteViewModel::createBillSplit,
                                onToggleParticipantPaid = suiteViewModel::toggleParticipantPaid,
                                onDeleteSplit = suiteViewModel::deleteBillSplit,
                                onCreateReminder = suiteViewModel::createReminder,
                                onToggleReminderActive = suiteViewModel::toggleReminderActive,
                                onMarkReminderPaid = suiteViewModel::markReminderPaidAndAdvance,
                                onDeleteReminder = suiteViewModel::deleteReminder,
                                onPrefillTransfer = { toPhone, amountKes, note ->
                                    transferViewModel.updateToPhone(toPhone)
                                    transferViewModel.updateAmountInput(amountKes.toString())
                                    transferViewModel.updateNote(note)
                                    navigateToTab(ROUTE_PAY)
                                    scope.launch { snackbarHostState.showSnackbar("Transfer pre-filled for $toPhone · KES $amountKes") }
                                },
                                syncErrorMessage = suiteSyncError
                            )
                        }
                        composable(ROUTE_TOOLS_REMINDERS) {
                            BillSplitAndRemindersScreen(
                                initialTab = 1,
                                billSplits = billSplits,
                                reminders = reminders,
                                onBack = { navController.popBackStack() },
                                onCreateSplit = suiteViewModel::createBillSplit,
                                onToggleParticipantPaid = suiteViewModel::toggleParticipantPaid,
                                onDeleteSplit = suiteViewModel::deleteBillSplit,
                                onCreateReminder = suiteViewModel::createReminder,
                                onToggleReminderActive = suiteViewModel::toggleReminderActive,
                                onMarkReminderPaid = suiteViewModel::markReminderPaidAndAdvance,
                                onDeleteReminder = suiteViewModel::deleteReminder,
                                onPrefillTransfer = { toPhone, amountKes, note ->
                                    transferViewModel.updateToPhone(toPhone)
                                    transferViewModel.updateAmountInput(amountKes.toString())
                                    transferViewModel.updateNote(note)
                                    navigateToTab(ROUTE_PAY)
                                    scope.launch { snackbarHostState.showSnackbar("Transfer pre-filled for $toPhone · KES $amountKes") }
                                },
                                syncErrorMessage = suiteSyncError
                            )
                        }
                    }
                }
            }
        }
    }
}
