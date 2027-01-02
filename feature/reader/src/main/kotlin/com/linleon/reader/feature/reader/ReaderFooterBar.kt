package com.linleon.reader.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.linleon.reader.model.ReaderSettings

internal const val READER_FOOTER_HEIGHT_DP = 28f
internal const val READER_FOOTER_WITH_BAR_HEIGHT_DP = 36f
internal const val READER_MINI_PLAYER_RESERVE_HEIGHT_DP = 64f

internal enum class ReaderFooterPageIndexIndicator {
    NONE,
    CIRCULAR_PROGRESS,
}

internal fun computeReaderFooterReservePx(
    settings: ReaderSettings,
    focusModeEnabled: Boolean,
    isTtsPlayerActive: Boolean,
    density: Density,
): Float {
    val footerReserveDp =
        when {
            isTtsPlayerActive -> READER_MINI_PLAYER_RESERVE_HEIGHT_DP
            settings.showFooterProgressBar || settings.showFooterChapterProgressBar ->
                READER_FOOTER_WITH_BAR_HEIGHT_DP
            else -> READER_FOOTER_HEIGHT_DP
        }
    return if ((settings.showFooterBar || isTtsPlayerActive) && !focusModeEnabled) {
        with(density) { footerReserveDp.dp.toPx() }
    } else {
        0f
    }
}

@Composable
internal fun ReaderFooterBar(
    chapterTitle: String,
    rightLabel: String,
    batteryPercent: Int?,
    textColor: Color,
    showProgressBar: Boolean,
    showSeparator: Boolean,
    progression: Double,
    modifier: Modifier = Modifier,
    pageIndexIndicator: ReaderFooterPageIndexIndicator = ReaderFooterPageIndexIndicator.NONE,
    pageIndexProgress: Float = 0f,
    onPageIndexClick: (() -> Unit)? = null,
) {
    if (chapterTitle.isBlank() && rightLabel.isBlank() && batteryPercent == null && !showProgressBar && !showSeparator) {
        return
    }
    val subtleColor = remember(textColor) { textColor.copy(alpha = 0.55f) }
    val trackColor = remember(textColor) { textColor.copy(alpha = 0.14f) }
    val fillColor = remember(textColor) { textColor.copy(alpha = 0.45f) }
    val separatorColor = remember(textColor) { textColor.copy(alpha = 0.16f) }
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showSeparator) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(0.75.dp)
                        .background(separatorColor),
            )
        }
        if (showProgressBar) {
            val fraction = progression.toFloat().coerceIn(0f, 1f)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(trackColor, RoundedCornerShape(999.dp)),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth(fraction.coerceAtLeast(0.005f))
                            .background(fillColor, RoundedCornerShape(999.dp))
                            .padding(vertical = 1.dp),
                )
            }
        }
        if (chapterTitle.isNotBlank() || rightLabel.isNotBlank() || batteryPercent != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = chapterTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = subtleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                if (rightLabel.isNotBlank() || batteryPercent != null || pageIndexIndicator != ReaderFooterPageIndexIndicator.NONE) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (pageIndexIndicator == ReaderFooterPageIndexIndicator.CIRCULAR_PROGRESS) {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(CircleShape)
                                        .then(
                                            if (onPageIndexClick != null) {
                                                Modifier.clickable(onClick = onPageIndexClick)
                                            } else {
                                                Modifier
                                            },
                                        ).padding(horizontal = 4.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    progress = { pageIndexProgress.coerceIn(0.05f, 1f) },
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.6.dp,
                                    color = fillColor,
                                    trackColor = trackColor,
                                )
                            }
                        }
                        if (batteryPercent != null) {
                            BatteryLevelIcon(percent = batteryPercent, tint = subtleColor)
                        }
                        if (rightLabel.isNotBlank()) {
                            Text(
                                text = rightLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = subtleColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun buildReaderFooterMetricText(
    showProgress: Boolean,
    showPageNumber: Boolean,
    progression: Double,
    pageOrLineLabel: String,
    clockLabel: String = "",
): String =
    buildList {
        if (showPageNumber && pageOrLineLabel.isNotBlank()) {
            add(pageOrLineLabel)
        }
        if (showProgress) {
            add("%.1f%%".format((progression * 100.0).coerceIn(0.0, 100.0)))
        }
        if (clockLabel.isNotBlank()) {
            add(clockLabel)
        }
    }.joinToString(" · ")
