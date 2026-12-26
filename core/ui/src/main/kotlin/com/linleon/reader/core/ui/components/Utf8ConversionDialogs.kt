package com.linleon.reader.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.linleon.reader.core.ui.R
import com.linleon.reader.core.ui.theme.QuietReaderPalettes

/**
 * Quiet Reader confirmation modal offering to convert a legacy-encoded TXT/Markdown book to UTF-8.
 * Matches [HeadingRulesSheet]'s 24 dp card geometry, surface/border tokens, and button hierarchy.
 */
@Composable
fun ConvertToUtf8Dialog(
    bookTitle: String,
    sourceCharsetName: String,
    isConverting: Boolean = false,
    onDismiss: () -> Unit,
    onShowWhy: () -> Unit,
    onConfirmConvert: () -> Unit,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    val glassEnabled = LocalQuietGlassEnabled.current
    Dialog(
        onDismissRequest = { if (!isConverting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ApplyGlassWindowBlur(enabled = glassEnabled)
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = quietGlassContainerColor(chrome.surface, chrome.isDark, glassEnabled),
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, quietGlassBorderColor(chrome.isDark, chrome.border, glassEnabled)),
            tonalElevation = 0.dp,
            shadowElevation = 18.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
                ) {
                    val whyLabel = stringResource(R.string.utf8_why_title)
                    Text(
                        text = stringResource(R.string.utf8_convert_dialog_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onShowWhy,
                        modifier =
                            Modifier
                                .size(36.dp)
                                .semantics { contentDescription = whyLabel },
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = chrome.accentSoft,
                            border = BorderStroke(1.dp, chrome.accent.copy(alpha = 0.55f)),
                            modifier = Modifier.size(22.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "?",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = chrome.accent,
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    QuietGroupCard(chrome = chrome) {
                        Text(
                            text = stringResource(R.string.utf8_current_encoding, bookTitle, sourceCharsetName),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                if (isConverting) {
                                    stringResource(R.string.utf8_converting_verifying)
                                } else {
                                    stringResource(R.string.utf8_convert_benefit_body)
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text = stringResource(R.string.utf8_external_copy_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !isConverting,
                        ) {
                            Text(stringResource(R.string.utf8_not_now), color = chrome.inkMuted)
                        }
                        Button(
                            onClick = onConfirmConvert,
                            enabled = !isConverting,
                            shape = RoundedCornerShape(12.dp),
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = chrome.accent,
                                    contentColor = chrome.surface,
                                ),
                        ) {
                            Text(
                                stringResource(
                                    if (isConverting) R.string.utf8_converting else R.string.utf8_convert_action,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Focused Quiet Reader info modal explaining why converting legacy TXT/Markdown encodings to UTF-8 is recommended. */
@Composable
fun WhyConvertUtf8Dialog(
    onDismiss: () -> Unit,
    onConvertNow: (() -> Unit)? = null,
) {
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    val glassEnabled = LocalQuietGlassEnabled.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ApplyGlassWindowBlur(enabled = glassEnabled)
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = quietGlassContainerColor(chrome.surface, chrome.isDark, glassEnabled),
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, quietGlassBorderColor(chrome.isDark, chrome.border, glassEnabled)),
            tonalElevation = 0.dp,
            shadowElevation = 18.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.utf8_why_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = chrome.ink,
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = chrome.borderSubtle)
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    QuietGroupCard(chrome = chrome) {
                        Text(
                            text = stringResource(R.string.utf8_why_bullet_no_garbled),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text = stringResource(R.string.utf8_why_bullet_faster),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text = stringResource(R.string.utf8_why_bullet_safe),
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onConvertNow != null) {
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(R.string.action_close), color = chrome.inkMuted)
                            }
                            Button(
                                onClick = onConvertNow,
                                shape = RoundedCornerShape(12.dp),
                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor = chrome.accent,
                                        contentColor = chrome.surface,
                                    ),
                            ) {
                                Text(stringResource(R.string.utf8_convert_now))
                            }
                        } else {
                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(12.dp),
                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor = chrome.accent,
                                        contentColor = chrome.surface,
                                    ),
                            ) {
                                Text(stringResource(R.string.utf8_got_it))
                            }
                        }
                    }
                }
            }
        }
    }
}
