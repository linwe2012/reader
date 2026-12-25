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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

    Dialog(
        onDismissRequest = { if (!isConverting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, chrome.border),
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
                    Text(
                        text = "Convert to UTF-8?",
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
                                .semantics { contentDescription = "Why convert to UTF-8?" },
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
                            text = "\"$bookTitle\" is currently encoded in $sourceCharsetName.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                if (isConverting) {
                                    "Converting to UTF-8 and verifying text…"
                                } else {
                                    "Converting to UTF-8 makes opening, chapter indexing, and search faster " +
                                        "and prevents garbled characters. Your reading position will stay intact."
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = chrome.inkMuted,
                        )
                        Text(
                            text =
                                "For external files, Reader saves a safe UTF-8 copy inside app storage " +
                                    "without overwriting your original.",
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
                            Text("Not now", color = chrome.inkMuted)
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
                            Text(if (isConverting) "Converting…" else "Convert")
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = chrome.surface,
            contentColor = chrome.ink,
            border = BorderStroke(1.dp, chrome.border),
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
                        text = "Why convert to UTF-8?",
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
                            text =
                                "• No garbled text: Legacy encodings like GB18030, GBK, Big5, or Shift_JIS " +
                                    "can mis-render on other devices or apps.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                "• Faster opening & search: Reader can skip encoding detection and jump " +
                                    "directly to UTF-8 byte offsets.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = chrome.ink,
                        )
                        Text(
                            text =
                                "• Safe & reversible: Reader verifies zero replacement characters before saving " +
                                    "a UTF-8 copy, leaving external originals untouched.",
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
                                Text("Close", color = chrome.inkMuted)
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
                                Text("Convert now")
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
                                Text("Got it")
                            }
                        }
                    }
                }
            }
        }
    }
}
