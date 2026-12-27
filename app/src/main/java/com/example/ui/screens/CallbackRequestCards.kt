package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.CallbackRequestStatus
import com.example.data.model.CallbackUrlRequest
import com.example.data.normalizeBackendUrl
import com.example.ui.viewmodel.CallbackRequestUiState

@Composable
fun CallbackUrlRequestCard(
    defaultShortCode: String,
    screenTimeLabel: String,
    transferCount: Int,
    myRequests: List<CallbackUrlRequest>,
    uiState: CallbackRequestUiState,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onVerifyPin: (pin: String, onResult: (Boolean) -> Unit) -> Unit,
    onSubmitRequest: (shortCode: String, note: String) -> Unit,
    onApplyCallbackUrl: (String) -> Unit,
    onCopyText: (label: String, text: String, confirmation: String) -> Unit,
    onOpenNotifications: () -> Unit,
    onDeleteRequest: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var shortCodeInput by remember(defaultShortCode) { mutableStateOf(defaultShortCode) }
    var noteInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var isVerifyingPin by remember { mutableStateOf(false) }

    val pinInvalidMsg = stringResource(id = R.string.callback_req_pin_invalid)
    val pinWrongMsg = stringResource(id = R.string.callback_req_pin_wrong)
    val copiedUrlMsg = stringResource(id = R.string.callback_req_copied_url)
    val isBusy = isVerifyingPin || uiState.isSubmitting

    val attemptSubmit: () -> Unit = {
        focusManager.clearFocus()
        val enteredPin = pinInput
        // Clear PIN from UI state immediately so it never lingers on screen or in memory.
        pinInput = ""
        if (enteredPin.length != 4 || !enteredPin.all(Char::isDigit)) {
            pinError = pinInvalidMsg
        } else {
            pinError = null
            isVerifyingPin = true
            onVerifyPin(enteredPin) { matches ->
                isVerifyingPin = false
                if (matches) {
                    onSubmitRequest(shortCodeInput.trim(), noteInput.trim())
                    noteInput = ""
                } else {
                    pinError = pinWrongMsg
                }
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("callback_url_request_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Email,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(id = R.string.callback_req_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(id = R.string.callback_req_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_callback_request_button")
                ) {
                    Text(if (expanded) "Hide" else "Request")
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            AnimatedVisibility(visible = expanded || myRequests.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (expanded) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(id = R.string.callback_req_inbox_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(
                                        id = R.string.callback_req_snapshot_note,
                                        screenTimeLabel,
                                        transferCount
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        OutlinedTextField(
                            value = shortCodeInput,
                            onValueChange = { if (it.length <= 20) shortCodeInput = it },
                            label = { Text(stringResource(id = R.string.callback_req_shortcode_label)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("callback_req_shortcode_input")
                        )

                        OutlinedTextField(
                            value = noteInput,
                            onValueChange = { if (it.length <= 300) noteInput = it },
                            label = { Text(stringResource(id = R.string.callback_req_note_label)) },
                            placeholder = { Text(stringResource(id = R.string.callback_req_note_placeholder)) },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("callback_req_note_input")
                        )

                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { raw ->
                                if (raw.length <= 4 && raw.all(Char::isDigit)) {
                                    pinInput = raw
                                    pinError = null
                                }
                            },
                            label = { Text(stringResource(id = R.string.callback_req_pin_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                            isError = pinError != null,
                            supportingText = {
                                Text(
                                    text = pinError ?: stringResource(id = R.string.callback_req_pin_helper),
                                    color = if (pinError != null) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (!isBusy) attemptSubmit() }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("callback_req_pin_input")
                        )

                        uiState.error?.let { err ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Button(
                            onClick = attemptSubmit,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("request_callback_url_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Email,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = stringResource(
                                    id = if (isBusy) {
                                        R.string.callback_req_submitting
                                    } else {
                                        R.string.callback_req_submit_cta
                                    }
                                ),
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenNotifications,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("callback_req_open_inbox_button")
                        ) {
                            Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(id = R.string.notif_open_card_cta))
                        }
                    }

                    if (myRequests.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        Text(
                            text = stringResource(id = R.string.callback_req_your_requests),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        myRequests.forEach { req ->
                            MyCallbackRequestRow(
                                request = req,
                                onApplyCallbackUrl = onApplyCallbackUrl,
                                onCopyUrl = { url -> onCopyText("Callback URL", url, copiedUrlMsg) },
                                onDelete = { onDeleteRequest(req.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyCallbackRequestRow(
    request: CallbackUrlRequest,
    onApplyCallbackUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onDelete: () -> Unit
) {
    val status = request.resolvedStatus
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("callback_req_item_${request.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CallbackStatusBadge(status = status)
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_callback_req_${request.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(id = R.string.callback_req_cd_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (request.shortCode.isNotBlank()) {
                Text(
                    text = "ShortCode: ${request.shortCode}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (request.note.isNotBlank()) {
                Text(
                    text = request.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (request.adminReplyNote.isNotBlank()) {
                Text(
                    text = "Admin reply: ${request.adminReplyNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (status == CallbackRequestStatus.APPROVED && request.assignedCallbackUrl.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = request.assignedCallbackUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onCopyUrl(request.assignedCallbackUrl) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("copy_callback_url_${request.id}")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(id = R.string.callback_req_copy_url_cta), maxLines = 1)
                    }
                    Button(
                        onClick = { onApplyCallbackUrl(request.assignedCallbackUrl) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("apply_callback_url_${request.id}")
                    ) {
                        Text(stringResource(id = R.string.callback_req_use_url_cta), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun AdminCallbackRequestsCard(
    requests: List<CallbackUrlRequest>,
    uiState: CallbackRequestUiState,
    onApprove: (request: CallbackUrlRequest, callbackUrl: String, adminReplyNote: String) -> Unit,
    onReject: (request: CallbackUrlRequest, adminReplyNote: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val pendingCount = requests.count { it.resolvedStatus == CallbackRequestStatus.PENDING }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("admin_callback_requests_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Inbox,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.callback_req_admin_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (pendingCount > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(50.dp)
                                ) {
                                    Text(
                                        text = stringResource(id = R.string.callback_req_admin_pending_count, pendingCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(id = R.string.callback_req_admin_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_admin_callback_inbox_button")
                ) {
                    Text(if (expanded) "Hide" else "Review")
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.adminError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (requests.isEmpty()) {
                        Text(
                            text = stringResource(id = R.string.callback_req_admin_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        requests.forEach { req ->
                            AdminCallbackRequestItem(
                                request = req,
                                isUpdating = uiState.updatingRequestId == req.id,
                                onApprove = onApprove,
                                onReject = onReject
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminCallbackRequestItem(
    request: CallbackUrlRequest,
    isUpdating: Boolean,
    onApprove: (request: CallbackUrlRequest, callbackUrl: String, adminReplyNote: String) -> Unit,
    onReject: (request: CallbackUrlRequest, adminReplyNote: String) -> Unit
) {
    var assignedUrl by remember(request.id, request.assignedCallbackUrl) {
        mutableStateOf(request.assignedCallbackUrl)
    }
    var replyNote by remember(request.id, request.adminReplyNote) {
        mutableStateOf(request.adminReplyNote)
    }
    val trimmed = assignedUrl.trim()
    val isUrlInvalid = trimmed.isNotEmpty() && normalizeBackendUrl(trimmed) == null
    val status = request.resolvedStatus
    val screenHrs = request.screenTimeMinutes / 60
    val screenMins = request.screenTimeMinutes % 60
    val screenText = if (screenHrs > 0) "${screenHrs}h ${screenMins}m" else "${screenMins}m"

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_callback_item_${request.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = request.requesterName.ifBlank { "XMARKETS Member" },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = request.requesterEmail.ifBlank { request.userId.take(12) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                CallbackStatusBadge(status = status)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = if (request.pinVerifiedLocally) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Path: ${request.resolvedPath.wireName}" +
                        (if (request.shortCode.isNotBlank()) " · ShortCode: ${request.shortCode}" else "") +
                        " · Screen time: $screenText" +
                        (if (request.pinVerifiedLocally) " · PIN verified locally" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Transfers: ${request.transferCount} · Volume: KES ${request.totalVolumeKes}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (request.transactionSummary.isNotBlank()) {
                        Text(
                            text = request.transactionSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (request.note.isNotBlank()) {
                Text(
                    text = "Note: ${request.note}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (status == CallbackRequestStatus.APPROVED && request.assignedCallbackUrl.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = request.assignedCallbackUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                if (request.adminReplyNote.isNotBlank()) {
                    Text(
                        text = "Sent reply: ${request.adminReplyNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                OutlinedTextField(
                    value = assignedUrl,
                    onValueChange = { assignedUrl = it.filterNot(Char::isWhitespace) },
                    label = { Text(stringResource(id = R.string.callback_req_admin_assign_label)) },
                    placeholder = { Text(stringResource(id = R.string.callback_req_admin_assign_placeholder)) },
                    leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                    isError = isUrlInvalid,
                    supportingText = {
                        if (isUrlInvalid) {
                            Text(stringResource(id = R.string.callback_req_admin_assign_error))
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_assign_callback_input_${request.id}")
                )
                OutlinedTextField(
                    value = replyNote,
                    onValueChange = { if (it.length <= 600) replyNote = it },
                    label = { Text(stringResource(id = R.string.callback_req_admin_reply_label)) },
                    placeholder = { Text(stringResource(id = R.string.callback_req_admin_reply_placeholder)) },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_reply_note_input_${request.id}")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onReject(request, replyNote.trim()) },
                        enabled = !isUpdating && status != CallbackRequestStatus.REJECTED,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(0.8f)
                            .heightIn(min = 48.dp)
                            .testTag("admin_reject_callback_${request.id}")
                    ) {
                        Text(stringResource(id = R.string.callback_req_admin_reject_cta), maxLines = 1)
                    }
                    Button(
                        onClick = { onApprove(request, trimmed, replyNote.trim()) },
                        enabled = !isUpdating && trimmed.isNotEmpty() && !isUrlInvalid,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("admin_approve_callback_${request.id}")
                    ) {
                        if (isUpdating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Text(
                            text = stringResource(id = R.string.callback_req_admin_approve_cta),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallbackStatusBadge(status: CallbackRequestStatus) {
    val container = when (status) {
        CallbackRequestStatus.APPROVED -> MaterialTheme.colorScheme.secondaryContainer
        CallbackRequestStatus.REJECTED -> MaterialTheme.colorScheme.errorContainer
        CallbackRequestStatus.PENDING -> MaterialTheme.colorScheme.primaryContainer
    }
    val content = when (status) {
        CallbackRequestStatus.APPROVED -> MaterialTheme.colorScheme.onSecondaryContainer
        CallbackRequestStatus.REJECTED -> MaterialTheme.colorScheme.onErrorContainer
        CallbackRequestStatus.PENDING -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val labelRes = when (status) {
        CallbackRequestStatus.APPROVED -> R.string.callback_req_status_approved
        CallbackRequestStatus.REJECTED -> R.string.callback_req_status_rejected
        CallbackRequestStatus.PENDING -> R.string.callback_req_status_pending
    }
    Surface(
        color = container,
        shape = RoundedCornerShape(50.dp)
    ) {
        Text(
            text = stringResource(id = labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
