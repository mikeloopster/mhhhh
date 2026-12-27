package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Minimal architectural XMARKETS brand mark rendered on an obsidian tile
 * with a refined hairline emerald rim and occasional soft glass sheen.
 */
@Composable
fun XmarketsBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    cornerRadius: Dp = 12.dp,
    borderWidth: Dp = 1.dp,
    animated: Boolean = true,
    showAmbientGlow: Boolean = false,
    contentDescription: String? = stringResource(id = R.string.app_name)
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentColor = MaterialTheme.colorScheme.secondary
    val surfaceBg = MaterialTheme.colorScheme.background
    val onAccentMist = MaterialTheme.colorScheme.onBackground

    val sheenProgress by if (animated) {
        val infiniteTransition = rememberInfiniteTransition(label = "brand_mark_sheen")
        infiniteTransition.animateFloat(
            initialValue = -1.2f,
            targetValue = 2.4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, delayMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sheen_progress"
        )
    } else {
        remember { mutableFloatStateOf(-1.2f) }
    }

    val outerShape = RoundedCornerShape(cornerRadius)
    val innerRadius = (cornerRadius - borderWidth).coerceAtLeast(2.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size)
    ) {
        if (showAmbientGlow) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primaryColor.copy(alpha = 0.28f),
                            accentColor.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = this.size.minDimension * 0.78f
                    ),
                    radius = this.size.minDimension * 0.78f,
                    center = center
                )
            }
        }

        Surface(
            color = surfaceBg,
            shape = outerShape,
            border = BorderStroke(
                width = borderWidth,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.55f),
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.75f),
                        primaryColor.copy(alpha = 0.45f)
                    )
                )
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(borderWidth)
                    .clip(RoundedCornerShape(innerRadius))
                    .background(surfaceBg)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_xmarkets_logo),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (animated && sheenProgress in -0.35f..1.35f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val bandWidth = this.size.width * 0.40f
                        val travel = this.size.width + bandWidth * 2f
                        val startX = -bandWidth + travel * sheenProgress
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    onAccentMist.copy(alpha = 0.16f),
                                    Color.Transparent
                                ),
                                start = Offset(startX, 0f),
                                end = Offset(startX + bandWidth, this.size.height)
                            )
                        )
                    }
                }
            }
        }
    }
}
