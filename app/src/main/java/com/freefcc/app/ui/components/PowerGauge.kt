package com.freefcc.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefcc.app.ui.theme.Cyan
import com.freefcc.app.ui.theme.Green
import com.freefcc.app.ui.theme.TextPrimary

@Composable
fun FccPowerRingGauge(
    isFccEnabled: Boolean,
    modifier: Modifier = Modifier,
    fccOutcome: String = "",
    regionReadback: String = ""
) {
    val ringColor = if (isFccEnabled) Green else Cyan
    val infiniteTransition = if (isFccEnabled) {
        rememberInfiniteTransition(label = "powerRingTransition")
    } else {
        null
    }
    val rotationState = infiniteTransition?.animateFloat(
        initialValue = -90f,
        targetValue = 270f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringRotation"
    )
    val pulseAlphaState = infiniteTransition?.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringPulse"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Canvas(modifier = Modifier.size(100.dp)) {
            val strokeWidth = 4.dp.toPx() // Apple Watch style thin stroke
            val radius = (size.minDimension - strokeWidth) / 2
            val centerOffset = Offset(size.width / 2, size.height / 2)
            val currentRotation = rotationState?.value ?: -90f
            val currentPulseAlpha = pulseAlphaState?.value ?: 0.75f

            // Background subtle track
            drawCircle(
                color = Color.White.copy(alpha = 0.05f),
                radius = radius,
                style = Stroke(width = strokeWidth)
            )

            rotate(degrees = if (isFccEnabled) currentRotation else -90f, pivot = centerOffset) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(
                            ringColor.copy(alpha = 0.0f),
                            ringColor.copy(alpha = currentPulseAlpha),
                            ringColor.copy(alpha = 0.0f)
                        )
                    ),
                    startAngle = 0f,
                    sweepAngle = if (isFccEnabled) 360f else 280f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = if (isFccEnabled) Icons.Filled.Bolt else Icons.Filled.CellTower,
                contentDescription = null,
                tint = ringColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    isFccEnabled && fccOutcome == "verified" && regionReadback.isNotEmpty() -> "FCC · $regionReadback"
                    isFccEnabled && fccOutcome == "verified" -> "FCC OK"
                    isFccEnabled -> "FCC?"
                    else -> "--"
                },
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
            Text(
                // No dBm claim here: the app cannot measure RF power or
                // confirm the radio region without a matching readback.
                text = when {
                    isFccEnabled && fccOutcome == "verified" -> "region verified"
                    isFccEnabled -> "frames sent; unverified"
                    else -> "RF mode unknown"
                },
                color = ringColor.copy(alpha = 0.8f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
