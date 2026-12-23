package com.linleon.reader.feature.reader.lookup

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Target languages supported by the Phase 11 lookup & translation dialog. */
enum class LookupTargetLanguage(
    val code: String,
    val label: String,
) {
    ENGLISH("en", "English"),
    CHINESE("zh", "中文"),
    SPANISH("es", "Español"),
    JAPANESE("ja", "日本語"),
    FRENCH("fr", "Français"),
}

/**
 * Compact Phase 11 lookup dialog for dictionary definitions and offline-first translation.
 * Never sends unselected text and requires explicit consent before opening any online translator.
 */
@Composable
fun TextLookupDialog(
    initialText: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember(initialText) { mutableStateOf(initialText.trim()) }
    var targetLanguage by remember { mutableStateOf(LookupTargetLanguage.ENGLISH) }
    var onlineConsent by remember { mutableStateOf(false) }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dictionary & translate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Selected word or passage") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(
                        onClick = {
                            val opened = openOfflineDictionary(context, query.trim())
                            resultMessage =
                                if (opened) {
                                    "Opened installed dictionary app."
                                } else {
                                    "No offline dictionary app found. Install a compatible dictionary supporting ACTION_PROCESS_TEXT."
                                }
                        },
                        enabled = query.isNotBlank(),
                    ) {
                        Text("Define offline")
                    }
                    TextButton(
                        onClick = {
                            val opened = openProcessTextTranslator(context, query.trim())
                            resultMessage =
                                if (opened) {
                                    "Opened installed translator for selected text."
                                } else {
                                    "No offline translation app installed. Consent below to open an online lookup for this selection only."
                                }
                        },
                        enabled = query.isNotBlank(),
                    ) {
                        Text("Translate offline")
                    }
                }
                Text("Target language", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (lang in LookupTargetLanguage.entries.take(3)) {
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = { targetLanguage = lang },
                            label = { Text(lang.label) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (lang in LookupTargetLanguage.entries.drop(3)) {
                        FilterChip(
                            selected = targetLanguage == lang,
                            onClick = { targetLanguage = lang },
                            label = { Text(lang.label) },
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Checkbox(
                        checked = onlineConsent,
                        onCheckedChange = { onlineConsent = it },
                    )
                    Text(
                        text = "Allow sending only this selected text to an online translator",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (onlineConsent) {
                    TextButton(
                        onClick = {
                            val opened = openOnlineTranslationConsent(context, query.trim(), targetLanguage)
                            resultMessage =
                                if (opened) {
                                    "Opened online translation for the selected text only."
                                } else {
                                    "No browser available for online translation."
                                }
                        },
                        enabled = query.isNotBlank(),
                    ) {
                        Text("Translate online (${targetLanguage.label})")
                    }
                }
                resultMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

private fun openOfflineDictionary(
    context: Context,
    word: String,
): Boolean {
    if (word.isEmpty()) return false
    val processText =
        Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, word)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
    return runCatching {
        val handlers = context.packageManager.queryIntentActivities(processText, 0)
        if (handlers.isEmpty()) return false
        context.startActivity(Intent.createChooser(processText, "Define"))
        true
    }.getOrDefault(false)
}

private fun openProcessTextTranslator(
    context: Context,
    text: String,
): Boolean {
    if (text.isEmpty()) return false
    val send =
        Intent(Intent.ACTION_PROCESS_TEXT).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
    return runCatching {
        val handlers = context.packageManager.queryIntentActivities(send, 0)
        val translator =
            handlers.firstOrNull { info ->
                info.activityInfo.packageName.contains("translate", ignoreCase = true)
            } ?: return false
        send.setClassName(translator.activityInfo.packageName, translator.activityInfo.name)
        context.startActivity(send)
        true
    }.getOrDefault(false)
}

private fun openOnlineTranslationConsent(
    context: Context,
    selectedText: String,
    target: LookupTargetLanguage,
): Boolean {
    if (selectedText.isEmpty()) return false
    val encoded = java.net.URLEncoder.encode(selectedText, Charsets.UTF_8.name())
    val uri = android.net.Uri.parse("https://translate.google.com/?sl=auto&tl=${target.code}&text=$encoded&op=translate")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
