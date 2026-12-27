package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.PayoutLegStatus
import com.example.data.model.TransferMode
import com.example.data.model.TransferRecord
import com.example.data.model.TransferStage
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoyalPurple
import com.example.ui.theme.VioletPulse
import com.example.util.QrAndReceiptUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val STK_COUNTDOWN_SECONDS = 180

private val PIPELINE_STEPS = listOf(
    TransferStage.STK_PROMPT_SENT,
    TransferStage.VERIFYING_PAYMENT,
    TransferStage.ROUTING_FEE_AND_PAYOUT,
    TransferStage.COMPLETED
)

@Composable
fun TransferStatusStepperCard(
    stage: TransferStage,
    activeTransfer: TransferRecord?,
    isRefreshing: Boolean,
    errorMessage: String?,
    onRefreshStatus: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSharingActive by remember { mutableStateOf(false) }

    val (badgeBg, badgeFg, stageLabelRes) = stageStyle(stage)
    val currentStepIndex = when (stage) {
        TransferStage.IDLE -> -1
        TransferStage.STK_PROMPT_SENT -> 0
        TransferStage.VERIFYING_PAYMENT -> 1
        TransferStage.ROUTING_FEE_AND_PAYOUT -> 2
        TransferStage.COMPLETED -> 3
        TransferStage.FAILED -> 3
    }

    val targetProgress = when (stage) {
        TransferStage.IDLE -> 0f
        TransferStage.STK_PROMPT_SENT -> 0.25f
        TransferStage.VERIFYING_PAYMENT -> 0.52f
        TransferStage.ROUTING_FEE_AND_PAYOUT -> 0.78f
        TransferStage.COMPLETED -> 1f
        TransferStage.FAILED -> 1f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "tracker_progress"
    )

    val pulseTransition = rememberInfiniteTransition(label = "tracker_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "node_pulse"
    )

    // Live 3-minute countdown while waiting for M-Pesa STK confirmation
    var remainingSeconds by remember(activeTransfer?.checkoutRequestId) {
        mutableIntStateOf(STK_COUNTDOWN_SECONDS)
    }
    LaunchedEffect(activeTransfer?.checkoutRequestId, stage.isInProgress) {
        if (!stage.isInProgress || activeTransfer == null) return@LaunchedEffect
        while (remainingSeconds > 0 && stage.isInProgress) {
            delay(1_000L)
            remainingSeconds = (remainingSeconds - 1).coerceAtLeast(0)
        }
    }
    val countdownLabel = remember(remainingSeconds) {
        val m = remainingSeconds / 60
        val s = remainingSeconds % 60
        String.format(Locale.US, "%02d:%02d", m, s)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (stage.isInProgress || stage == TransferStage.COMPLETED) 1.4.dp else 1.dp,
            brush = when {
                stage == TransferStage.FAILED -> Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                )
                stage == TransferStage.COMPLETED -> Brush.linearGradient(
                    listOf(RoyalPurple.copy(alpha = 0.8f), NeonCyan)
                )
                stage.isInProgress -> Brush.linearGradient(
                    listOf(VioletPulse, NeonCyan)
                )
                else -> Brush.linearGradient(
                    listOf(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outline)
                )
            }
        ),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("transfer_status_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.transfer_status_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (stage.isInProgress && activeTransfer != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = countdownLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeTransfer != null) {
                        ModeBadge(mode = activeTransfer.mode)
                    }
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(50.dp),
                        modifier = Modifier.testTag("transfer_stage_badge")
                    ) {
                        Text(
                            text = stringResource(id = stageLabelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // Continuous glowing progress track
            if (stage != TransferStage.IDLE) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(50.dp))
                            .background(
                                if (stage == TransferStage.FAILED) {
                                    Brush.horizontalGradient(
                                        listOf(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.error)
                                    )
                                } else {
                                    Brush.horizontalGradient(
                                        listOf(RoyalPurple, VioletPulse, NeonCyan)
                                    )
                                }
                            )
                    )
                }
            }

            // 4-node connected animated pipeline: From STK -> Verifying -> Settle STK -> Confirmed
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                PIPELINE_STEPS.forEachIndexed { index, stepStage ->
                    val isFailedNode = stage == TransferStage.FAILED && index == 3
                    val isDone = (stage != TransferStage.FAILED && index < currentStepIndex) ||
                        (stage == TransferStage.COMPLETED && index == 3)
                    val isCurrent = stage.isInProgress && index == currentStepIndex
                    val displayLabel = when {
                        isFailedNode -> stringResource(id = R.string.transfer_stage_failed)
                        stepStage == TransferStage.STK_PROMPT_SENT -> "From Paid"
                        stepStage == TransferStage.VERIFYING_PAYMENT -> "Verifying"
                        stepStage == TransferStage.ROUTING_FEE_AND_PAYOUT -> "Settlement"
                        else -> "Confirmed"
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(2.dp)
                                    .background(
                                        if (index == 0) Color.Transparent
                                        else if (currentStepIndex >= index && stage != TransferStage.FAILED) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                        }
                                    )
                            )
                            Box(contentAlignment = Alignment.Center) {
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .scale(pulseScale)
                                            .clip(CircleShape)
                                            .background(NeonCyan.copy(alpha = 0.25f))
                                    )
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isFailedNode -> MaterialTheme.colorScheme.error
                                                isDone -> MaterialTheme.colorScheme.secondary
                                                isCurrent -> MaterialTheme.colorScheme.primary
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        )
                                ) {
                                    when {
                                        isFailedNode -> Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onError,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        isDone -> Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        isCurrent -> CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        else -> Text(
                                            text = "${index + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(2.dp)
                                    .background(
                                        if (index == PIPELINE_STEPS.lastIndex) Color.Transparent
                                        else if (currentStepIndex > index && stage != TransferStage.FAILED) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                        }
                                    )
                            )
                        }
                        Text(
                            text = displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                isFailedNode -> MaterialTheme.colorScheme.error
                                isDone || isCurrent -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                }
            }

            if (stage == TransferStage.IDLE && activeTransfer == null && errorMessage.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.transfer_idle_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (activeTransfer != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(
                                id = R.string.transfer_status_summary_format,
                                activeTransfer.netAmountKes,
                                activeTransfer.toPhone,
                                activeTransfer.grossAmountKes
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val msg = activeTransfer.resultDesc.ifBlank { activeTransfer.customerMessage }
                        if (msg.isNotBlank()) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (activeTransfer.note.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    id = R.string.transfer_note_receipt_format,
                                    activeTransfer.note
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (activeTransfer.mpesaReceiptNumber.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    id = R.string.mpesa_status_receipt_label,
                                    activeTransfer.mpesaReceiptNumber
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        RecipientLegLine(leg = activeTransfer.recipientPayout)
                        FeeLegLine(
                            leg = activeTransfer.feePayout,
                            feePercentLabel = activeTransfer.displayFeeLabel
                        )
                        Text(
                            text = stringResource(
                                id = R.string.mpesa_status_ref_label,
                                activeTransfer.checkoutRequestId
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeTransfer.mode != TransferMode.SIMULATED && stage.isInProgress) {
                        FilledTonalButton(
                            onClick = onRefreshStatus,
                            enabled = !isRefreshing,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("refresh_transfer_status_button")
                        ) {
                            if (isRefreshing) {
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
                                    id = if (isRefreshing) {
                                        R.string.mpesa_checking_status_cta
                                    } else {
                                        R.string.mpesa_check_status_cta
                                    }
                                )
                            )
                        }
                    } else if (stage == TransferStage.COMPLETED || stage == TransferStage.FAILED) {
                        FilledTonalButton(
                            onClick = {
                                if (!isSharingActive) {
                                    isSharingActive = true
                                    scope.launch {
                                        QrAndReceiptUtils.shareReceiptImage(context, activeTransfer)
                                        isSharingActive = false
                                    }
                                }
                            },
                            enabled = !isSharingActive,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("share_active_receipt_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(text = if (isSharingActive) "Generating PNG…" else "Share Receipt PNG")
                        }
                    }
                    if (!stage.isInProgress || activeTransfer.mode != TransferMode.SIMULATED) {
                        TextButton(
                            onClick = onReset,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reset_transfer_button")
                        ) {
                            Text(stringResource(id = R.string.transfer_reset_cta))
                        }
                    }
                }
            } else if (stage == TransferStage.FAILED) {
                TextButton(
                    onClick = onReset,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reset_transfer_button")
                ) {
                    Text(stringResource(id = R.string.transfer_reset_cta))
                }
            }
        }
    }
}

@Composable
fun TransferReceiptCard(
    record: TransferRecord,
    onDeleteSimulated: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }
    val (badgeBg, badgeFg, stageLabelRes) = stageStyle(record.stage)
    val timestampText = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(record.createdAtMillis))

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag("transfer_receipt_card_${record.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModeBadge(mode = record.mode)
                        Surface(color = badgeBg, shape = RoundedCornerShape(50.dp)) {
                            Text(
                                text = stringResource(id = stageLabelRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            id = R.string.transfer_receipt_summary_format,
                            record.netAmountKes,
                            record.grossAmountKes
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${record.fromPhone} → ${record.toPhone} · $timestampText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        if (!isSharing) {
                            isSharing = true
                            scope.launch {
                                QrAndReceiptUtils.shareReceiptImage(context, record)
                                isSharing = false
                            }
                        }
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("share_receipt_${record.id}")
                ) {
                    if (isSharing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share receipt PNG",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (onDeleteSimulated != null) {
                    IconButton(
                        onClick = onDeleteSimulated,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("delete_transfer_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(id = R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(id = R.string.cd_expand_receipt),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    RecipientLegLine(leg = record.recipientPayout)
                    FeeLegLine(
                        leg = record.feePayout,
                        feePercentLabel = record.displayFeeLabel
                    )
                    if (record.note.isNotBlank()) {
                        Text(
                            text = stringResource(id = R.string.transfer_note_receipt_format, record.note),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (record.mpesaReceiptNumber.isNotBlank()) {
                        Text(
                            text = stringResource(id = R.string.mpesa_status_receipt_label, record.mpesaReceiptNumber),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    if (record.resultDesc.isNotBlank()) {
                        Text(
                            text = record.resultDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(id = R.string.mpesa_status_ref_label, record.checkoutRequestId),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = {
                            if (!isSharing) {
                                isSharing = true
                                scope.launch {
                                    QrAndReceiptUtils.shareReceiptImage(context, record)
                                    isSharing = false
                                }
                            }
                        },
                        enabled = !isSharing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("share_receipt_card_btn_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = if (isSharing) "Rendering receipt PNG…" else "Share Branded PNG Receipt")
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipientLegLine(leg: PayoutLegStatus) {
    LegStatusRow(
        label = stringResource(id = R.string.transfer_leg_recipient_format, leg.amountKes, leg.phone),
        status = leg.status
    )
}

@Composable
private fun FeeLegLine(leg: PayoutLegStatus, feePercentLabel: String) {
    val labelRes = if (leg.status.equals("COMPLETED", ignoreCase = true)) {
        R.string.transfer_leg_fee_completed_format
    } else {
        R.string.transfer_leg_fee_pending_format
    }
    LegStatusRow(
        label = stringResource(id = labelRes, feePercentLabel, leg.amountKes),
        status = leg.status
    )
}

@Composable
private fun LegStatusRow(label: String, status: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = status,
            style = MaterialTheme.typography.labelSmall,
            color = when (status.uppercase(Locale.US)) {
                "COMPLETED" -> MaterialTheme.colorScheme.secondary
                "FAILED" -> MaterialTheme.colorScheme.error
                "SKIPPED" -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.tertiary
            }
        )
    }
}

@Composable
private fun ModeBadge(mode: TransferMode) {
    val (bg, fg, labelRes) = when (mode) {
        TransferMode.SIMULATED -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            R.string.transfer_badge_simulated
        )
        TransferMode.LIVE -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            R.string.transfer_badge_live
        )
        TransferMode.SANDBOX -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.transfer_badge_sandbox
        )
    }
    Surface(color = bg, shape = RoundedCornerShape(50.dp)) {
        Text(
            text = stringResource(id = labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun stageStyle(stage: TransferStage): Triple<Color, Color, Int> {
    return when (stage) {
        TransferStage.IDLE -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.transfer_stage_idle
        )
        TransferStage.STK_PROMPT_SENT -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            R.string.transfer_stage_stk_sent
        )
        TransferStage.VERIFYING_PAYMENT -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            R.string.transfer_stage_verifying
        )
        TransferStage.ROUTING_FEE_AND_PAYOUT -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            R.string.transfer_stage_routing
        )
        TransferStage.COMPLETED -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            R.string.transfer_stage_completed
        )
        TransferStage.FAILED -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            R.string.transfer_stage_failed
        )
    }
}
