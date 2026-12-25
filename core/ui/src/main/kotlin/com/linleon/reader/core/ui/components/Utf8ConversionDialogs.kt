package com.linleon.reader.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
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

/**
 * Confirmation dialog offering to convert a legacy-encoded TXT/Markdown book to UTF-8,
 * with a question-mark / info trigger that explains why UTF-8 conversion helps.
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
    AlertDialog(
        onDismissRequest = { if (!isConverting) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Convert to UTF-8?",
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
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.size(22.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "?",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "\"$bookTitle\" is currently encoded in $sourceCharsetName.",
                    style = MaterialTheme.typography.bodyMedium,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text =
                        "For external files, Reader saves a safe UTF-8 copy inside app storage " +
                            "without overwriting your original.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmConvert,
                enabled = !isConverting,
            ) {
                Text(if (isConverting) "Converting…" else "Convert")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isConverting,
            ) {
                Text("Not now")
            }
        },
    )
}

/** Focused info popup explaining why converting legacy TXT/Markdown encodings to UTF-8 is recommended. */
@Composable
fun WhyConvertUtf8Dialog(
    onDismiss: () -> Unit,
    onConvertNow: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Why convert to UTF-8?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text =
                        "• No garbled text: Legacy encodings like GB18030, GBK, Big5, or Shift_JIS " +
                            "can mis-render on other devices or apps.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text =
                        "• Faster opening & search: Reader can skip encoding detection and jump " +
                            "directly to UTF-8 byte offsets.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text =
                        "• Safe & reversible: Reader verifies zero replacement characters before saving " +
                            "a UTF-8 copy, leaving external originals untouched.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            if (onConvertNow != null) {
                TextButton(onClick = onConvertNow) { Text("Convert now") }
            } else {
                TextButton(onClick = onDismiss) { Text("Got it") }
            }
        },
        dismissButton =
            if (onConvertNow != null) {
                { TextButton(onClick = onDismiss) { Text("Close") } }
            } else {
                null
            },
    )
}
