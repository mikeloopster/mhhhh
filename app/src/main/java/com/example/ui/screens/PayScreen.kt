package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ConversionRecord
import com.example.data.model.QuickPayFavorite
import com.example.data.model.TransferMode
import com.example.data.model.TransferRecord
import com.example.data.model.UiState
import com.example.data.model.XmarketsQrCodec
import com.example.ui.components.GroundingAttributionBlock
import com.example.ui.viewmodel.PayCalculatorState
import com.example.ui.viewmodel.TransferUiState
import com.example.util.QrAndReceiptUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayScreen(
    payState: PayCalculatorState,
    conversionsState: UiState<List<ConversionRecord>>,
    transferState: TransferUiState,
    transferReceipts: List<TransferRecord>,
    onFromPhoneChanged: (String) -> Unit,
    onToPhoneChanged: (String) -> Unit,
    onNoteChanged: (String) -> Unit = {},
    onTransferAmountChanged: (String) -> Unit,
    onToggleSimulateCallback: (Boolean) -> Unit,
    onSelectSimulateOutcome: (Boolean) -> Unit,
    onStartSimulatedTransfer: () -> Unit,
    onStartLiveTransfer: () -> Unit,
    onOpenTransferInSandbox: (fromPhone: String, toPhone: String, grossKes: Int) -> Unit,
    onRefreshTransferStatus: () -> Unit,
    onResetTransfer: () -> Unit,
    onRefreshTransferHistory: () -> Unit,
    onDeleteSimulatedTransfer: (String) -> Unit,
    onUsdChanged: (String) -> Unit,
    onRateChanged: (String) -> Unit,
    onFetchLiveRate: () -> Unit,
    onSaveConversion: () -> Unit,
    onDeleteConversion: (String) -> Unit,
    onSendToStkPush: (String) -> Unit,
    isLiveBackendConfigured: Boolean = false,
    onInitiateLiveStkPush: (String) -> Unit = {},
    onRefreshLivePaymentStatus: () -> Unit = {},
    onDismissLivePayment: () -> Unit = {},
    onOpenMainSite: () -> Unit = {},
    isVendorMode: Boolean = false,
    onCheckTransferAllowed: () -> Boolean = { true },
    onVendorUnlinkedClicked: () -> Unit = {},
    favorites: List<QuickPayFavorite> = emptyList(),
    onSaveFavorite: (label: String, phone: String, amountKes: Int, note: String) -> Unit = { _, _, _, _ -> },
    onDeleteFavorite: (String) -> Unit = {},
    onOpenBillSplit: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingConfirmPhone by remember { mutableStateOf<String?>(null) }
    var showTransferConfirm by remember { mutableStateOf(false) }
    var showSaveFavoriteDialog by remember { mutableStateOf(false) }
    var showMyQrDialog by remember { mutableStateOf(false) }

    if (showSaveFavoriteDialog) {
        SaveFavoriteDialog(
            initialPhone = transferState.toPhone,
            initialAmount = transferState.amountInput,
            initialNote = transferState.note,
            onSave = { label, phone, amt, note ->
                showSaveFavoriteDialog = false
                onSaveFavorite(label, phone, amt, note)
            },
            onDismiss = { showSaveFavoriteDialog = false }
        )
    }

    if (showMyQrDialog) {
        MyPayQrDialog(
            initialPhone = transferState.toPhone.ifBlank { transferState.fromPhone },
            initialAmount = transferState.amountInput,
            initialNote = transferState.note,
            onDismiss = { showMyQrDialog = false }
        )
    }

    val confirmPhone = pendingConfirmPhone
    val confirmAmountKes = payState.roundedKesForStk
    if (confirmPhone != null && confirmAmountKes != null) {
        LivePaymentConfirmDialog(
            phoneNumber = confirmPhone,
            amountKes = confirmAmountKes,
            onConfirm = {
                pendingConfirmPhone = null
                onInitiateLiveStkPush(confirmPhone)
            },
            onDismiss = { pendingConfirmPhone = null }
        )
    }

    val confirmFrom = transferState.normalizedFromPhone
    val confirmTo = transferState.normalizedToPhone
    val confirmSplit = transferState.split
    if (showTransferConfirm && confirmFrom != null && confirmTo != null && confirmSplit != null) {
        TransferConfirmDialog(
            fromPhone = confirmFrom,
            toPhone = confirmTo,
            split = confirmSplit,
            note = transferState.note,
            onConfirm = {
                showTransferConfirm = false
                onStartLiveTransfer()
            },
            onDismiss = { showTransferConfirm = false }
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_xmarkets_hero_1797365701042),
                    contentDescription = stringResource(id = R.string.cd_xmarkets_hero),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.45f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = if (isVendorMode) "XMARKETS PAY · SIMPLE" else "ATHERAX PAY · USD / KES",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            color = if (isLiveBackendConfigured) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier.testTag("pay_mode_badge")
                        ) {
                            Text(
                                text = stringResource(
                                    id = when {
                                        isLiveBackendConfigured && isVendorMode -> R.string.vendor_mode_ready
                                        isLiveBackendConfigured -> R.string.mpesa_mode_live
                                        isVendorMode -> R.string.vendor_mode_demo
                                        else -> R.string.mpesa_mode_sandbox
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLiveBackendConfigured) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            isVendorMode && selectedTab == 0 -> stringResource(id = R.string.vendor_hero_title)
                            selectedTab == 0 -> "Atherax Pay · M-Pesa"
                            selectedTab == 1 -> "Volume & Fee Analytics"
                            else -> "Instant USD → KES Rail"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = when {
                            isVendorMode && selectedTab == 0 -> stringResource(id = R.string.vendor_hero_subtitle)
                            selectedTab == 0 -> stringResource(id = R.string.transfer_hero_subtitle)
                            selectedTab == 1 -> "Live charts · Fee tiers · Top recipients"
                            else -> "$0.10 min · 2.0% ref · M-Pesa ready"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                    .testTag("go_to_main_site_button")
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
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pay_mode_segmented_row")
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                    label = { Text(stringResource(id = R.string.pay_tab_transfer), maxLines = 1) },
                    modifier = Modifier.testTag("pay_segment_transfer")
                )
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                    label = { Text("Analytics", maxLines = 1) },
                    modifier = Modifier.testTag("pay_segment_analytics")
                )
                SegmentedButton(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                    label = { Text(stringResource(id = R.string.pay_tab_converter), maxLines = 1) },
                    modifier = Modifier.testTag("pay_segment_converter")
                )
            }
        }

        if (selectedTab == 0) {
            item {
                PayQuickActionsBar(
                    onScanQr = {
                        QrAndReceiptUtils.launchQrScanner(
                            context = context,
                            onScanned = { raw ->
                                val decoded = XmarketsQrCodec.decodePayTag(raw, ::normalizeMsisdn)
                                if (decoded != null) {
                                    onToPhoneChanged(decoded.toPhone)
                                    if (decoded.amountKes != null) {
                                        onTransferAmountChanged(decoded.amountKes.toString())
                                    }
                                    if (decoded.note.isNotBlank()) {
                                        onNoteChanged(decoded.note)
                                    }
                                    onShowMessage("QR scanned · filled ${decoded.toPhone}")
                                } else {
                                    onShowMessage("QR code did not contain a valid XMARKETS payment tag.")
                                }
                            },
                            onError = onShowMessage
                        )
                    },
                    onShowMyQr = { showMyQrDialog = true },
                    onOpenBillSplit = onOpenBillSplit,
                    onOpenReminders = onOpenReminders
                )
            }

            item {
                QuickPayFavoritesStrip(
                    favorites = favorites,
                    onSelectFavorite = { fav ->
                        onToPhoneChanged(fav.phone)
                        if (fav.defaultAmountKes > 0) {
                            onTransferAmountChanged(fav.defaultAmountKes.toString())
                        }
                        if (fav.note.isNotBlank()) {
                            onNoteChanged(fav.note)
                        }
                        onShowMessage("Loaded favorite: ${fav.label}")
                    },
                    onDeleteFavorite = onDeleteFavorite,
                    onOpenAddDialog = { showSaveFavoriteDialog = true }
                )
            }

            item {
                SendTransferCard(
                    state = transferState,
                    isLiveBackendConfigured = isLiveBackendConfigured,
                    onFromPhoneChanged = onFromPhoneChanged,
                    onToPhoneChanged = onToPhoneChanged,
                    onNoteChanged = onNoteChanged,
                    onAmountChanged = onTransferAmountChanged,
                    onToggleSimulate = onToggleSimulateCallback,
                    onSelectSimulateOutcome = onSelectSimulateOutcome,
                    isVendorMode = isVendorMode,
                    onSubmitClicked = {
                        val from = transferState.normalizedFromPhone ?: return@SendTransferCard
                        val to = transferState.normalizedToPhone ?: return@SendTransferCard
                        val split = transferState.split ?: return@SendTransferCard
                        when {
                            isLiveBackendConfigured -> {
                                if (onCheckTransferAllowed()) {
                                    showTransferConfirm = true
                                }
                            }
                            transferState.simulateCallback -> {
                                if (onCheckTransferAllowed()) {
                                    onStartSimulatedTransfer()
                                }
                            }
                            isVendorMode -> onVendorUnlinkedClicked()
                            else -> onOpenTransferInSandbox(from, to, split.totalChargeKes)
                        }
                    }
                )
            }

            item {
                TransferStatusStepperCard(
                    stage = transferState.stage,
                    activeTransfer = transferState.activeTransfer,
                    isRefreshing = transferState.isRefreshingStatus,
                    errorMessage = transferState.errorMessage,
                    onRefreshStatus = onRefreshTransferStatus,
                    onReset = onResetTransfer
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(id = R.string.transfer_receipt_log_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (isLiveBackendConfigured) {
                        IconButton(
                            onClick = onRefreshTransferHistory,
                            enabled = !transferState.isRefreshingHistory,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("refresh_transfer_history_button")
                        ) {
                            if (transferState.isRefreshingHistory) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(id = R.string.cd_refresh_transfers),
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }

            if (transferReceipts.isEmpty()) {
                item {
                    EmptyCloudStateCard(
                        icon = Icons.Filled.ReceiptLong,
                        title = stringResource(id = R.string.transfer_receipt_empty_title),
                        subtitle = stringResource(id = R.string.transfer_receipt_empty_subtitle)
                    )
                }
            } else {
                items(transferReceipts, key = { it.id }) { receipt ->
                    TransferReceiptCard(
                        record = receipt,
                        onDeleteSimulated = if (receipt.mode == TransferMode.SIMULATED) {
                            { onDeleteSimulatedTransfer(receipt.id) }
                        } else {
                            null
                        }
                    )
                }
            }
        } else if (selectedTab == 1) {
            item {
                AnalyticsDashboardSection(
                    receipts = transferReceipts,
                    isVendorMode = isVendorMode
                )
            }
        } else {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Conversion Calculator",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Source: ${payState.rateSourceLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        FilledTonalButton(
                            onClick = onFetchLiveRate,
                            enabled = !payState.isFetchingLiveRate,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("fetch_live_rate_button")
                        ) {
                            if (payState.isFetchingLiveRate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.TravelExplore,
                                    contentDescription = stringResource(id = R.string.cd_refresh_rate),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (payState.isFetchingLiveRate) "Searching..." else "Live Rate",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = payState.usdInput,
                            onValueChange = onUsdChanged,
                            label = { Text("Amount (USD)") },
                            prefix = { Text("$") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("usd_amount_input")
                        )
                        OutlinedTextField(
                            value = payState.rateKesInput,
                            onValueChange = onRateChanged,
                            label = { Text("Rate (KES/USD)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("kes_rate_input")
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BreakdownLine(
                                label = "Gross Order",
                                value = String.format(Locale.US, "$%.2f USD", payState.usdValue)
                            )
                            BreakdownLine(
                                label = "Atherax Pay Fee (2%)",
                                value = String.format(Locale.US, "-$%.2f USD", payState.feeUsd),
                                valueColor = MaterialTheme.colorScheme.tertiary
                            )
                            BreakdownLine(
                                label = "Net Converted",
                                value = String.format(Locale.US, "$%.2f USD", payState.netUsd)
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Estimated KES Payout",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = String.format(Locale.US, "KES %,.2f", payState.kesPayout),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (!payState.isValidOrder) {
                        Text(
                            text = "Minimum conversion order is $0.10 USD.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    AnimatedVisibility(visible = !payState.liveRateNotes.isNullOrBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = payState.liveRateNotes.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            GroundingAttributionBlock(
                                sources = payState.liveRateSources,
                                searchEntryPointHtml = payState.liveRateSearchHtml
                            )
                        }
                    }

                    MpesaStkSection(
                        onSend = { phone ->
                            if (isLiveBackendConfigured) {
                                if (payState.roundedKesForStk != null) {
                                    pendingConfirmPhone = phone
                                } else {
                                    onInitiateLiveStkPush(phone)
                                }
                            } else {
                                onSendToStkPush(phone)
                            }
                        },
                        isOrderValid = payState.isValidOrder,
                        isSubmitting = payState.isSubmittingLiveStk
                    )

                    AnimatedVisibility(visible = !payState.livePaymentError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("live_payment_error_banner")
                        ) {
                            Text(
                                text = payState.livePaymentError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    val activePayment = payState.activeLivePayment
                    if (activePayment != null) {
                        LivePaymentStatusCard(
                            payment = activePayment,
                            isChecking = payState.isCheckingPaymentStatus,
                            onCheckStatus = onRefreshLivePaymentStatus,
                            onDismiss = onDismissLivePayment
                        )
                    }

                    OutlinedButton(
                        onClick = onSaveConversion,
                        enabled = payState.isValidOrder && !payState.isSaving,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_conversion_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BookmarkAdd,
                            contentDescription = stringResource(id = R.string.cd_save_conversion),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (payState.isSaving) "Saving..." else "Log Cloud",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Cloud Conversion Ledger",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        when (conversionsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is UiState.Error -> {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = conversionsState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is UiState.Success -> {
                if (conversionsState.data.isEmpty()) {
                    item {
                        EmptyCloudStateCard(
                            icon = Icons.Filled.CurrencyExchange,
                            title = "No conversions logged yet",
                            subtitle = "Tap \"Log Cloud\" above to save a USD/KES calculation to Firestore."
                        )
                    }
                } else {
                    items(conversionsState.data, key = { it.id }) { record ->
                        ConversionHistoryCard(
                            record = record,
                            onDelete = { onDeleteConversion(record.id) }
                        )
                    }
                }
            }
        }
        }
    }
    }
}

@Composable
private fun BreakdownLine(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor
        )
    }
}

@Composable
private fun ConversionHistoryCard(
    record: ConversionRecord,
    onDelete: () -> Unit
) {
    val dateText = record.createdAt?.toDate()?.let { date: Date ->
        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(date)
    } ?: "Pending sync"

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.testTag("conversion_history_card_${record.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = String.format(Locale.US, "$%.2f → KES %,.2f", record.usdAmount, record.kesAmount),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "Rate %.2f · Fee $%.2f · %s · %s",
                        record.rateKes,
                        record.feeUsd,
                        record.sourceLabel,
                        dateText
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("delete_conversion_${record.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = stringResource(id = R.string.cd_delete_item),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun EmptyCloudStateCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
