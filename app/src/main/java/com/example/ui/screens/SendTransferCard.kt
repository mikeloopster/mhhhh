package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.TransferSplit
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoyalPurple
import com.example.ui.viewmodel.TransferUiState
import java.util.Locale

private val QUICK_AMOUNTS_KES = listOf(50, 100, 1500, 12000)
private val QUICK_NOTE_PRESETS = listOf("Lunch", "Rent", "Order", "Transport", "Bill")

private fun formatMpesaPromptRefPreview(note: String): String {
    val clean = note.replace(Regex("[^A-Za-z0-9 ]"), "").trim().take(12)
    return clean.ifBlank { "XMARKETS" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SendTransferCard(
    state: TransferUiState,
    isLiveBackendConfigured: Boolean,
    onFromPhoneChanged: (String) -> Unit,
    onToPhoneChanged: (String) -> Unit,
    onNoteChanged: (String) -> Unit = {},
    onAmountChanged: (String) -> Unit,
    onToggleSimulate: (Boolean) -> Unit,
    onSelectSimulateOutcome: (Boolean) -> Unit,
    onSubmitClicked: () -> Unit,
    isVendorMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val fromError = state.fromPhone.isNotBlank() && state.normalizedFromPhone == null
    val toError = state.toPhone.isNotBlank() && state.normalizedToPhone == null
    val amountError = state.amountInput.isNotBlank() && state.split == null
    val samePhone = state.normalizedFromPhone != null &&
        state.normalizedFromPhone == state.normalizedToPhone
    val inputsEnabled = !state.isSubmitting && !state.stage.isInProgress
    val simulateActive = !isLiveBackendConfigured && state.simulateCallback

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
        ),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("send_transfer_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(8.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            id = if (isVendorMode) R.string.vendor_send_title else R.string.transfer_card_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            id = if (isVendorMode) R.string.vendor_send_subtitle else R.string.transfer_card_subtitle
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = state.fromPhone,
                onValueChange = onFromPhoneChanged,
                label = {
                    Text(
                        stringResource(
                            id = if (isVendorMode) R.string.vendor_from_label else R.string.transfer_from_label
                        )
                    )
                },
                placeholder = { Text(stringResource(id = R.string.mpesa_phone_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CallMade,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                enabled = inputsEnabled,
                isError = fromError,
                supportingText = if (fromError) {
                    { Text(stringResource(id = R.string.mpesa_phone_error)) }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transfer_from_phone_input")
            )

            OutlinedTextField(
                value = state.toPhone,
                onValueChange = onToPhoneChanged,
                label = {
                    Text(
                        stringResource(
                            id = if (isVendorMode) R.string.vendor_to_label else R.string.transfer_to_label
                        )
                    )
                },
                placeholder = { Text(stringResource(id = R.string.mpesa_phone_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CallReceived,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                },
                enabled = inputsEnabled,
                isError = toError,
                supportingText = when {
                    toError -> ({ Text(stringResource(id = R.string.mpesa_phone_error)) })
                    samePhone -> ({
                        Text(
                            text = stringResource(id = R.string.transfer_same_phone_note),
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    })
                    else -> null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transfer_to_phone_input")
            )

            OutlinedTextField(
                value = state.note,
                onValueChange = { onNoteChanged(it.take(64)) },
                label = { Text(stringResource(id = R.string.transfer_note_label)) },
                placeholder = { Text(stringResource(id = R.string.transfer_note_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                },
                enabled = inputsEnabled,
                supportingText = {
                    val promptRef = formatMpesaPromptRefPreview(state.note)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "M-Pesa Ref: \"$promptRef\" · Receipt: ${state.note.trim().length}/64",
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Text(text = stringResource(id = R.string.transfer_note_helper))
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transfer_note_input")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                QUICK_NOTE_PRESETS.forEach { preset ->
                    val selected = state.note.trim().equals(preset, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onNoteChanged(if (selected) "" else preset) },
                        enabled = inputsEnabled,
                        label = { Text(preset) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_note_${preset.lowercase(Locale.US)}")
                    )
                }
            }

            OutlinedTextField(
                value = state.amountInput,
                onValueChange = onAmountChanged,
                label = { Text(stringResource(id = R.string.transfer_amount_label)) },
                placeholder = { Text(stringResource(id = R.string.transfer_amount_placeholder)) },
                prefix = { Text("KES ") },
                enabled = inputsEnabled,
                isError = amountError,
                supportingText = if (amountError) {
                    { Text(stringResource(id = R.string.transfer_amount_error)) }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transfer_amount_input")
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                QUICK_AMOUNTS_KES.forEach { preset ->
                    val selected = state.split?.sendKes == preset
                    FilterChip(
                        selected = selected,
                        onClick = { onAmountChanged(preset.toString()) },
                        enabled = inputsEnabled,
                        label = { Text(String.format(Locale.US, "KES %,d", preset)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("quick_amount_$preset")
                    )
                }
            }

            // Live 2% Fee & Routing Breakdown
            FeeBreakdownPanel(split = state.split)

            // Simulate Callback (Test Mode) Toggle
            Surface(
                color = if (simulateActive) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (simulateActive) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Science,
                            contentDescription = null,
                            tint = if (simulateActive) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    id = if (isVendorMode) R.string.vendor_demo_title else R.string.transfer_simulate_title
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(
                                    id = when {
                                        isLiveBackendConfigured && isVendorMode -> R.string.vendor_demo_disabled_note
                                        isLiveBackendConfigured -> R.string.transfer_simulate_disabled_note
                                        isVendorMode -> R.string.vendor_demo_subtitle
                                        else -> R.string.transfer_simulate_subtitle
                                    }
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = simulateActive,
                            onCheckedChange = onToggleSimulate,
                            enabled = !isLiveBackendConfigured && inputsEnabled,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary
                            ),
                            modifier = Modifier.testTag("simulate_callback_switch")
                        )
                    }

                    AnimatedVisibility(visible = simulateActive) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = stringResource(id = R.string.transfer_simulate_banner),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                FilterChip(
                                    selected = state.simulateShouldSucceed,
                                    onClick = { onSelectSimulateOutcome(true) },
                                    enabled = inputsEnabled,
                                    label = { Text(stringResource(id = R.string.transfer_simulate_outcome_success)) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("simulate_outcome_success")
                                )
                                FilterChip(
                                    selected = !state.simulateShouldSucceed,
                                    onClick = { onSelectSimulateOutcome(false) },
                                    enabled = inputsEnabled,
                                    label = { Text(stringResource(id = R.string.transfer_simulate_outcome_fail)) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("simulate_outcome_fail")
                                )
                            }
                        }
                    }
                }
            }

            val split = state.split
            val ctaText = when {
                state.isSubmitting -> stringResource(id = R.string.transfer_cta_sending)
                isLiveBackendConfigured && split != null ->
                    stringResource(
                        id = if (isVendorMode) R.string.vendor_cta_live else R.string.transfer_cta_live,
                        split.totalChargeKes
                    )
                simulateActive && split != null ->
                    stringResource(id = R.string.transfer_cta_simulate, split.totalChargeKes)
                isVendorMode -> stringResource(id = R.string.vendor_cta_unlinked)
                else -> stringResource(id = R.string.transfer_cta_sandbox)
            }

            Button(
                onClick = onSubmitClicked,
                enabled = state.isFormValid && inputsEnabled,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (simulateActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    contentColor = if (simulateActive) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSecondary
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("send_transfer_submit_button")
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = if (simulateActive) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSecondary
                        }
                    )
                } else {
                    Icon(
                        imageVector = if (simulateActive) Icons.Filled.Science else Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = ctaText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FeeBreakdownPanel(split: TransferSplit?) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("transfer_breakdown_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SplitRow(
                label = stringResource(id = R.string.transfer_breakdown_send),
                value = split?.let { String.format(Locale.US, "KES %,d", it.sendKes) } ?: "KES 0"
            )
            SplitRow(
                label = if (split != null) {
                    stringResource(id = R.string.transfer_breakdown_fee_format, split.feePercentLabel)
                } else {
                    stringResource(id = R.string.transfer_breakdown_fee_default)
                },
                value = split?.let { String.format(Locale.US, "+KES %,d", it.feeKes) } ?: "+KES 0",
                valueColor = MaterialTheme.colorScheme.tertiary
            )
            SplitRow(
                label = stringResource(id = R.string.transfer_breakdown_fee_recipient),
                value = stringResource(id = R.string.transfer_breakdown_fee_recipient_value),
                valueColor = MaterialTheme.colorScheme.primary
            )
            SplitRow(
                label = "Step 2 Settlement STK (Locked)",
                value = split?.let { String.format(Locale.US, "KES %,d", it.sendKes) } ?: "KES 0",
                valueColor = MaterialTheme.colorScheme.secondary
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(id = R.string.transfer_breakdown_total),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = split?.let { String.format(Locale.US, "KES %,d", it.totalChargeKes) } ?: "KES 0",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = stringResource(id = R.string.transfer_tiers_compact),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (split != null && split.wasFeeRounded) {
                Text(
                    text = stringResource(
                        id = R.string.transfer_rounding_note,
                        split.feePercentLabel,
                        split.exactFeeKes,
                        split.feeKes
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (split != null && split.sendKes < 10) {
                Text(
                    text = stringResource(id = R.string.transfer_b2c_min_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
private fun SplitRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor
        )
    }
}

@Composable
fun TransferConfirmDialog(
    fromPhone: String,
    toPhone: String,
    split: TransferSplit,
    note: String = "",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(id = R.string.transfer_confirm_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            val baseText = stringResource(
                id = R.string.transfer_confirm_body,
                split.totalChargeKes,
                fromPhone,
                toPhone,
                split.sendKes,
                split.feePercentLabel,
                split.feeKes
            )
            val trimmedNote = note.trim()
            val fullText = if (trimmedNote.isNotEmpty()) {
                baseText + stringResource(id = R.string.transfer_confirm_note_format, trimmedNote)
            } else {
                baseText
            }
            Text(
                text = fullText,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_live_transfer_button")
            ) {
                Text(text = stringResource(id = R.string.transfer_confirm_cta))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cancel_live_transfer_button")
            ) {
                Text(text = stringResource(id = R.string.mpesa_live_cancel_cta))
            }
        }
    )
}
