package com.linleon.reader.feature.reader.pagination

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.linleon.reader.core.ui.components.QuietMaterialRole
import com.linleon.reader.core.ui.components.QuietModalDialog
import com.linleon.reader.core.ui.components.adaptedForQuietGlass
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.PaginationLiveProgress
import com.linleon.reader.core.ui.R as UiR

/**
 * Compact modal showing live background pagination engine activity when the user taps the footer
 * circular progress ring: overall chapter progress, currently active chapter & intra-chapter
 * progress, cached chapter reuse, indexed page count, and any skipped chapters.
 */
@Composable
internal fun PaginationStatusDialog(
    progress: PaginationLiveProgress,
    activeChapterTitle: String,
    onDismiss: () -> Unit,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    QuietModalDialog(
        onDismissRequest = onDismiss,
        chrome = chrome,
        role = QuietMaterialRole.MODAL_DIALOG,
        shape = RoundedCornerShape(22.dp),
        maxHeight = 420.dp,
    ) {
        val adapted = chrome.adaptedForQuietGlass()
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(UiR.string.pagination_status_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = adapted.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Lucide.X,
                        contentDescription = stringResource(UiR.string.action_done),
                        tint = adapted.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val statusLabel =
                    when {
                        progress.isComplete -> stringResource(UiR.string.pagination_status_complete)
                        progress.isYielded -> stringResource(UiR.string.pagination_status_paused)
                        progress.isRunning -> stringResource(UiR.string.pagination_status_indexing)
                        else -> stringResource(UiR.string.pagination_status_stopped)
                    }
                StatusKeyValueRow(
                    label = stringResource(UiR.string.pagination_status_state_label),
                    value = statusLabel,
                    ink = adapted.ink,
                    muted = adapted.inkMuted,
                )

                // Overall chapter progress bar
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val overallPercent = (progress.overallFraction * 100f).toInt().coerceIn(0, 100)
                    StatusKeyValueRow(
                        label = stringResource(UiR.string.pagination_status_chapters_label),
                        value = "${progress.completedChapters} / ${progress.totalChapters} ($overallPercent%)",
                        ink = adapted.ink,
                        muted = adapted.inkMuted,
                    )
                    ProgressTrackBar(
                        fraction = progress.overallFraction,
                        trackColor = adapted.groupBg,
                        fillColor = adapted.accent,
                    )
                }

                // Active chapter intra-chapter progress
                if (progress.activeChapterIndex >= 0 && progress.isRunning) {
                    val displayChapter =
                        if (activeChapterTitle.isNotBlank()) {
                            activeChapterTitle
                        } else {
                            stringResource(UiR.string.pagination_status_chapter_number, progress.activeChapterIndex + 1)
                        }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusKeyValueRow(
                            label = stringResource(UiR.string.pagination_status_active_chapter_label),
                            value = displayChapter,
                            ink = adapted.ink,
                            muted = adapted.inkMuted,
                        )
                        if (progress.activeChapterBlocksTotal > 0) {
                            val chPct = (progress.activeChapterFraction * 100f).toInt().coerceIn(0, 100)
                            StatusKeyValueRow(
                                label = stringResource(UiR.string.pagination_status_active_progress_label),
                                value =
                                    stringResource(
                                        UiR.string.pagination_status_active_chapter_detail,
                                        progress.activeChapterPagesSoFar,
                                        chPct,
                                    ),
                                ink = adapted.ink,
                                muted = adapted.inkMuted,
                            )
                            ProgressTrackBar(
                                fraction = progress.activeChapterFraction,
                                trackColor = adapted.groupBg,
                                fillColor = adapted.accent.copy(alpha = 0.78f),
                            )
                        }
                    }
                }

                StatusKeyValueRow(
                    label = stringResource(UiR.string.pagination_status_pages_label),
                    value = progress.indexedPagesTotal.toString(),
                    ink = adapted.ink,
                    muted = adapted.inkMuted,
                )

                if (progress.cachedChaptersOnStart > 0) {
                    StatusKeyValueRow(
                        label = stringResource(UiR.string.pagination_status_cached_label),
                        value = progress.cachedChaptersOnStart.toString(),
                        ink = adapted.ink,
                        muted = adapted.inkMuted,
                    )
                }

                if (progress.lastChapterMs > 0L) {
                    StatusKeyValueRow(
                        label = stringResource(UiR.string.pagination_status_speed_label),
                        value = stringResource(UiR.string.pagination_status_speed_value, progress.lastChapterMs),
                        ink = adapted.ink,
                        muted = adapted.inkMuted,
                    )
                }

                if (progress.skippedChapters > 0) {
                    StatusKeyValueRow(
                        label = stringResource(UiR.string.pagination_status_skipped_label),
                        value = progress.skippedChapters.toString(),
                        ink = adapted.ink,
                        muted = adapted.inkMuted,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 6.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(UiR.string.action_done),
                        color = adapted.accent,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusKeyValueRow(
    label: String,
    value: String,
    ink: androidx.compose.ui.graphics.Color,
    muted: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProgressTrackBar(
    fraction: Float,
    trackColor: androidx.compose.ui.graphics.Color,
    fillColor: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(trackColor),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(fillColor),
        )
    }
}
