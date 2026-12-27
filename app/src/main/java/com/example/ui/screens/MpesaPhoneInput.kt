package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LivePaymentState
import com.example.data.LivePaymentStatus

private val KENYAN_MSISDN_REGEX = Regex("254[17]\\d{8}")

/** Accepts 07.., 01.., 7.., 1.., +254.. or 254.. and returns 254XXXXXXXXX, or null if invalid. */
fun normalizeMsisdn(raw: String): String? {
    val digits = raw.filter { it.isDigit() }
    val full = when {
        digits.startsWith("254") -> digits
        digits.startsWith("0") -> "254" + digits.drop(1)
        else -> "254$digits"
    }
    return full.takeIf { it.matches(KENYAN_MSISDN_REGEX) }
}

@Composable
fun MpesaStkSection(
    onSend: (phoneNumber: String) -> Unit,
    modifier: Modifier = Modifier,
    isOrderValid: Boolean = true,
    isSubmitting: Boolean = false,
    buttonLabel: String? = null
) {
    var phone by rememberSaveable { mutableStateOf("") }
    val msisdn = normalizeMsisdn(phone)
    val showError = phone.isNotBlank() && msisdn == null

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it },
            label = { Text(stringResource(id = R.string.mpesa_phone_label)) },
            placeholder = { Text(stringResource(id = R.string.mpesa_phone_placeholder)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Phone,
                    contentDescription = null
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            enabled = !isSubmitting,
            isError = showError,
            supportingText = if (showError) {
                { Text(stringResource(id = R.string.mpesa_phone_error)) }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mpesa_phone_input")
        )
        Button(
            onClick = { msisdn?.let(onSend) },
            enabled = isOrderValid && msisdn != null && !isSubmitting,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("send_to_stk_button")
        ) {
            if (isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondary
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isSubmitting) {
                    stringResource(id = R.string.mpesa_stk_sending_cta)
                } else {
                    buttonLabel ?: stringResource(id = R.string.mpesa_stk_push_cta)
                },
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
fun LivePaymentConfirmDialog(
    phoneNumber: String,
    amountKes: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(id = R.string.mpesa_live_confirm_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = stringResource(id = R.string.mpesa_live_confirm_body, amountKes, phoneNumber),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_live_stk_button")
            ) {
                Text(text = stringResource(id = R.string.mpesa_live_confirm_cta))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cancel_live_stk_button")
            ) {
                Text(text = stringResource(id = R.string.mpesa_live_cancel_cta))
            }
        }
    )
}

@Composable
fun LivePaymentStatusCard(
    payment: LivePaymentStatus,
    isChecking: Boolean,
    onCheckStatus: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (containerColor, contentColor, icon, statusTitleRes) = when (payment.status) {
        LivePaymentState.COMPLETED -> Quad(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Filled.CheckCircle,
            R.string.mpesa_status_completed
        )
        LivePaymentState.FAILED -> Quad(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Filled.ErrorOutline,
            R.string.mpesa_status_failed
        )
        LivePaymentState.PENDING -> Quad(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.HourglassTop,
            R.string.mpesa_status_pending
        )
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.25f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_payment_status_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(id = statusTitleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    modifier = Modifier.weight(1f)
                )
                if (payment.environment.isNotBlank()) {
                    Text(
                        text = payment.environment.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.85f)
                    )
                }
            }
            if (payment.amountKes > 0 && payment.phoneNumber.isNotBlank()) {
                Text(
                    text = stringResource(
                        id = R.string.mpesa_status_summary_label,
                        payment.amountKes,
                        payment.phoneNumber
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = contentColor
                )
            }
            if (payment.mpesaReceiptNumber.isNotBlank()) {
                Text(
                    text = stringResource(
                        id = R.string.mpesa_status_receipt_label,
                        payment.mpesaReceiptNumber
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor
                )
            }
            val detailText = payment.resultDesc.ifBlank { payment.customerMessage }
            if (detailText.isNotBlank()) {
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor.copy(alpha = 0.9f)
                )
            }
            Text(
                text = stringResource(id = R.string.mpesa_status_ref_label, payment.checkoutRequestId),
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.75f)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onCheckStatus,
                    enabled = !isChecking,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("check_payment_status_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            id = if (isChecking) {
                                R.string.mpesa_checking_status_cta
                            } else {
                                R.string.mpesa_check_status_cta
                            }
                        )
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    enabled = !isChecking,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("dismiss_payment_status_button")
                ) {
                    Text(
                        text = stringResource(id = R.string.mpesa_dismiss_cta),
                        color = contentColor
                    )
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
