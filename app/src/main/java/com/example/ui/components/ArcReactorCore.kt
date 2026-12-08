package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.CriticalCrimson
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.PlasmaAzure
import com.example.ui.theme.ReactorCyan
import com.example.ui.theme.TacticalAmber
import com.example.viewmodel.CoreVisualState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArcReactorCore(
    visualState: CoreVisualState,
    amplitude: Float,
    statusLabel: String,
    modeSubtitle: String,
    onCoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    coreSize: Dp = 236.dp
) {
    val accentColor by animateColorAsState(
        targetValue = when (visualState) {
            CoreVisualState.STANDBY -> ReactorCyan
            CoreVisualState.LISTENING -> EmeraldOnline
            CoreVisualState.THINKING -> PlasmaAzure
            CoreVisualState.SPEAKING -> ReactorCyan
            CoreVisualState.LIVE_CONNECTING -> TacticalAmber
            CoreVisualState.LIVE_ACTIVE -> EmeraldOnline
            CoreVisualState.AWAITING_AUTH -> TacticalAmber
            CoreVisualState.ERROR -> CriticalCrimson
        },
        animationSpec = tween(320),
        label = "coreAccentColor"
    )

    val smoothAmp by animateFloatAsState(
        targetValue = amplitude.coerceIn(0.05f, 1f),
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 260f),
        label = "coreAmplitude"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "arcReactorMotion")
    val outerAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (visualState == CoreVisualState.THINKING || visualState == CoreVisualState.LIVE_ACTIVE) 5000 else 14000,
                easing = LinearEasing
            )
        ),
        label = "outerRotation"
    )
    val innerAngle by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (visualState == CoreVisualState.LISTENING || visualState == CoreVisualState.LIVE_ACTIVE) 3600 else 9500,
                easing = LinearEasing
            )
        ),
        label = "innerRotation"
    )
    val breathe by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "coreBreathe"
    )

    val coreCd = stringResource(R.string.cd_arc_core)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(coreSize)
                .clip(CircleShape)
                .semantics { contentDescription = coreCd }
                .testTag("arc_reactor_core_button")
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = accentColor),
                    role = Role.Button,
                    onClick = onCoreClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f

                // Atmospheric radial bloom
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.24f + smoothAmp * 0.16f),
                            accentColor.copy(alpha = 0.06f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = maxR
                    ),
                    radius = maxR,
                    center = center
                )

                // Reactive outer voice pulse ring
                val pulseRadius = maxR * (0.86f + smoothAmp * 0.10f)
                drawCircle(
                    color = accentColor.copy(alpha = 0.18f + smoothAmp * 0.32f),
                    radius = pulseRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )

                // Segmented outer holographic telemetry arcs
                val outerArcRadius = maxR * 0.80f
                val outerTopLeft = Offset(center.x - outerArcRadius, center.y - outerArcRadius)
                val outerArcSize = Size(outerArcRadius * 2f, outerArcRadius * 2f)
                for (i in 0 until 4) {
                    drawArc(
                        color = accentColor.copy(alpha = 0.78f),
                        startAngle = outerAngle + i * 90f,
                        sweepAngle = 54f,
                        useCenter = false,
                        topLeft = outerTopLeft,
                        size = outerArcSize,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Precision degree tick marks around middle perimeter
                val tickInner = maxR * 0.68f
                val tickOuter = maxR * 0.73f
                for (deg in 0 until 360 step 12) {
                    val rad = (deg + outerAngle * 0.3f) * PI / 180.0
                    val isMajor = deg % 36 == 0
                    val start = Offset(
                        center.x + (tickInner * cos(rad)).toFloat(),
                        center.y + (tickInner * sin(rad)).toFloat()
                    )
                    val end = Offset(
                        center.x + ((if (isMajor) tickOuter + 4.dp.toPx() else tickOuter) * cos(rad)).toFloat(),
                        center.y + ((if (isMajor) tickOuter + 4.dp.toPx() else tickOuter) * sin(rad)).toFloat()
                    )
                    drawLine(
                        color = accentColor.copy(alpha = if (isMajor) 0.72f else 0.28f),
                        start = start,
                        end = end,
                        strokeWidth = if (isMajor) 2.dp.toPx() else 1.dp.toPx()
                    )
                }

                // Counter-rotating inner tactical ring
                val midRadius = maxR * 0.58f
                val midTopLeft = Offset(center.x - midRadius, center.y - midRadius)
                val midArcSize = Size(midRadius * 2f, midRadius * 2f)
                for (i in 0 until 3) {
                    drawArc(
                        color = PlasmaAzure.copy(alpha = 0.85f),
                        startAngle = innerAngle + i * 120f,
                        sweepAngle = 72f,
                        useCenter = false,
                        topLeft = midTopLeft,
                        size = midArcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Audio-reactive inner harmonic core ring
                val coreRadius = maxR * 0.39f * breathe
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.42f + smoothAmp * 0.25f),
                            accentColor.copy(alpha = 0.12f),
                            Color(0xFF061529)
                        ),
                        center = center,
                        radius = coreRadius
                    ),
                    radius = coreRadius,
                    center = center
                )
                drawCircle(
                    color = accentColor,
                    radius = coreRadius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Center interactive emblem
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val icon = when (visualState) {
                    CoreVisualState.LIVE_ACTIVE, CoreVisualState.LIVE_CONNECTING -> Icons.Default.Waves
                    CoreVisualState.LISTENING, CoreVisualState.SPEAKING -> Icons.Default.GraphicEq
                    CoreVisualState.AWAITING_AUTH -> Icons.Default.Security
                    else -> Icons.Default.Mic
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (visualState == CoreVisualState.LIVE_ACTIVE || visualState == CoreVisualState.LISTENING) {
                        "TAP STOP"
                    } else {
                        "ENGAGE"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelLarge,
            color = accentColor
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = modeSubtitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
