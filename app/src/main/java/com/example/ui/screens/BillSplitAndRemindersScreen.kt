package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.BillSplitRecord
import com.example.data.model.PaymentReminder
import com.example.data.model.ReminderCadence
import com.example.data.model.SplitParticipant
import com.example.util.QrAndReceiptUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DraftParticipantRow(
    val id: Int,
    val name: String = "",
    val phone: String = "",
    val customAmount: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillSplitAndRemindersScreen(
    initialTab: Int,
    billSplits: List<BillSplitRecord>,
    reminders: List<PaymentReminder>,
    onBack: () -> Unit,
    onCreateSplit: (title: String, totalAmountKes: Int, note: String, participants: List<SplitParticipant>) -> Unit,
    onToggleParticipantPaid: (BillSplitRecord, Int) -> Unit,
    onDeleteSplit: (String) -> Unit,
    onCreateReminder: (title: String, toPhone: String, amountKes: Int, note: String, cadence: ReminderCadence, nextDueMillis: Long) -> Unit,
    onToggleReminderActive: (PaymentReminder) -> Unit,
    onMarkReminderPaid: (PaymentReminder) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onPrefillTransfer: (toPhone: String, amountKes: Int, note: String) -> Unit,
    syncErrorMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var showCreateSplit by remember { mutableStateOf(false) }
    var showCreateReminder by remember { mutableStateOf(false) }

    if (showCreateSplit) {
        CreateBillSplitDialog(
            onCreate = { title, total, note, people ->
                showCreateSplit = false
                onCreateSplit(title, total, note, people)
            },
            onDismiss = { showCreateSplit = false }
        )
    }

    if (showCreateReminder) {
        CreateReminderDialog(
            onCreate = { title, phone, amount, note, cadence, dueMillis ->
                showCreateReminder = false
                onCreateReminder(title, phone, amount, note, cadence, dueMillis)
            },
            onDismiss = { showCreateReminder = false }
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tools_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (selectedTab == 0) "Smart Bill Split" else "Payment Reminders",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (selectedTab == 0) {
                                "Split evenly or custom, share requests, and track who has paid."
                            } else {
                                "Schedule recurring bills and pre-fill STK pushes in one tap."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!syncErrorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tools_sync_error_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = syncErrorMessage.substringAfter(": "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        label = { Text("Bill Split") },
                        modifier = Modifier.testTag("tools_tab_split")
                    )
                    SegmentedButton(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        label = { Text("Reminders") },
                        modifier = Modifier.testTag("tools_tab_reminders")
                    )
                }
            }

            item {
                Button(
                    onClick = {
                        if (selectedTab == 0) showCreateSplit = true else showCreateReminder = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag(if (selectedTab == 0) "new_bill_split_button" else "new_reminder_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (selectedTab == 0) "Create New Bill Split" else "Add Payment Reminder")
                }
            }

            if (selectedTab == 0) {
                if (billSplits.isEmpty()) {
                    item {
                        EmptyCloudStateCard(
                            icon = Icons.Filled.ReceiptLong,
                            title = "No bill splits yet",
                            subtitle = "Tap above to add people by name and phone, split evenly or custom, and share payment requests."
                        )
                    }
                } else {
                    items(billSplits, key = { it.id }) { split ->
                        BillSplitCard(
                            split = split,
                            onTogglePaid = { idx -> onToggleParticipantPaid(split, idx) },
                            onPayParticipant = { p ->
                                onPrefillTransfer(p.phone, p.amountKes, split.note.ifBlank { split.title }.take(64))
                            },
                            onShareSplit = {
                                val text = buildString {
                                    appendLine("XMARKETS Bill Split: ${split.title}")
                                    appendLine("Total: KES ${String.format(Locale.US, "%,d", split.totalAmountKes)}")
                                    split.participants.forEach { p ->
                                        val status = if (p.paid) "PAID" else "PENDING"
                                        appendLine("• ${p.name} (${p.phone}): KES ${String.format(Locale.US, "%,d", p.amountKes)} [$status]")
                                    }
                                    if (split.note.isNotBlank()) appendLine("Note: ${split.note}")
                                    append("www.x-markets.co.ke")
                                }
                                QrAndReceiptUtils.sharePlainText(context, "Bill Split: ${split.title}", text)
                            },
                            onDelete = { onDeleteSplit(split.id) }
                        )
                    }
                }
            } else {
                if (reminders.isEmpty()) {
                    item {
                        EmptyCloudStateCard(
                            icon = Icons.Filled.Schedule,
                            title = "No scheduled reminders yet",
                            subtitle = "Save recurring bills like Wi-Fi, rent, or payroll for one-tap STK pre-fill."
                        )
                    }
                } else {
                    items(reminders, key = { it.id }) { reminder ->
                        PaymentReminderCard(
                            reminder = reminder,
                            onToggleActive = { onToggleReminderActive(reminder) },
                            onPayNow = {
                                onPrefillTransfer(
                                    reminder.toPhone,
                                    reminder.amountKes,
                                    reminder.note.ifBlank { reminder.title }.take(64)
                                )
                            },
                            onMarkPaid = { onMarkReminderPaid(reminder) },
                            onDelete = { onDeleteReminder(reminder.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BillSplitCard(
    split: BillSplitRecord,
    onTogglePaid: (Int) -> Unit,
    onPayParticipant: (SplitParticipant) -> Unit,
    onShareSplit: () -> Unit,
    onDelete: () -> Unit
) {
    val ratio = if (split.totalAmountKes > 0) {
        (split.paidTotalKes.toFloat() / split.totalAmountKes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (split.allPaid) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline
            }
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = split.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "KES %,d total · %d/%d paid (KES %,d)",
                            split.totalAmountKes,
                            split.paidCount,
                            split.participants.size,
                            split.paidTotalKes
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (split.note.isNotBlank()) {
                        Text(
                            text = "Note: ${split.note}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onShareSplit,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("split_share_${split.id}")
                ) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = "Share bill split",
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("split_delete_${split.id}")
                ) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "Delete bill split",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(ratio.coerceAtLeast(if (split.paidCount > 0) 0.04f else 0f))
                        .clip(RoundedCornerShape(50.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    MaterialTheme.colorScheme.secondary
                                )
                            )
                        )
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

            split.participants.forEachIndexed { idx, p ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { onTogglePaid(idx) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("split_toggle_paid_${split.id}_$idx")
                    ) {
                        Icon(
                            imageVector = if (p.paid) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (p.paid) "Mark unpaid" else "Mark paid",
                            tint = if (p.paid) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = p.name.ifBlank { p.phone },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${p.phone} · KES ${String.format(Locale.US, "%,d", p.amountKes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!p.paid) {
                        FilledTonalButton(
                            onClick = { onPayParticipant(p) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("split_pay_${split.id}_$idx")
                        ) {
                            Text("Pay")
                        }
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = "PAID",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentReminderCard(
    reminder: PaymentReminder,
    onToggleActive: () -> Unit,
    onPayNow: () -> Unit,
    onMarkPaid: () -> Unit,
    onDelete: () -> Unit
) {
    val now = System.currentTimeMillis()
    val daysDiff = ((reminder.nextDueMillis - now) / 86_400_000L).toInt()
    val dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(reminder.nextDueMillis))
    val statusText = when {
        !reminder.active -> "Paused"
        daysDiff < 0 -> "Overdue ($dateLabel)"
        daysDiff == 0 -> "Due Today"
        daysDiff <= 3 -> "Due in ${daysDiff}d"
        else -> "Next: $dateLabel"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            when {
                reminder.active && daysDiff <= 0 -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                reminder.active && daysDiff <= 3 -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.outline
            }
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = reminder.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = reminder.resolvedCadence.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "KES %,d → %s · %s",
                            reminder.amountKes,
                            reminder.toPhone,
                            statusText
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (reminder.active && daysDiff <= 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
                    if (reminder.note.isNotBlank()) {
                        Text(
                            text = "Note: ${reminder.note}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = reminder.active,
                    onCheckedChange = { onToggleActive() },
                    modifier = Modifier.testTag("reminder_switch_${reminder.id}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPayNow,
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("reminder_pay_${reminder.id}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pay Now")
                }
                OutlinedButton(
                    onClick = onMarkPaid,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reminder_mark_paid_${reminder.id}")
                ) {
                    Text("Mark Paid")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("reminder_delete_${reminder.id}")
                ) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "Delete reminder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateBillSplitDialog(
    onCreate: (title: String, totalAmountKes: Int, note: String, participants: List<SplitParticipant>) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var totalText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var isEvenSplit by remember { mutableStateOf(true) }
    var nextRowId by remember { mutableIntStateOf(2) }
    val rows = remember {
        mutableStateListOf(
            DraftParticipantRow(id = 0),
            DraftParticipantRow(id = 1)
        )
    }

    val validParticipants = rows.mapNotNull { row ->
        val normalized = normalizeMsisdn(row.phone) ?: return@mapNotNull null
        val customAmt = row.customAmount.toIntOrNull()?.takeIf { it > 0 }
        Triple(row.name.trim().ifBlank { normalized.takeLast(9) }, normalized, customAmt)
    }
    val hasInvalidPhoneRow = rows.any { it.phone.isNotBlank() && normalizeMsisdn(it.phone) == null }
    val totalAmount = totalText.toIntOrNull()?.takeIf { it in 1..238_095 }
    val customSum = validParticipants.sumOf { it.third ?: 0 }
    val evenBase = if (totalAmount != null && validParticipants.isNotEmpty()) {
        totalAmount / validParticipants.size
    } else 0
    val evenRemainder = if (totalAmount != null && validParticipants.isNotEmpty()) {
        totalAmount % validParticipants.size
    } else 0

    val resolvedParticipants = remember(isEvenSplit, totalAmount, rows.toList()) {
        if (isEvenSplit) {
            val safeTotal = totalAmount ?: 0
            if (validParticipants.isEmpty() || safeTotal <= 0) {
                emptyList()
            } else {
                val base = safeTotal / validParticipants.size
                val rem = safeTotal % validParticipants.size
                validParticipants.mapIndexed { idx, (name, phone, _) ->
                    SplitParticipant(
                        name = name,
                        phone = phone,
                        amountKes = (base + if (idx < rem) 1 else 0).coerceAtLeast(0),
                        paid = false
                    )
                }
            }
        } else {
            validParticipants.mapNotNull { (name, phone, customAmt) ->
                if (customAmt == null || customAmt <= 0) return@mapNotNull null
                SplitParticipant(
                    name = name,
                    phone = phone,
                    amountKes = customAmt,
                    paid = false
                )
            }
        }
    }

    val computedTotal = if (isEvenSplit) totalAmount ?: 0 else resolvedParticipants.sumOf { it.amountKes }
    val validationHint = when {
        title.trim().isEmpty() -> "Enter a title for this bill split."
        hasInvalidPhoneRow -> "Fix highlighted phone number(s) (use 07XXXXXXXX or 2547XXXXXXXX)."
        validParticipants.isEmpty() -> "Add at least one person with a valid M-Pesa phone number."
        isEvenSplit && totalAmount == null -> "Enter a total bill between KES 1 and KES 238,095."
        isEvenSplit && (totalAmount ?: 0) < validParticipants.size ->
            "Total bill must be at least KES ${validParticipants.size} for ${validParticipants.size} people."
        !isEvenSplit && resolvedParticipants.size < validParticipants.size ->
            "Enter a KES amount for every person in Custom mode."
        !isEvenSplit && computedTotal !in 1..238_095 ->
            "Custom total must be between KES 1 and KES 238,095."
        else -> null
    }
    val canCreate = validationHint == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Smart Bill Split") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Bill Title (e.g. Friday Dinner)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("split_dialog_title_input")
                )

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = isEvenSplit,
                        onClick = { isEvenSplit = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        label = { Text("Split Evenly") },
                        modifier = Modifier.testTag("split_mode_even")
                    )
                    SegmentedButton(
                        selected = !isEvenSplit,
                        onClick = { isEvenSplit = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        label = { Text("Custom") },
                        modifier = Modifier.testTag("split_mode_custom")
                    )
                }

                if (isEvenSplit) {
                    OutlinedTextField(
                        value = totalText,
                        onValueChange = { totalText = it.filter(Char::isDigit).take(6) },
                        label = { Text("Total Bill (KES)") },
                        prefix = { Text("KES ") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("split_dialog_total_input")
                    )
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(64) },
                    label = { Text("Payment Note (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("split_dialog_note_input")
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Participants (${rows.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(
                        onClick = {
                            if (rows.size < 20) {
                                rows.add(DraftParticipantRow(id = nextRowId++))
                            }
                        },
                        enabled = rows.size < 20,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("split_add_person_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Person")
                    }
                }

                rows.forEachIndexed { index, row ->
                    val rowPhoneError = row.phone.isNotBlank() && normalizeMsisdn(row.phone) == null
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            if (rowPhoneError) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = row.name,
                                    onValueChange = { updated ->
                                        rows[index] = row.copy(name = updated.take(40))
                                    },
                                    label = { Text("Name #${index + 1}") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("split_person_name_$index")
                                )
                                if (rows.size > 1) {
                                    IconButton(
                                        onClick = { rows.removeAt(index) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("split_remove_person_$index")
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "Remove person",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = row.phone,
                                    onValueChange = { updated ->
                                        rows[index] = row.copy(phone = updated.take(15))
                                    },
                                    label = { Text("M-Pesa Phone") },
                                    placeholder = { Text("07XXXXXXXX") },
                                    isError = rowPhoneError,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .testTag("split_person_phone_$index")
                                )
                                if (!isEvenSplit) {
                                    OutlinedTextField(
                                        value = row.customAmount,
                                        onValueChange = { updated ->
                                            rows[index] = row.copy(customAmount = updated.filter(Char::isDigit).take(6))
                                        },
                                        label = { Text("KES") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .testTag("split_person_amount_$index")
                                    )
                                }
                            }
                        }
                    }
                }

                // Live split summary card
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val summaryLine = if (isEvenSplit) {
                            if (totalAmount != null && validParticipants.isNotEmpty()) {
                                val remText = if (evenRemainder > 0) " (+KES 1 for first $evenRemainder)" else ""
                                String.format(
                                    Locale.US,
                                    "Each pays ~KES %,d · Total KES %,d%s",
                                    evenBase,
                                    totalAmount,
                                    remText
                                )
                            } else {
                                "Enter total bill and valid phone numbers to preview shares."
                            }
                        } else {
                            String.format(
                                Locale.US,
                                "Custom total: KES %,d across %d participant(s)",
                                customSum,
                                resolvedParticipants.size
                            )
                        }
                        Text(
                            text = summaryLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (validationHint != null) {
                            Text(
                                text = validationHint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeTotal = computedTotal.coerceIn(1, 238_095)
                    onCreate(title.trim(), safeTotal, note.trim(), resolvedParticipants)
                },
                enabled = canCreate,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("split_create_confirm_button")
            ) {
                Text("Create Split")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateReminderDialog(
    onCreate: (title: String, toPhone: String, amountKes: Int, note: String, cadence: ReminderCadence, nextDueMillis: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var cadence by remember { mutableStateOf(ReminderCadence.MONTHLY) }
    var daysUntilDue by remember { mutableStateOf("1") }

    val normalizedPhone = normalizeMsisdn(phone)
    val amountInt = amountText.toIntOrNull()?.takeIf { it in 1..238_095 }
    val canSave = title.trim().isNotEmpty() && normalizedPhone != null && amountInt != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Payment Reminder") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(60) },
                    label = { Text("Bill Name (e.g. Home Wi-Fi)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_dialog_title_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it.take(15) },
                    label = { Text("Recipient M-Pesa Phone") },
                    placeholder = { Text("07XXXXXXXX") },
                    isError = phone.isNotBlank() && normalizedPhone == null,
                    supportingText = if (phone.isNotBlank() && normalizedPhone == null) {
                        { Text("Use a valid Kenyan M-Pesa number (07... or 2547...).") }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_dialog_phone_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = { amountText = it.filter(Char::isDigit).take(6) },
                        label = { Text("KES") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reminder_dialog_amount_input")
                    )
                    OutlinedTextField(
                        value = daysUntilDue,
                        onValueChange = { daysUntilDue = it.filter(Char::isDigit).take(3) },
                        label = { Text("Due in days") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reminder_dialog_days_input")
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(64) },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_dialog_note_input")
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ReminderCadence.entries.forEach { option ->
                        FilterChip(
                            selected = cadence == option,
                            onClick = { cadence = option },
                            label = { Text(option.label) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("reminder_cadence_${option.wireName.lowercase(Locale.US)}")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safePhone = normalizedPhone ?: return@Button
                    val safeAmt = amountInt ?: return@Button
                    val days = (daysUntilDue.toIntOrNull() ?: 1).coerceIn(0, 365)
                    val dueMillis = System.currentTimeMillis() + days * 86_400_000L
                    onCreate(title.trim(), safePhone, safeAmt, note.trim(), cadence, dueMillis)
                },
                enabled = canSave,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("reminder_save_confirm_button")
            ) {
                Text("Save Reminder")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) { Text("Cancel") }
        }
    )
}
