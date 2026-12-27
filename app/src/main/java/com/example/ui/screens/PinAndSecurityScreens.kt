package com.example.ui.screens

import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RoyalPurple
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.random.Random

@Composable
fun CreatePinScreen(
    isSaving: Boolean,
    error: String?,
    onPinCreated: (String) -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) {}
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var stepConfirm by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val activeValue = if (stepConfirm) confirmPin else firstPin
    val displayError = localError ?: error

    SecurityGateScaffold {
        SecurityHeroIcon(icon = Icons.Filled.Lock, tint = MaterialTheme.colorScheme.secondary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(
                id = if (stepConfirm) R.string.pin_confirm_title else R.string.pin_create_title
            ),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(
                id = if (stepConfirm) R.string.pin_confirm_subtitle else R.string.pin_create_subtitle
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        PinDotsRow(filledCount = activeValue.length, isError = displayError != null)
        Spacer(modifier = Modifier.height(10.dp))
        if (isSaving) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
        } else if (displayError != null) {
            Text(
                text = displayError,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        } else {
            Spacer(modifier = Modifier.height(20.dp))
        }
        Spacer(modifier = Modifier.height(20.dp))
        PinNumericKeypad(
            enabled = !isSaving,
            onDigit = { digit ->
                localError = null
                if (!stepConfirm) {
                    if (firstPin.length < 4) {
                        firstPin += digit
                        if (firstPin.length == 4) {
                            stepConfirm = true
                        }
                    }
                } else {
                    if (confirmPin.length < 4) {
                        confirmPin += digit
                        if (confirmPin.length == 4) {
                            if (confirmPin == firstPin) {
                                onPinCreated(confirmPin)
                            } else {
                                localError = "PINs did not match. Try again."
                                firstPin = ""
                                confirmPin = ""
                                stepConfirm = false
                            }
                        }
                    }
                }
            },
            onBackspace = {
                localError = null
                if (stepConfirm) {
                    if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                    else {
                        stepConfirm = false
                        firstPin = firstPin.dropLast(1)
                    }
                } else if (firstPin.isNotEmpty()) {
                    firstPin = firstPin.dropLast(1)
                }
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (stepConfirm) {
            TextButton(
                onClick = {
                    stepConfirm = false
                    firstPin = ""
                    confirmPin = ""
                    localError = null
                },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(id = R.string.pin_start_over))
            }
        }
        TextButton(
            onClick = onSignOut,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("pin_sign_out_button")
        ) {
            Text(stringResource(id = R.string.sign_out_cta))
        }
    }
}

@Composable
fun EnterPinScreen(
    userDisplayName: String,
    attemptsLeft: Int,
    isVerifying: Boolean,
    error: String?,
    onPinSubmitted: (String) -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) {}
    var pin by remember { mutableStateOf("") }

    LaunchedEffect(error) {
        if (error != null) pin = ""
    }

    SecurityGateScaffold {
        SecurityHeroIcon(icon = Icons.Filled.Lock, tint = MaterialTheme.colorScheme.secondary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(
                id = R.string.pin_enter_title,
                userDisplayName.substringBefore(" ").ifBlank { "back" }
            ),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(id = R.string.pin_enter_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))
        PinDotsRow(filledCount = pin.length, isError = error != null)
        Spacer(modifier = Modifier.height(10.dp))
        when {
            isVerifying -> CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
            error != null -> Text(
                text = "$error ($attemptsLeft left)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            else -> Spacer(modifier = Modifier.height(20.dp))
        }
        Spacer(modifier = Modifier.height(20.dp))
        PinNumericKeypad(
            enabled = !isVerifying,
            onDigit = { digit ->
                if (pin.length < 4) {
                    pin += digit
                    if (pin.length == 4) {
                        val submitted = pin
                        onPinSubmitted(submitted)
                    }
                }
            },
            onBackspace = {
                if (pin.isNotEmpty()) pin = pin.dropLast(1)
            }
        )
        Spacer(modifier = Modifier.height(14.dp))
        TextButton(
            onClick = onSignOut,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("enter_pin_sign_out_button")
        ) {
            Text(stringResource(id = R.string.sign_out_cta))
        }
    }
}

@Composable
fun CaptchaChallengeScreen(
    code: String,
    attemptsLeft: Int,
    reason: String,
    error: String?,
    onRefresh: () -> Unit,
    onSubmit: (String) -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) {}
    var input by remember(code) { mutableStateOf("") }

    SecurityGateScaffold {
        SecurityHeroIcon(icon = Icons.Filled.Shield, tint = MaterialTheme.colorScheme.tertiary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(id = R.string.captcha_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DistortedCaptchaCanvas(
                    code = code,
                    modifier = Modifier
                        .weight(1f)
                        .height(74.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .testTag("captcha_canvas")
                )
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("captcha_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(id = R.string.cd_refresh_captcha),
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { if (it.length <= 8) input = it.uppercase(Locale.US) },
            label = { Text(stringResource(id = R.string.captcha_input_label)) },
            singleLine = true,
            isError = error != null,
            supportingText = {
                Text(
                    text = error ?: stringResource(id = R.string.captcha_attempts_left, attemptsLeft)
                )
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("captcha_input")
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = { onSubmit(input) },
            enabled = input.trim().length >= 4,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("captcha_verify_button")
        ) {
            Text(stringResource(id = R.string.captcha_verify_cta), fontWeight = FontWeight.Bold)
        }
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
private fun DistortedCaptchaCanvas(code: String, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.surfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val mist = MaterialTheme.colorScheme.onSurface
    val seed = remember(code) { code.hashCode() }

    Canvas(modifier = modifier.background(bg)) {
        val rng = Random(seed)
        val w = size.width
        val h = size.height
        val lineColors = listOf(primary.copy(alpha = 0.45f), secondary.copy(alpha = 0.45f), mist.copy(alpha = 0.25f))

        repeat(7) {
            drawLine(
                color = lineColors[it % lineColors.size],
                start = Offset(rng.nextFloat() * w * 0.25f, rng.nextFloat() * h),
                end = Offset(w * 0.75f + rng.nextFloat() * w * 0.25f, rng.nextFloat() * h),
                strokeWidth = 2.5f
            )
        }
        repeat(35) {
            drawCircle(
                color = lineColors[it % lineColors.size],
                radius = 2f + rng.nextFloat() * 2.5f,
                center = Offset(rng.nextFloat() * w, rng.nextFloat() * h)
            )
        }

        val charColors = listOf(mist.toArgb(), secondary.toArgb(), primary.toArgb())
        val step = w / (code.length + 1).coerceAtLeast(2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = (h * 0.56f).coerceIn(32f, 84f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        code.forEachIndexed { idx, ch ->
            paint.color = charColors[idx % charColors.size]
            val cx = step * (idx + 1)
            val cy = h * 0.64f + (rng.nextFloat() - 0.5f) * h * 0.22f
            val angle = (rng.nextFloat() - 0.5f) * 34f
            drawContext.canvas.nativeCanvas.save()
            drawContext.canvas.nativeCanvas.rotate(angle, cx, cy)
            drawContext.canvas.nativeCanvas.drawText(ch.toString(), cx, cy, paint)
            drawContext.canvas.nativeCanvas.restore()
        }
    }
}

@Composable
fun SecurityLockScreen(
    title: String,
    reason: String,
    reasons: List<String> = emptyList(),
    unlockAtMillis: Long? = null,
    onCooldownElapsed: () -> Unit = {},
    onSignOutAndWipe: () -> Unit,
    onSignOutOnly: () -> Unit
) {
    BackHandler(enabled = true) {}
    var remainingMs by remember(unlockAtMillis) {
        mutableLongStateOf(((unlockAtMillis ?: 0L) - System.currentTimeMillis()).coerceAtLeast(0L))
    }

    LaunchedEffect(unlockAtMillis) {
        if (unlockAtMillis != null) {
            while (true) {
                val left = (unlockAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                remainingMs = left
                if (left <= 0L) {
                    onCooldownElapsed()
                    break
                }
                delay(1_000L)
            }
        }
    }

    SecurityGateScaffold {
        SecurityHeroIcon(icon = Icons.Filled.GppBad, tint = MaterialTheme.colorScheme.error)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        Text(
            text = reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (unlockAtMillis != null && remainingMs > 0L) {
            Spacer(modifier = Modifier.height(14.dp))
            val totalSec = (remainingMs / 1000L).toInt()
            val mins = totalSec / 60
            val secs = totalSec % 60
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "Try again in %02d:%02d", mins, secs),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
        if (reasons.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    reasons.forEach { item ->
                        Text(
                            text = "• $item",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        OutlinedButton(
            onClick = onSignOutAndWipe,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("lock_wipe_sign_out_button")
        ) {
            Text(
                text = stringResource(id = R.string.security_lock_wipe_sign_out),
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            onClick = onSignOutOnly,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Text(stringResource(id = R.string.sign_out_cta))
        }
    }
}

@Composable
fun DevOptionsBlockedScreen(
    onRecheck: () -> Unit,
    onSwitchToDeveloper: () -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(enabled = true) {}
    val context = LocalContext.current

    SecurityGateScaffold {
        SecurityHeroIcon(icon = Icons.Filled.DeveloperMode, tint = MaterialTheme.colorScheme.tertiary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(id = R.string.dev_options_blocked_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(id = R.string.dev_options_blocked_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                val opened = runCatching { context.startActivity(intent) }.isSuccess
                if (!opened) {
                    runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("open_dev_settings_button")
        ) {
            Text(stringResource(id = R.string.dev_options_open_settings), fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRecheck,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("recheck_dev_options_button")
        ) {
            Text(stringResource(id = R.string.dev_options_recheck_cta))
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onSwitchToDeveloper,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("switch_to_developer_path_button")
        ) {
            Text(stringResource(id = R.string.dev_options_switch_developer_cta))
        }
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
internal fun SecurityGateScaffold(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        RoyalPurple.copy(alpha = 0.16f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            content()
        }
    }
}

@Composable
internal fun SecurityHeroIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        shape = CircleShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
        modifier = Modifier.size(68.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun PinDotsRow(filledCount: Int, isError: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(4) { index ->
            val filled = index < filledCount
            val dotColor = when {
                isError -> MaterialTheme.colorScheme.error
                filled -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            Surface(
                color = dotColor,
                shape = CircleShape,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.size(18.dp)
            ) {}
        }
    }
}

@Composable
private fun PinNumericKeypad(
    enabled: Boolean,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "BACK")
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                row.forEach { key ->
                    when (key) {
                        "" -> Spacer(modifier = Modifier.size(68.dp))
                        "BACK" -> Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .clickable(enabled = enabled, onClick = onBackspace)
                                .testTag("pin_key_backspace")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = stringResource(id = R.string.cd_pin_backspace),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        else -> Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .clickable(enabled = enabled) { onDigit(key) }
                                .testTag("pin_key_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
