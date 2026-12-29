package com.linleon.reader.core.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.core.ui.theme.QuietChromeTokens

/** Standard icon size shared by every item inside [QuietPopupMenu]. */
val QUIET_POPUP_MENU_ICON_SIZE: Dp = 20.dp

private val QUIET_POPUP_MENU_ICON_SLOT_SIZE: Dp = 22.dp
private val QUIET_POPUP_MENU_MIN_WIDTH: Dp = 236.dp
private val QUIET_POPUP_MENU_ITEM_MIN_HEIGHT: Dp = 48.dp

/**
 * Centralized pop-up menu container styled with Quiet Reader chrome tokens so every menu
 * across the reader shares the same width, corner radius, border, and elevation.
 */
@Composable
fun QuietPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    chrome: QuietChromeTokens,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val menuShape = RoundedCornerShape(if (isLiquid) 20.dp else 16.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = menuShape,
        containerColor =
            quietLiquidPopupContainerColor(
                baseColor = chrome.surface,
                isDark = chrome.isDark,
                enabled = glassEnabled,
                isLargeArea = true,
            ),
        tonalElevation = 0.dp,
        shadowElevation = if (isLiquid) 14.dp else 8.dp,
        border = quietLiquidPopupBorder(chrome.isDark, chrome.border, glassEnabled, isLargeArea = true),
        modifier =
            modifier
                .widthIn(min = QUIET_POPUP_MENU_MIN_WIDTH)
                .quietLiquidPopupSheen(isDark = chrome.isDark, shape = menuShape, enabled = glassEnabled),
        content = {
            ApplyGlassWindowBlur(enabled = glassEnabled, isLargeArea = true)
            content()
        },
    )
}

/**
 * Centralized pop-up menu row enforcing identical icon size ([QUIET_POPUP_MENU_ICON_SIZE]),
 * typography (15 sp), vertical alignment, and touch-target height across all items.
 */
@Composable
fun QuietPopupMenuItem(
    text: String,
    icon: ImageVector,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = chrome.accent,
    iconTint: Color = chrome.inkMuted,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    QuietPopupMenuItem(
        text = text,
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(QUIET_POPUP_MENU_ICON_SIZE),
            )
        },
        chrome = chrome,
        onClick = onClick,
        modifier = modifier,
        subtitle = subtitle,
        subtitleColor = subtitleColor,
        trailingContent = trailingContent,
    )
}

/**
 * Overload of [QuietPopupMenuItem] accepting a custom [leadingIcon] composable inside the
 * same fixed [QUIET_POPUP_MENU_ICON_SLOT_SIZE] bounding box.
 */
@Composable
fun QuietPopupMenuItem(
    text: String,
    leadingIcon: @Composable () -> Unit,
    chrome: QuietChromeTokens,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = chrome.accent,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val glassEnabled = LocalQuietGlassEnabled.current
    val isLiquid = glassEnabled && LocalQuietGlassLiquid.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    text = text,
                    style =
                        MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Normal,
                        ),
                    color = chrome.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        leadingIcon = {
            Box(
                modifier = Modifier.size(QUIET_POPUP_MENU_ICON_SLOT_SIZE),
                contentAlignment = Alignment.Center,
            ) {
                leadingIcon()
            }
        },
        trailingIcon = trailingContent,
        onClick = onClick,
        interactionSource = interactionSource,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        modifier =
            modifier
                .heightIn(min = QUIET_POPUP_MENU_ITEM_MIN_HEIGHT)
                .padding(horizontal = if (isLiquid) 6.dp else 0.dp)
                .quietLiquidGlassActiveLens(
                    active = isPressed && isLiquid,
                    shape = RoundedCornerShape(12.dp),
                    chrome = chrome,
                ),
    )
}

/** Subtle group divider for separating logical sections inside [QuietPopupMenu]. */
@Composable
fun QuietPopupMenuDivider(chrome: QuietChromeTokens) {
    HorizontalDivider(
        thickness = 1.dp,
        color = chrome.borderSubtle,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
