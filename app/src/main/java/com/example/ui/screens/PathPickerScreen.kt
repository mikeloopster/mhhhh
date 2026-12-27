package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AppPath

@Composable
fun PathPickerScreen(
    isDevOptionsEnabled: Boolean,
    isSaving: Boolean,
    error: String?,
    onSelectPath: (AppPath) -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) {}

    SecurityGateScaffold {
        Text(
            text = stringResource(id = R.string.path_picker_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(id = R.string.path_picker_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (error != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Path B: Vendor Path (Simple & Casual — recommended for everyday users)
        PathOptionCard(
            icon = Icons.Filled.Storefront,
            badge = stringResource(id = R.string.path_vendor_badge),
            title = stringResource(id = R.string.path_vendor_title),
            description = stringResource(id = R.string.path_vendor_desc),
            bullets = listOf(
                stringResource(id = R.string.path_vendor_bullet_1),
                stringResource(id = R.string.path_vendor_bullet_2),
                stringResource(id = R.string.path_vendor_bullet_3)
            ),
            warningNote = if (isDevOptionsEnabled) {
                stringResource(id = R.string.path_vendor_dev_options_warn)
            } else {
                null
            },
            isPrimary = true,
            enabled = !isSaving && !isDevOptionsEnabled,
            isLoading = isSaving,
            ctaText = stringResource(id = R.string.path_vendor_cta),
            testTag = "select_vendor_path_button",
            onClick = { onSelectPath(AppPath.VENDOR) }
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Path A: Developer Path (Own Daraja keys, empty fields, full studio)
        PathOptionCard(
            icon = Icons.Filled.Code,
            badge = stringResource(id = R.string.path_developer_badge),
            title = stringResource(id = R.string.path_developer_title),
            description = stringResource(id = R.string.path_developer_desc),
            bullets = listOf(
                stringResource(id = R.string.path_developer_bullet_1),
                stringResource(id = R.string.path_developer_bullet_2),
                stringResource(id = R.string.path_developer_bullet_3)
            ),
            warningNote = null,
            isPrimary = false,
            enabled = !isSaving,
            isLoading = false,
            ctaText = stringResource(id = R.string.path_developer_cta),
            testTag = "select_developer_path_button",
            onClick = { onSelectPath(AppPath.DEVELOPER) }
        )

        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            onClick = onSignOut,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Text(stringResource(id = R.string.sign_out_cta))
        }
    }
}

@Composable
private fun PathOptionCard(
    icon: ImageVector,
    badge: String,
    title: String,
    description: String,
    bullets: List<String>,
    warningNote: String?,
    isPrimary: Boolean,
    enabled: Boolean,
    isLoading: Boolean,
    ctaText: String,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isPrimary) 1.5.dp else 1.dp,
            color = if (isPrimary) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.outline
            }
        ),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    color = if (isPrimary) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isPrimary) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Column {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isPrimary) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                bullets.forEach { bullet ->
                    Text(
                        text = "• $bullet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (warningNote != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = warningNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
            if (isPrimary) {
                Button(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(ctaText, fontWeight = FontWeight.Bold)
                }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    enabled = enabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag)
                ) {
                    Text(ctaText, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
