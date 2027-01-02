package com.linleon.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RotateCcw
import com.linleon.reader.core.ui.components.QuietGroupCard
import com.linleon.reader.core.ui.components.QuietHairlineDivider
import com.linleon.reader.core.ui.components.QuietSwitchRow
import com.linleon.reader.core.ui.components.ReaderBackButton
import com.linleon.reader.core.ui.components.ReaderTopBar
import com.linleon.reader.core.ui.theme.LocalReaderSpacing
import com.linleon.reader.core.ui.theme.QuietChromeTokens
import com.linleon.reader.core.ui.theme.QuietReaderPalettes
import com.linleon.reader.model.ReaderSettings
import com.linleon.reader.core.ui.R as UiR

@Composable
fun TxtSettingsScreen(
    settings: ReaderSettings,
    onBack: () -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalReaderSpacing.current
    val chrome =
        QuietReaderPalettes.deriveChrome(
            bg = MaterialTheme.colorScheme.background,
            ink = MaterialTheme.colorScheme.onBackground,
            accent = MaterialTheme.colorScheme.primary,
        )

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ReaderTopBar(
                title = stringResource(UiR.string.txt_settings_title),
                onTitleClick = onBack,
                navigationIcon = {
                    ReaderBackButton(onClick = onBack) {
                        Icon(
                            Lucide.ArrowLeft,
                            contentDescription = stringResource(UiR.string.action_back),
                            tint = chrome.ink,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onUpdateSettings { it.withResetTxtDefaults() } },
                    ) {
                        Icon(
                            imageVector = Lucide.RotateCcw,
                            contentDescription = stringResource(UiR.string.txt_settings_reset),
                            tint = chrome.inkMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.md, vertical = spacing.xs),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(UiR.string.txt_settings_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = chrome.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            SettingsSectionLabel(stringResource(UiR.string.txt_settings_section_preview), chrome)
            TxtTypographyPreviewCard(
                settings = settings,
                chrome = chrome,
            )

            SettingsSectionLabel(stringResource(UiR.string.txt_settings_section_formatting), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_reflow_title),
                    subtitle = stringResource(UiR.string.txt_opt_reflow_sub),
                    checked = settings.txtAutoReflowHardWraps,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtAutoReflowHardWraps = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_cjk_indent_title),
                    subtitle = stringResource(UiR.string.txt_opt_cjk_indent_sub),
                    checked = settings.txtFirstLineIndentCjk,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtFirstLineIndentCjk = enabled) }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.txt_settings_section_cleanup), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_fullwidth_punct_title),
                    subtitle = stringResource(UiR.string.txt_opt_fullwidth_punct_sub),
                    checked = settings.txtFullWidthPunctuation,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtFullWidthPunctuation = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_smart_quotes_title),
                    subtitle = stringResource(UiR.string.txt_opt_smart_quotes_sub),
                    checked = settings.txtSmartQuotes,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtSmartQuotes = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_cjk_latin_spacing_title),
                    subtitle = stringResource(UiR.string.txt_opt_cjk_latin_spacing_sub),
                    checked = settings.txtCjkLatinSpacing,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtCjkLatinSpacing = enabled) }
                    },
                    chrome = chrome,
                )
            }

            SettingsSectionLabel(stringResource(UiR.string.txt_settings_section_chapters), chrome)
            QuietGroupCard(chrome = chrome) {
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_chapter_page_break_title),
                    subtitle = stringResource(UiR.string.txt_opt_chapter_page_break_sub),
                    checked = settings.txtChapterPageBreak,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtChapterPageBreak = enabled) }
                    },
                    chrome = chrome,
                )
                QuietHairlineDivider(chrome)
                QuietSwitchRow(
                    title = stringResource(UiR.string.txt_opt_footnote_peek_title),
                    subtitle = stringResource(UiR.string.txt_opt_footnote_peek_sub),
                    checked = settings.txtFootnotePeekEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(txtFootnotePeekEnabled = enabled) }
                    },
                    chrome = chrome,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { onUpdateSettings { it.withResetTxtDefaults() } },
                ) {
                    Icon(
                        imageVector = Lucide.RotateCcw,
                        contentDescription = null,
                        tint = chrome.accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(UiR.string.txt_settings_reset),
                        style = MaterialTheme.typography.labelLarge,
                        color = chrome.accent,
                    )
                }
            }

            Spacer(Modifier.height(spacing.lg))
        }
    }
}

@Composable
private fun TxtTypographyPreviewCard(
    settings: ReaderSettings,
    chrome: QuietChromeTokens,
) {
    val openQuote = if (settings.txtSmartQuotes) "\u201C" else "\""
    val closeQuote = if (settings.txtSmartQuotes) "\u201D" else "\""
    val englishRaw =
        if (settings.txtAutoReflowHardWraps) {
            "She whispered, ${openQuote}Listen to the quiet rain outside.$closeQuote" // i18n-ignore
        } else {
            "She whispered,\n${openQuote}Listen to the quiet\nrain outside.$closeQuote" // i18n-ignore
        }

    val cjkIndent = if (settings.txtFirstLineIndentCjk) "\u3000\u3000" else ""
    val comma = if (settings.txtFullWidthPunctuation) "\uFF0C" else ","
    val period = if (settings.txtFullWidthPunctuation) "\u3002" else "."
    val gap = if (settings.txtCjkLatinSpacing) " " else ""
    val cjkSentence =
        "${cjkIndent}\u6625\u591C${gap}2026${gap}\u7684\u706F\u5149$comma" + // i18n-ignore
            "\u50CF${gap}TXT${gap}\u4E66\u9875\u4E00\u6837\u5B89\u9759$period" // i18n-ignore

    val markerColor = if (settings.txtFootnotePeekEnabled) chrome.accent else chrome.inkMuted
    val englishAnnotated =
        buildAnnotatedString {
            append(englishRaw)
            append(" ")
            withStyle(
                SpanStyle(
                    color = markerColor,
                    fontSize = 10.sp,
                    fontWeight = if (settings.txtFootnotePeekEnabled) FontWeight.SemiBold else FontWeight.Normal,
                    baselineShift = BaselineShift.Superscript,
                ),
            ) {
                append("[1]") // i18n-ignore
            }
        }

    QuietGroupCard(chrome = chrome) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = englishAnnotated,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                color = chrome.ink,
            )
            Text(
                text = cjkSentence,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = chrome.ink,
            )
            if (settings.txtChapterPageBreak) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(1.dp)
                                .background(chrome.borderSubtle),
                    )
                    Text(
                        text = "Page break · Chapter 2", // i18n-ignore
                        style = MaterialTheme.typography.labelSmall,
                        color = chrome.accent,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .border(0.5.dp, chrome.accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .height(1.dp)
                                .background(chrome.borderSubtle),
                    )
                }
            } else {
                Text(
                    text = "Chapter 2", // i18n-ignore
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = chrome.inkMuted,
                )
            }
        }
    }
}
