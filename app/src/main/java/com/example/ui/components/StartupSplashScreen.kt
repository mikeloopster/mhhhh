package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LuxuryEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
fun StartupSplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = MaterialTheme.colorScheme.background
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentColor = MaterialTheme.colorScheme.secondary
    val outlineColor = MaterialTheme.colorScheme.outline
    val onBgColor = MaterialTheme.colorScheme.onBackground
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    val auraAlpha = remember { Animatable(0f) }
    val tileScale = remember { Animatable(0.88f) }
    val tileAlpha = remember { Animatable(0f) }
    val arcSweep = remember { Animatable(0f) }
    val sheenSweep = remember { Animatable(-0.6f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val wordmarkOffsetY = remember { Animatable(12f) }
    val letterSpacing = remember { Animatable(8f) }
    val pillAlpha = remember { Animatable(0f) }
    val progress = remember { Animatable(0f) }

    val ambientLoop = rememberInfiniteTransition(label = "splash_aura_breath")
    val auraBreath by ambientLoop.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aura_breath"
    )

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect

        launch {
            auraAlpha.animateTo(1f, animationSpec = tween(480, easing = LuxuryEase))
        }
        launch {
            tileAlpha.animateTo(1f, animationSpec = tween(400, easing = LuxuryEase))
        }
        launch {
            tileScale.animateTo(1f, animationSpec = tween(680, easing = LuxuryEase))
        }
        launch {
            delay(80)
            arcSweep.animateTo(360f, animationSpec = tween(820, easing = LuxuryEase))
        }
        launch {
            delay(360)
            sheenSweep.animateTo(1.6f, animationSpec = tween(620, easing = FastOutSlowInEasing))
        }
        launch {
            delay(260)
            wordmarkAlpha.animateTo(1f, animationSpec = tween(460, easing = LuxuryEase))
        }
        launch {
            delay(260)
            wordmarkOffsetY.animateTo(0f, animationSpec = tween(520, easing = LuxuryEase))
        }
        launch {
            delay(260)
            letterSpacing.animateTo(2.8f, animationSpec = tween(620, easing = LuxuryEase))
        }
        launch {
            delay(440)
            pillAlpha.animateTo(1f, animationSpec = tween(400, easing = LuxuryEase))
        }
        launch {
            delay(100)
            progress.animateTo(1f, animationSpec = tween(1150, easing = LuxuryEase))
        }

        delay(1380)
        onFinished()
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(340, easing = FastOutSlowInEasing)),
        modifier = modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("startup_splash_overlay")
        ) {
            // Soft breathing obsidian + emerald ambient glow
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(auraAlpha.value)
            ) {
                val glowCenter = Offset(size.width / 2f, size.height * 0.44f)
                val glowRadius = size.minDimension * 0.56f * auraBreath
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.22f),
                            accentColor.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = glowCenter,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = glowCenter
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // Minimal hairline circular arc + sculpted monogram tile
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(144.dp)
                        .graphicsLayer {
                            scaleX = tileScale.value
                            scaleY = tileScale.value
                            alpha = tileAlpha.value
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val inset = 6.dp.toPx()
                        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                        val strokePx = 1.4.dp.toPx()

                        // Subtle base ring
                        drawArc(
                            color = outlineColor.copy(alpha = 0.42f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx)
                        )

                        // Refined emerald hairline sweep
                        if (arcSweep.value > 0f) {
                            drawArc(
                                brush = Brush.sweepGradient(
                                    colors = listOf(
                                        primaryColor.copy(alpha = 0.25f),
                                        accentColor.copy(alpha = 0.9f),
                                        primaryColor.copy(alpha = 0.85f),
                                        primaryColor.copy(alpha = 0.25f)
                                    ),
                                    center = center
                                ),
                                startAngle = -90f,
                                sweepAngle = arcSweep.value,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                        }
                    }

                    Surface(
                        color = bgColor,
                        shape = RoundedCornerShape(26.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.45f),
                                    outlineColor.copy(alpha = 0.7f),
                                    primaryColor.copy(alpha = 0.35f)
                                )
                            )
                        ),
                        modifier = Modifier.size(96.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(25.dp))
                                .background(bgColor)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_xmarkets_logo),
                                contentDescription = stringResource(id = R.string.app_name),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )

                            val sheen = sheenSweep.value
                            if (sheen in -0.4f..1.4f) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val band = size.width * 0.42f
                                    val x = -band + (size.width + band * 2f) * sheen
                                    drawRect(
                                        brush = Brush.linearGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                onBgColor.copy(alpha = 0.20f),
                                                accentColor.copy(alpha = 0.08f),
                                                Color.Transparent
                                            ),
                                            start = Offset(x, 0f),
                                            end = Offset(x + band, size.height)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.graphicsLayer {
                        alpha = wordmarkAlpha.value
                        translationY = wordmarkOffsetY.value.dp.toPx()
                    }
                ) {
                    Text(
                        text = stringResource(id = R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge.copy(
                            letterSpacing = letterSpacing.value.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = onBgColor,
                        textAlign = TextAlign.Center
                    )

                    Surface(
                        color = primaryColor.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(50.dp),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.22f)),
                        modifier = Modifier.alpha(pillAlpha.value)
                    ) {
                        Text(
                            text = stringResource(id = R.string.splash_brand_pill),
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 1.6.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = primaryColor,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Ultra-thin precision emerald progress bar
                Box(
                    modifier = Modifier
                        .width(156.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(outlineColor.copy(alpha = 0.55f))
                        .alpha(tileAlpha.value)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(50.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(primaryColor, accentColor)
                                )
                            )
                    )
                }
            }

            Text(
                text = stringResource(id = R.string.startup_signature),
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                color = mutedColor.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 28.dp)
                    .alpha(pillAlpha.value)
            )
        }
    }
}
