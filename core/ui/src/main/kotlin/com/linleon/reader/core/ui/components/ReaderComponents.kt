package com.linleon.reader.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.linleon.reader.core.ui.R
import com.linleon.reader.core.ui.theme.LocalReaderSemanticColors
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.model.BookFormat
import com.linleon.reader.model.DownloadState

/** Generous, softly-highlighted back button for top app bars (56x52dp touch target). */
@Composable
fun ReaderBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlightColor: Color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .size(width = 56.dp, height = 52.dp)
                .quietPressHighlight(
                    pressedColor = highlightColor,
                    onClick = onClick,
                    cornerRadius = 14.dp,
                ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/** Flat, single-line top bar obeying AGENTS.md UI rules. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderTopBar(
    title: String,
    modifier: Modifier = Modifier,
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    containerColor: Color = MaterialTheme.colorScheme.background,
    titleContentColor: Color = MaterialTheme.colorScheme.onBackground,
    navigationIcon: @Composable () -> Unit = {},
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        modifier = modifier,
        windowInsets = windowInsets,
        title = {
            val titleModifier =
                if (onTitleClick != null) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTitleClick,
                        ).padding(vertical = 10.dp)
                } else {
                    Modifier
                }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = titleModifier,
            )
        },
        navigationIcon = navigationIcon,
        actions = actions,
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = containerColor,
                titleContentColor = titleContentColor,
            ),
    )
}

@Composable
fun BookFormatBadge(
    format: BookFormat,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = if (format == BookFormat.MARKDOWN) "MD" else format.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = spacing.xs, vertical = 2.dp),
        )
    }
}

@Composable
fun SourceStateBadge(
    downloadState: DownloadState,
    accessRevoked: Boolean,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val semantic = LocalReaderSemanticColors.current
    val (label, bg, fg) =
        when {
            accessRevoked ->
                Triple(
                    stringResource(R.string.source_state_access_lost),
                    semantic.warningBg,
                    semantic.warningFg,
                )
            downloadState == DownloadState.LOCAL ->
                Triple(
                    stringResource(R.string.source_state_local),
                    semantic.localBadgeBg,
                    semantic.localBadgeFg,
                )
            downloadState == DownloadState.DOWNLOADING ->
                Triple(
                    stringResource(R.string.source_state_downloading),
                    semantic.remoteBadgeBg,
                    semantic.remoteBadgeFg,
                )
            downloadState == DownloadState.QUEUED ->
                Triple(
                    stringResource(R.string.source_state_queued),
                    semantic.remoteBadgeBg,
                    semantic.remoteBadgeFg,
                )
            downloadState == DownloadState.FAILED ->
                Triple(
                    stringResource(R.string.source_state_failed),
                    semantic.warningBg,
                    semantic.warningFg,
                )
            else -> Triple(stringResource(R.string.source_state_remote), semantic.remoteBadgeBg, semantic.remoteBadgeFg)
        }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = spacing.xs, vertical = 2.dp),
        )
    }
}

@Composable
fun LoadingStateView(
    message: String,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            CircularProgressIndicator()
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun EmptyStateView(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (actionLabel != null && onAction != null) {
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun ErrorStateView(
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    val spacing = LocalReaderSpacing.current
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error,
            )
            if (retryLabel != null && onRetry != null) {
                Button(onClick = onRetry) {
                    Text(retryLabel)
                }
            }
        }
    }
}
