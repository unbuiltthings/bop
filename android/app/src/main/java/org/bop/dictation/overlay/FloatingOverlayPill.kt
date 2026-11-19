package org.bop.dictation.overlay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import org.bop.dictation.ui.design.*

enum class DictationState {
    IDLE,
    RECORDING,
    TRANSCRIBING,
    SUCCESS
}

private val LabelWidth = 68.dp

/**
 * Compact Bop control with separate, accessible dictate and dismiss actions.
 */
@Composable
fun FloatingOverlayPill(
    state: DictationState,
    amplitude: Float,
    onMicClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceBorderColor by animateColorAsState(
        targetValue = when (state) {
            DictationState.IDLE -> LiquidGlassColors.BorderPrimary
            DictationState.RECORDING -> LiquidGlassColors.AccentError.copy(alpha = 0.72f)
            DictationState.TRANSCRIBING -> LiquidGlassColors.AccentInfo.copy(alpha = 0.72f)
            DictationState.SUCCESS -> LiquidGlassColors.AccentSuccess.copy(alpha = 0.8f)
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "borderColor"
    )

    val containerBg by animateColorAsState(
        targetValue = when (state) {
            DictationState.IDLE -> LiquidGlassColors.FrostedGlassPillBackground
            DictationState.RECORDING -> LiquidGlassColors.FrostedGlassPillBackground.copy(alpha = 0.95f)
            DictationState.TRANSCRIBING -> LiquidGlassColors.FrostedGlassPillBackground.copy(alpha = 0.95f)
            DictationState.SUCCESS -> LiquidGlassColors.FrostedGlassPillBackground
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "containerBg"
    )

    val actionBg by animateColorAsState(
        targetValue = when (state) {
            DictationState.IDLE -> LiquidGlassColors.AccentPrimary
            DictationState.RECORDING -> LiquidGlassColors.AccentError
            DictationState.TRANSCRIBING -> LiquidGlassColors.AccentInfo.copy(alpha = 0.25f)
            DictationState.SUCCESS -> LiquidGlassColors.AccentSuccess.copy(alpha = 0.25f)
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "actionBg"
    )

    val actionIconColor by animateColorAsState(
        targetValue = when (state) {
            DictationState.IDLE -> LiquidGlassColors.AccentPrimaryOn
            DictationState.RECORDING -> LiquidGlassColors.AccentErrorOn
            DictationState.TRANSCRIBING -> LiquidGlassColors.AccentInfo
            DictationState.SUCCESS -> LiquidGlassColors.AccentSuccess
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "actionIconColor"
    )

    val labelText by animateColorAsState(
        targetValue = when (state) {
            DictationState.IDLE -> LiquidGlassColors.OnGlassPrimary
            DictationState.RECORDING -> LiquidGlassColors.AccentError
            DictationState.TRANSCRIBING -> LiquidGlassColors.AccentInfo
            DictationState.SUCCESS -> LiquidGlassColors.AccentSuccess
        },
        animationSpec = tween(150, easing = FastOutSlowInEasing),
        label = "labelText"
    )

    val pillBorder = if (state == DictationState.IDLE) {
        BorderStroke(0.85.dp, LiquidGlassColors.SpecularBorderBrush)
    } else {
        BorderStroke(1.dp, surfaceBorderColor)
    }

    Surface(
        shape = RoundedCornerShape(30.dp),
        color = containerBg,
        border = pillBorder,
        shadowElevation = 14.dp,
        modifier = modifier
            .wrapContentSize()
            .padding(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onMicClick,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(actionBg)
                    .glassPressable()
            ) {
                when (state) {
                    DictationState.IDLE -> {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Start dictation",
                            tint = actionIconColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    DictationState.RECORDING -> {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop dictation",
                            tint = actionIconColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    DictationState.TRANSCRIBING -> {
                        CircularProgressIndicator(
                            color = actionIconColor,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp),
                            trackColor = actionIconColor.copy(alpha = 0.15f)
                        )
                    }
                    DictationState.SUCCESS -> {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Dictation complete",
                            tint = actionIconColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            // Fixed-width label slot: waveform while recording, short status text otherwise
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(LabelWidth)
                    .height(30.dp)
            ) {
                if (state == DictationState.RECORDING) {
                    GlassWaveformBars(
                        amplitude = amplitude,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp),
                        barCount = 5,
                        barWidth = 3.5.dp,
                        maxHeight = 28.dp,
                        color = LiquidGlassColors.AccentPrimary
                    )
                } else {
                    Text(
                        text = when (state) {
                            DictationState.IDLE -> "Dictate"
                            DictationState.TRANSCRIBING -> "Working"
                            DictationState.SUCCESS -> "Done"
                            DictationState.RECORDING -> "" // handled above
                        },
                        color = labelText,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        letterSpacing = 0.02.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.width(3.dp))
            Box(
                modifier = Modifier
                    .width(0.5.dp)
                    .height(24.dp)
                    .background(LiquidGlassColors.BorderSecondary.copy(alpha = 0.4f))
            )
            Spacer(modifier = Modifier.width(5.dp))
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .glassPressable()
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Hide floating mic",
                    tint = LiquidGlassColors.OnGlassSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun GlassWaveformBars(
    amplitude: Float,
    modifier: Modifier = Modifier,
    barCount: Int = 5,
    barWidth: Dp = 3.5.dp,
    maxHeight: Dp = 26.dp,
    color: Color = LiquidGlassColors.AccentPrimary
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        modifier = modifier
    ) {
        (0 until barCount).forEach { index ->
            val multiplier = when (index % 5) {
                0 -> 0.9f
                1 -> 1.4f
                2 -> 1.8f
                3 -> 1.3f
                else -> 0.8f
            }

            val targetHeight = (amplitude.coerceIn(0f, 1f) * maxHeight.value * 3f * multiplier)
                .coerceIn(4f, maxHeight.value)
            val animatedHeight by animateFloatAsState(
                targetValue = targetHeight,
                animationSpec = tween(100, easing = FastOutSlowInEasing),
                label = "waveBar"
            )
            val barScaleY = (animatedHeight / maxHeight.value).coerceIn(4f / maxHeight.value, 1f)

            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height(maxHeight)
                    .graphicsLayer(scaleY = barScaleY)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color.copy(alpha = 0.9f))
            )
        }
    }
}
