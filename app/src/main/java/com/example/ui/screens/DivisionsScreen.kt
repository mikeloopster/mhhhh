package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppPath
import com.example.data.model.CallbackUrlRequest
import com.example.data.model.DarajaProfile
import com.example.data.describeBackendUrlProblem
import com.example.data.normalizeBackendUrl
import com.example.ui.viewmodel.CallbackRequestUiState
import com.example.ui.viewmodel.VendorVaultUiState

@Composable
fun DivisionsScreen(
    userEmail: String,
    userDisplayName: String,
    profile: DarajaProfile,
    onSaveProfile: (
        shortCode: String,
        testMsisdn: String,
        callbackUrl: String,
        vpnGroup: String,
        defaultRateKes: Double,
        backendUrl: String
    ) -> Unit,
    onSignOut: () -> Unit,
    onOpenMainSite: () -> Unit = {},
    appPath: AppPath = AppPath.DEVELOPER,
    isAdmin: Boolean = false,
    vendorPublicUrl: String = "",
    vendorVaultState: VendorVaultUiState = VendorVaultUiState(),
    onGenerateVendorBearerKey: () -> Unit = {},
    onRefreshVendorStatus: () -> Unit = {},
    onSaveVendorPublicUrl: (String) -> Unit = {},
    onRefreshVendorReadiness: (String) -> Unit = {},
    onTestVendorPublicUrl: (String) -> Unit = {},
    onSwitchPath: () -> Unit = {},
    onChangePin: (String, String, (Result<Unit>) -> Unit) -> Unit = { _, _, done -> done(Result.success(Unit)) },
    myCallbackRequests: List<CallbackUrlRequest> = emptyList(),
    adminCallbackRequests: List<CallbackUrlRequest> = emptyList(),
    callbackRequestState: CallbackRequestUiState = CallbackRequestUiState(),
    screenTimeLabel: String = "< 1m",
    transferCount: Int = 0,
    unreadNotificationsCount: Int = 0,
    onVerifyPin: (String, (Boolean) -> Unit) -> Unit = { _, done -> done(false) },
    onSubmitCallbackRequest: (shortCode: String, note: String) -> Unit = { _, _ -> },
    onApplyCallbackUrl: (String) -> Unit = {},
    onCopyText: (label: String, text: String, confirmation: String) -> Unit = { _, _, _ -> },
    onOpenNotifications: () -> Unit = {},
    onOpenAdminConsole: () -> Unit = {},
    onOpenHelpLegal: () -> Unit = {},
    onDeleteCallbackRequest: (String) -> Unit = {},
    onApproveCallbackRequest: (request: CallbackUrlRequest, callbackUrl: String, adminReplyNote: String) -> Unit = { _, _, _ -> },
    onRejectCallbackRequest: (request: CallbackUrlRequest, adminReplyNote: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val isVendorMode = appPath == AppPath.VENDOR
    var shortCode by remember(profile.shortCode) { mutableStateOf(profile.shortCode) }
    var testMsisdn by remember(profile.testMsisdn) { mutableStateOf(profile.testMsisdn) }
    var callbackUrl by remember(profile.callbackUrl) { mutableStateOf(profile.callbackUrl) }
    var vpnGroup by remember(profile.vpnGroup) { mutableStateOf(profile.vpnGroup) }
    var defaultRate by remember(profile.defaultRateKes) { mutableStateOf(profile.defaultRateKes.toString()) }
    var backendUrl by remember(profile.backendUrl) { mutableStateOf(profile.backendUrl) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var callbackRequestExpanded by remember { mutableStateOf(false) }

    val isSavedLive = normalizeBackendUrl(profile.backendUrl) != null
    val isBackendUrlInvalid = backendUrl.isNotBlank() && normalizeBackendUrl(backendUrl) == null
    val isVendorLinked = normalizeBackendUrl(vendorPublicUrl) != null

    LaunchedEffect(profile) {
        shortCode = profile.shortCode
        testMsisdn = profile.testMsisdn
        callbackUrl = profile.callbackUrl
        vpnGroup = profile.vpnGroup
        defaultRate = profile.defaultRateKes.toString()
        backendUrl = profile.backendUrl
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            onDismiss = { showChangePinDialog = false },
            onSubmit = onChangePin
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Signed-in Account Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = userDisplayName.ifBlank { "XMARKETS Member" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = userEmail.ifBlank { "Google Account Connected" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Surface(
                                    color = if (isVendorMode) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.testTag("active_path_badge")
                                ) {
                                    Text(
                                        text = stringResource(
                                            id = if (isVendorMode) {
                                                R.string.security_path_vendor_badge
                                            } else {
                                                R.string.security_path_developer_badge
                                            }
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isVendorMode) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(id = R.string.cd_sign_out),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(id = R.string.sign_out_cta))
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = onOpenMainSite,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("divisions_go_to_main_site_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(id = R.string.go_to_main_site_cta),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = stringResource(id = R.string.cd_open_main_site),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenNotifications,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("divisions_open_notifications_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Notifications,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (unreadNotificationsCount > 0) {
                                "Inbox ($unreadNotificationsCount)"
                            } else {
                                "Inbox"
                            },
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenHelpLegal,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .testTag("divisions_open_help_legal_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "FAQs & Contact", maxLines = 1)
                    }
                }
            }

            if (isAdmin) {
                item {
                    Button(
                        onClick = onOpenAdminConsole,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("divisions_open_admin_console_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(id = R.string.admin_console_entry_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (isVendorMode) {
                item {
                    VendorConnectionCard(
                        isLinked = isVendorLinked,
                        vaultState = vendorVaultState,
                        onGenerateBearerKey = onGenerateVendorBearerKey,
                        onRefreshStatus = onRefreshVendorStatus
                    )
                }
                item {
                    CallbackUrlRequestCard(
                        defaultShortCode = shortCode,
                        screenTimeLabel = screenTimeLabel,
                        transferCount = transferCount,
                        myRequests = myCallbackRequests,
                        uiState = callbackRequestState,
                        expanded = callbackRequestExpanded,
                        onToggleExpanded = { callbackRequestExpanded = !callbackRequestExpanded },
                        onVerifyPin = onVerifyPin,
                        onSubmitRequest = onSubmitCallbackRequest,
                        onApplyCallbackUrl = { url ->
                            callbackUrl = url
                            onApplyCallbackUrl(url)
                        },
                        onCopyText = onCopyText,
                        onOpenNotifications = onOpenNotifications,
                        onDeleteRequest = onDeleteCallbackRequest
                    )
                }
            }

            if (isAdmin) {
                item {
                    AdminVendorVaultCard(
                        savedPublicUrl = vendorPublicUrl,
                        vaultState = vendorVaultState,
                        onSavePublicUrl = onSaveVendorPublicUrl,
                        onRefreshReadiness = onRefreshVendorReadiness,
                        onTestPublicUrl = onTestVendorPublicUrl
                    )
                }
                item {
                    AdminCallbackRequestsCard(
                        requests = adminCallbackRequests,
                        uiState = callbackRequestState,
                        onApprove = onApproveCallbackRequest,
                        onReject = onRejectCallbackRequest
                    )
                }
            }

            // Security & Setup Mode Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(id = R.string.security_card_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        OutlinedButton(
                            onClick = { showChangePinDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("change_pin_button")
                        ) {
                            Icon(imageVector = Icons.Filled.Pin, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(id = R.string.change_pin_cta))
                        }
                        OutlinedButton(
                            onClick = onSwitchPath,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("switch_path_button")
                        ) {
                            Icon(imageVector = Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(id = R.string.switch_path_cta))
                        }
                    }
                }
            }

            item {
                FeeRatesGuideCard()
            }

            if (!isVendorMode) {
                // Developer Path: Daraja & Live Backend Defaults (Firestore Synced, non-secret)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(id = R.string.backend_settings_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = if (isSavedLive) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = RoundedCornerShape(50.dp),
                                    modifier = Modifier.testTag("backend_status_badge")
                                ) {
                                    Text(
                                        text = stringResource(
                                            id = if (isSavedLive) {
                                                R.string.backend_status_live
                                            } else {
                                                R.string.backend_status_sandbox
                                            }
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isSavedLive) {
                                            MaterialTheme.colorScheme.onSecondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Text(
                                text = stringResource(id = R.string.backend_settings_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = shortCode,
                                    onValueChange = { shortCode = it },
                                    label = { Text("Business ShortCode") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = testMsisdn,
                                    onValueChange = { testMsisdn = it },
                                    label = { Text("Test MSISDN") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.2f)
                                )
                            }
                            OutlinedTextField(
                                value = com.example.data.DEFAULT_CALLBACK_URL,
                                onValueChange = {},
                                readOnly = true,
                                enabled = false,
                                label = { Text("Callback URL (Locked)") },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Filled.Lock, contentDescription = null)
                                },
                                supportingText = {
                                    Text("Permanently locked to XMARKETS official endpoint.")
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("locked_callback_url_input")
                            )
                            TextButton(
                                onClick = { callbackRequestExpanded = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("inline_request_callback_url_button")
                            ) {
                                Text(
                                    text = stringResource(id = R.string.callback_req_inline_cta),
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = vpnGroup,
                                    onValueChange = { vpnGroup = it },
                                    label = { Text("IoT VPN Group") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.2f)
                                )
                                OutlinedTextField(
                                    value = defaultRate,
                                    onValueChange = { defaultRate = it },
                                    label = { Text("Ref KES Rate") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                            OutlinedTextField(
                                value = com.example.data.DEFAULT_BACKEND_BASE_URL,
                                onValueChange = {},
                                readOnly = true,
                                enabled = false,
                                label = { Text(stringResource(id = R.string.backend_url_label)) },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Filled.Lock, contentDescription = null)
                                },
                                supportingText = {
                                    Text("Locked to official XMARKETS HTTPS server — cannot be changed.")
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("backend_url_input")
                            )
                            Button(
                                onClick = {
                                    onSaveProfile(
                                        shortCode,
                                        testMsisdn,
                                        com.example.data.DEFAULT_CALLBACK_URL,
                                        vpnGroup,
                                        defaultRate.toDoubleOrNull() ?: 129.50,
                                        com.example.data.DEFAULT_BACKEND_BASE_URL
                                    )
                                },
                                enabled = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("save_profile_button")
                            ) {
                                Icon(imageVector = Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(id = R.string.save_profile_cta), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                item {
                    CallbackUrlRequestCard(
                        defaultShortCode = shortCode,
                        screenTimeLabel = screenTimeLabel,
                        transferCount = transferCount,
                        myRequests = myCallbackRequests,
                        uiState = callbackRequestState,
                        expanded = callbackRequestExpanded,
                        onToggleExpanded = { callbackRequestExpanded = !callbackRequestExpanded },
                        onVerifyPin = onVerifyPin,
                        onSubmitRequest = onSubmitCallbackRequest,
                        onApplyCallbackUrl = { url ->
                            callbackUrl = url
                            onApplyCallbackUrl(url)
                        },
                        onCopyText = onCopyText,
                        onOpenNotifications = onOpenNotifications,
                        onDeleteRequest = onDeleteCallbackRequest
                    )
                }

                // XMARKETS Three Divisions Overview (Developer Path)
                item {
                    Text(
                        text = "XMARKETS Divisions · Molo (20106)",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                item {
                    DivisionCard(
                        badge = "DIVISION 01 · ECOX",
                        title = "IT & Software Engineering",
                        icon = Icons.Filled.Code,
                        highlights = listOf(
                            "Responsive web apps & full-stack portals",
                            "Android utility apps & Linux container tools",
                            "Custom symbol-based languages & local AI assistants"
                        )
                    )
                }

                item {
                    DivisionCard(
                        badge = "DIVISION 02 · ATHERAX",
                        title = "Trading, Fintech & Markets",
                        icon = Icons.AutoMirrored.Filled.ShowChart,
                        highlights = listOf(
                            "Forex, synthetic indices, CFDs & accumulators",
                            "Candlestick price-action analysis desk",
                            "Atherax Pay M-Pesa & USD/KES flows (tiered fees)"
                        )
                    )
                }

                item {
                    DivisionCard(
                        badge = "DIVISION 03 · MAJOR PRODUCTIONS",
                        title = "Flagship Product Builds",
                        icon = Icons.Filled.AutoAwesome,
                        highlights = listOf(
                            "Atherax Pay — USD/KES & Safaricom M-Pesa gateway",
                            "WattsonAI — local assistant & research tooling",
                            "Vitmote & Indull — Android utilities & compilers"
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun DivisionCard(
    badge: String,
    title: String,
    icon: ImageVector,
    highlights: List<String>
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            highlights.forEach { bullet ->
                Text(
                    text = "•  $bullet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
