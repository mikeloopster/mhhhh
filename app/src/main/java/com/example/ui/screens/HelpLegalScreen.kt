package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R

const val SUPPORT_EMAIL = "pockettradingecox@gmail.com"
const val SUPPORT_PHONE = "+254 706555747"
const val SUPPORT_PHONE_DIAL = "+254706555747"
const val SUPPORT_INSTAGRAM_HANDLE = "@xmar_kets"
const val SUPPORT_INSTAGRAM_URL = "https://www.instagram.com/xmar_kets/"
const val SUPPORT_WEBSITE_LABEL = "www.x-markets.co.ke"
const val SUPPORT_WEBSITE_URL = "https://www.x-markets.co.ke"

private data class FaqItem(val question: String, val answer: String)
private data class TermSection(val title: String, val body: String)

private val XMARKETS_FAQS = listOf(
    FaqItem(
        "How do XMARKETS / Atherax Pay transfer fees work?",
        "Fees are added on top of the amount you want the recipient to receive: under KES 100 is 0.1%, KES 100–1,000 is 1%, KES 1,001–10,000 is 2%, and above KES 10,000 is 5%. The recipient receives the full send amount and the fee goes to XMARKETS."
    ),
    FaqItem(
        "How do I request a Callback URL?",
        "Open the Account / XMARKETS tab, expand Request Callback URL, verify your 4-digit App PIN on your device, and tap Request Callback URL. The admin reviews your request and replies straight to your in-app Notifications inbox linked to your Gmail."
    ),
    FaqItem(
        "Is my 4-digit App PIN or Daraja key ever emailed or shared?",
        "No. Your 4-digit App PIN is verified strictly on your phone using a salted PBKDF2 hash and is never emailed, stored in plain text, or sent to any admin. Personal Developer Path Daraja keys stay encrypted on your device until you tap Clear Details."
    ),
    FaqItem(
        "What is the difference between Vendor Path and Developer Path?",
        "Vendor Path offers a simple, everyday layout where managed keys stay locked on the server and requires Android Developer Options to be turned off. Developer Path lets technical users enter and test their own Safaricom Daraja keys."
    ),
    FaqItem(
        "Where do admin replies appear?",
        "Replies go directly to your Notifications inbox inside the app (tap the bell icon in the top bar or the Notifications card in your Account tab). It is tied to the Gmail account you used to sign in."
    ),
    FaqItem(
        "What is the difference between Demo / Test Mode and Live mode?",
        "Test Mode simulates M-Pesa callbacks locally so you can preview payouts and receipts with no real money moved. Live mode sends real M-Pesa STK Push requests through your connected HTTPS backend server."
    )
)

private val XMARKETS_TERMS = listOf(
    TermSection(
        "1. Acceptance of Terms",
        "By signing in to and using XMARKETS / Atherax Pay (x-markets.co.ke), you agree to follow these Terms of Service and all applicable Kenyan financial and mobile-money regulations."
    ),
    TermSection(
        "2. Transfer Fees & Whole Shilling Rounding",
        "Service fees are added on top of the recipient's send amount using our published tiered schedule (0.1%, 1%, 2%, and 5%). Because M-Pesa processes whole Kenyan shillings, fractional fees are rounded to the nearest whole shilling before the STK Push prompt is sent."
    ),
    TermSection(
        "3. Account Security & Credentials",
        "You are responsible for safeguarding your Google account, 4-digit App PIN, and any personal Safaricom Daraja API keys. Never share your PIN, OTP, or API secrets with anyone, including support staff."
    ),
    TermSection(
        "4. Privacy & Callback Requests",
        "When you request a Callback URL, non-secret account details (name, email, setup path, in-app foreground session time, and a transfer summary) are shared strictly with the verified XMARKETS administrator to process your request. Plaintext PINs and passwords are never collected."
    ),
    TermSection(
        "5. Third-Party Services (Safaricom)",
        "Live mobile-money settlement relies on Safaricom Daraja APIs. XMARKETS is not liable for third-party downtime, network delays, or incorrect phone numbers entered by the user."
    ),
    TermSection(
        "6. Contact & Support",
        "Questions, disputes, or partnership inquiries can be directed to our official support channels listed on the Contact tab."
    )
)

@Composable
fun HelpLegalScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSendEmail: (String) -> Unit,
    onDialPhone: (String) -> Unit,
    onCopyText: (label: String, text: String, confirmation: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("help_legal_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.admin_console_cd_back)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(id = R.string.help_legal_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(id = R.string.help_legal_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text(stringResource(id = R.string.help_legal_tab_faqs)) },
                        leadingIcon = { Icon(Icons.Filled.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("help_tab_faqs")
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text(stringResource(id = R.string.help_legal_tab_terms)) },
                        leadingIcon = { Icon(Icons.Filled.Gavel, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("help_tab_terms")
                    )
                    FilterChip(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        label = { Text(stringResource(id = R.string.help_legal_tab_contact)) },
                        leadingIcon = { Icon(Icons.Filled.SupportAgent, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("help_tab_contact")
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    items(XMARKETS_FAQS) { faq ->
                        ExpandableFaqCard(faq = faq)
                    }
                }

                1 -> {
                    items(XMARKETS_TERMS) { section ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = section.body,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                else -> {
                    item {
                        ContactChannelCard(
                            icon = Icons.Filled.Email,
                            label = "Email Support",
                            value = stringResource(id = R.string.contact_email_value),
                            actionLabel = "Send Email",
                            testTagPrefix = "contact_email",
                            onPrimaryAction = { onSendEmail(SUPPORT_EMAIL) },
                            onCopy = {
                                onCopyText(
                                    "Email",
                                    SUPPORT_EMAIL,
                                    "Email copied to clipboard."
                                )
                            }
                        )
                    }
                    item {
                        ContactChannelCard(
                            icon = Icons.Filled.Phone,
                            label = "Phone / Support Line",
                            value = stringResource(id = R.string.contact_phone_value),
                            actionLabel = "Call Now",
                            testTagPrefix = "contact_phone",
                            onPrimaryAction = { onDialPhone(SUPPORT_PHONE_DIAL) },
                            onCopy = {
                                onCopyText(
                                    "Phone",
                                    SUPPORT_PHONE,
                                    "Phone number copied to clipboard."
                                )
                            }
                        )
                    }
                    item {
                        ContactChannelCard(
                            icon = Icons.Filled.AlternateEmail,
                            label = "Instagram",
                            value = stringResource(id = R.string.contact_instagram_value),
                            actionLabel = "Open Instagram",
                            testTagPrefix = "contact_instagram",
                            onPrimaryAction = { onOpenUrl(SUPPORT_INSTAGRAM_URL) },
                            onCopy = {
                                onCopyText(
                                    "Instagram",
                                    SUPPORT_INSTAGRAM_HANDLE,
                                    "Instagram handle copied to clipboard."
                                )
                            }
                        )
                    }
                    item {
                        ContactChannelCard(
                            icon = Icons.Filled.Language,
                            label = "Official Website",
                            value = stringResource(id = R.string.contact_website_value),
                            actionLabel = "Visit Website",
                            testTagPrefix = "contact_website",
                            onPrimaryAction = { onOpenUrl(SUPPORT_WEBSITE_URL) },
                            onCopy = {
                                onCopyText(
                                    "Website",
                                    SUPPORT_WEBSITE_URL,
                                    "Website URL copied to clipboard."
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandableFaqCard(faq: FaqItem) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        onClick = { expanded = !expanded },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = faq.question,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = faq.answer,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ContactChannelCard(
    icon: ImageVector,
    label: String,
    value: String,
    actionLabel: String,
    testTagPrefix: String,
    onPrimaryAction: () -> Unit,
    onCopy: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(18.dp),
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
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .heightIn(min = 48.dp)
                        .testTag("${testTagPrefix}_copy_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPrimaryAction,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp)
                        .testTag("${testTagPrefix}_open_button")
                ) {
                    Text(actionLabel, color = MaterialTheme.colorScheme.secondary, maxLines = 1)
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
