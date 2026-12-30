package com.linleon.reader.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.R
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import kotlin.math.roundToInt

/**
 * Unified App Store–style download control used across Dictionary Management,
 * Local AI Models, Offline TTS Voice Packs, and Remote Sources.
 *
 * At rest, renders a compact tinted pill button (`↓ Download`). When downloading,
 * smoothly morphs into a circular progress ring (with a centered stop square when
 * [onCancel] is provided) paired with the percentage or phase label on the side.
 */
@Composable
fun QuietDownloadButton(
    isDownloading: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    chrome: QuietChromeTokens = rememberMaterialQuietChrome(),
    label: String = stringResource(R.string.dict_catalog_download),
    statusLabel: String? = null,
    indeterminate: Boolean = progress == null || progress <= 0f,
    enabled: Boolean = true,
    onCancel: (() -> Unit)? = null,
    cancelContentDescription: String = stringResource(R.string.action_cancel),
) {
    Box(
        modifier =
            modifier.animateContentSize(
                animationSpec =
                    spring(
                        dampingRatio = 0.82f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
            ),
        contentAlignment = Alignment.CenterEnd,
    ) {
        AnimatedContent(
            targetState = isDownloading,
            transitionSpec = {
                (
                    fadeIn(tween(durationMillis = 180)) +
                        scaleIn(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            initialScale = 0.84f,
                        )
                ) togetherWith
                    (
                        fadeOut(tween(durationMillis = 120)) +
                            scaleOut(
                                animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                                targetScale = 0.84f,
                            )
                    ) using SizeTransform(clip = false)
            },
            label = "quiet_download_button_morph",
        ) { downloading ->
            if (!downloading) {
                Surface(
                    onClick = onClick,
                    enabled = enabled,
                    shape = CircleShape,
                    color = chrome.accentSoft,
                    modifier =
                        Modifier
                            .height(CONTROL_HEIGHT_DP.dp)
                            .alpha(if (enabled) 1f else DISABLED_ALPHA),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        QuietDownloadGlyph(color = chrome.accent)
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.accent,
                            maxLines = 1,
                        )
                    }
                }
            } else {
                val sideText =
                    statusLabel ?: progress?.let { frac ->
                        "${(frac.coerceIn(0f, 1f) * 100f).roundToInt()}%"
                    }
                Row(
                    modifier = Modifier.height(CONTROL_HEIGHT_DP.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!sideText.isNullOrBlank()) {
                        Text(
                            text = sideText,
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = chrome.accent,
                            maxLines = 1,
                        )
                    }
                    QuietCircularDownloadRing(
                        progress = progress,
                        indeterminate = indeterminate,
                        accentColor = chrome.accent,
                        trackColor = chrome.accentSoft,
                        showStopSquare = onCancel != null,
                        onClick = onCancel,
                        contentDescription = if (onCancel != null) cancelContentDescription else null,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuietCircularDownloadRing(
    progress: Float?,
    indeterminate: Boolean,
    accentColor: Color,
    trackColor: Color,
    showStopSquare: Boolean,
    onClick: (() -> Unit)?,
    contentDescription: String?,
) {
    val clampedProgress = (progress ?: 0f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "quiet_download_ring_progress",
    )
    val infiniteTransition = rememberInfiniteTransition(label = "quiet_download_ring_spin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "quiet_download_ring_angle",
    )

    val clickModifier =
        if (onClick != null) {
            Modifier
                .clip(CircleShape)
                .clickable(
                    role = Role.Button,
                    onClickLabel = contentDescription,
                    onClick = onClick,
                ).semantics {
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                }
        } else {
            Modifier
        }

    Box(
        modifier =
            Modifier
                .size(CONTROL_HEIGHT_DP.dp)
                .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(RING_DIAMETER_DP.dp)) {
            val strokePx = RING_STROKE_DP.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            // Track ring
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Active progress or spinning indeterminate arc
            if (indeterminate) {
                drawArc(
                    color = accentColor,
                    startAngle = spinAngle - 90f,
                    sweepAngle = INDETERMINATE_SWEEP_DEG,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            } else {
                val sweep = (animatedProgress * 360f).coerceAtLeast(MIN_DETERMINATE_SWEEP_DEG)
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }

            // Centered App Store–style stop square when cancellable
            if (showStopSquare) {
                val stopSize = STOP_SQUARE_DP.dp.toPx()
                val stopOffset = Offset((size.width - stopSize) / 2f, (size.height - stopSize) / 2f)
                val radius = STOP_SQUARE_CORNER_DP.dp.toPx()
                drawRoundRect(
                    color = accentColor,
                    topLeft = stopOffset,
                    size = Size(stopSize, stopSize),
                    cornerRadius = CornerRadius(radius, radius),
                )
            }
        }
    }
}

@Composable
private fun QuietDownloadGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(14.dp)) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        val cx = w / 2f

        // Vertical arrow shaft
        drawLine(
            color = color,
            start = Offset(cx, h * 0.14f),
            end = Offset(cx, h * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // Left & right arrowhead wings
        drawLine(
            color = color,
            start = Offset(cx - w * 0.24f, h * 0.44f),
            end = Offset(cx, h * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(cx + w * 0.24f, h * 0.44f),
            end = Offset(cx, h * 0.68f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        // Bottom tray line
        drawLine(
            color = color,
            start = Offset(w * 0.16f, h * 0.86f),
            end = Offset(w * 0.84f, h * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private const val CONTROL_HEIGHT_DP = 32
private const val RING_DIAMETER_DP = 28
private const val RING_STROKE_DP = 2.5f
private const val STOP_SQUARE_DP = 8
private const val STOP_SQUARE_CORNER_DP = 2
private const val INDETERMINATE_SWEEP_DEG = 250f
private const val MIN_DETERMINATE_SWEEP_DEG = 10f
private const val DISABLED_ALPHA = 0.42f
