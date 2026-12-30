package com.linleon.reader.feature.reader.ir

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.linleon.reader.feature.reader.text.applyTypographyToTextStyle
import com.linleon.reader.feature.reader.text.isTableCellHeader
import com.linleon.reader.feature.reader.text.resolveImageTargetSizeDp
import com.linleon.reader.model.BookIrChapter
import com.linleon.reader.model.BookIrManifest
import com.linleon.reader.model.IrBlock
import com.linleon.reader.model.IrBlockStyle
import com.linleon.reader.model.IrBookFormatKind
import com.linleon.reader.model.IrChapterLayoutExt
import com.linleon.reader.model.IrChapterRef
import com.linleon.reader.model.IrCssLength
import com.linleon.reader.model.IrCssLengthUnit
import com.linleon.reader.model.IrFallbackReason
import com.linleon.reader.model.IrFontFamilyKind
import com.linleon.reader.model.IrGroupRecord
import com.linleon.reader.model.IrImageAspectPolicy
import com.linleon.reader.model.IrImageSizeRecord
import com.linleon.reader.model.IrInline
import com.linleon.reader.model.IrInlineStyle
import com.linleon.reader.model.IrLayoutFeatures
import com.linleon.reader.model.IrLayoutGroupKind
import com.linleon.reader.model.IrTableCell
import com.linleon.reader.model.IrTableCellHeaderMeta
import com.linleon.reader.model.IrTableHeaderRecord
import com.linleon.reader.model.IrTableHeaderScope
import com.linleon.reader.model.IrTableRow
import com.linleon.reader.model.IrTextAlign
import com.linleon.reader.model.IrTypographyFlags
import com.linleon.reader.model.IrTypographyRecord
import com.linleon.reader.model.TextBlock
import com.linleon.reader.model.computeChapterBaselineFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeBookIrSessionLayoutTest {
    private fun sampleManifestAndChapter(): Pair<BookIrManifest, BookIrChapter> {
        val longPlain = "A".repeat(1500)
        val chapter =
            BookIrChapter(
                chapterIndex = 0,
                href = "ch1.xhtml",
                title = "Chapter 1",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                blocks =
                    listOf(
                        IrBlock.Paragraph(
                            id = "p0",
                            style = IrBlockStyle(),
                            inlines = listOf(IrInline.Text("Styled lead", style = IrInlineStyle())),
                        ),
                        IrBlock.Image(id = "img1", resourcePath = "img/fig.png", alt = "", caption = "", widthPx = 400, heightPx = 200),
                        IrBlock.Paragraph(
                            id = "cap2",
                            style = IrBlockStyle(),
                            inlines = listOf(IrInline.Text("Figure caption", style = IrInlineStyle())),
                        ),
                        IrBlock.Table(
                            id = "tbl3",
                            rows =
                                listOf(
                                    IrTableRow(
                                        isHeader = false,
                                        cells =
                                            listOf(
                                                IrTableCell(
                                                    inlines =
                                                        listOf(
                                                            IrInline.InternalLink(
                                                                text = "Row Header",
                                                                chapterIndex = 0,
                                                                anchorId = "p0",
                                                                isFootnote = false,
                                                                style = IrInlineStyle(),
                                                            ),
                                                        ),
                                                ),
                                                IrTableCell(inlines = listOf(IrInline.Text("Value 1", style = IrInlineStyle()))),
                                            ),
                                    ),
                                    IrTableRow(
                                        isHeader = false,
                                        cells =
                                            listOf(
                                                IrTableCell(inlines = listOf(IrInline.Text("Plain A", style = IrInlineStyle()))),
                                                IrTableCell(inlines = listOf(IrInline.Text("Plain B", style = IrInlineStyle()))),
                                            ),
                                    ),
                                ),
                        ),
                        IrBlock.Paragraph(
                            id = "long4",
                            style = IrBlockStyle(),
                            inlines = listOf(IrInline.Text(longPlain, style = IrInlineStyle())),
                        ),
                    ),
            )
        val manifest =
            BookIrManifest(
                format = IrBookFormatKind.EPUB,
                title = "Test Book",
                author = "",
                language = "en",
                coverResource = "",
                fallbackReason = IrFallbackReason.NONE,
                fallbackDetail = "",
                chapters = listOf(IrChapterRef(index = 0, title = "Chapter 1", href = "ch1.xhtml", estimatedChars = 2000)),
                toc = emptyList(),
            )
        return manifest to chapter
    }

    private fun sampleLayout(chapter: BookIrChapter): IrChapterLayoutExt =
        IrChapterLayoutExt(
            chapterIndex = chapter.chapterIndex,
            blockCount = chapter.blocks.size,
            baselineFingerprint = computeChapterBaselineFingerprint(chapter),
            emittedFeatures = IrLayoutFeatures.ALL,
            unsupportedLayoutFlags = 0,
            typography =
                listOf(
                    IrTypographyRecord(
                        blockIndex = 0,
                        presentFlags =
                            IrTypographyFlags.FONT_WEIGHT or
                                IrTypographyFlags.FONT_STYLE or
                                IrTypographyFlags.FONT_SIZE or
                                IrTypographyFlags.TEXT_ALIGN or
                                IrTypographyFlags.TEXT_INDENT,
                        fontWeight = 700,
                        fontStyle = 1,
                        fontSizeX100 = 130,
                        textAlign = IrTextAlign.CENTER,
                        textIndent = IrCssLength(IrCssLengthUnit.EM, 200),
                    ),
                    IrTypographyRecord(
                        blockIndex = 4,
                        presentFlags = IrTypographyFlags.TEXT_ALIGN,
                        textAlign = IrTextAlign.END,
                    ),
                ),
            groups =
                listOf(
                    IrGroupRecord(
                        groupId = 1,
                        kind = IrLayoutGroupKind.FIGURE,
                        startBlock = 1,
                        endBlockExclusive = 3,
                        captionBlockIndex = 2,
                        align = IrTextAlign.CENTER,
                        width = IrCssLength(IrCssLengthUnit.PERCENT, 8000),
                    ),
                    IrGroupRecord(
                        groupId = 2,
                        kind = IrLayoutGroupKind.CALLOUT,
                        startBlock = 4,
                        endBlockExclusive = 5,
                    ),
                ),
            imageSizes =
                listOf(
                    IrImageSizeRecord(
                        blockIndex = 1,
                        containingGroupId = 1,
                        width = IrCssLength(IrCssLengthUnit.PERCENT, 5000),
                        aspectPolicy = IrImageAspectPolicy.PRESERVE_WIDTH,
                        hasReducibleContentWidth = true,
                        reducibleContentWidth = IrCssLength(IrCssLengthUnit.PERCENT, 8000),
                    ),
                ),
            tableHeaders =
                listOf(
                    IrTableHeaderRecord(
                        blockIndex = 3,
                        hasAnyHeader = true,
                        cells =
                            listOf(
                                IrTableCellHeaderMeta(rowIndex = 0, colIndex = 0, isHeader = true, scope = IrTableHeaderScope.ROW),
                                IrTableCellHeaderMeta(rowIndex = 0, colIndex = 1, isHeader = false, scope = IrTableHeaderScope.NONE),
                                IrTableCellHeaderMeta(rowIndex = 1, colIndex = 0, isHeader = false, scope = IrTableHeaderScope.NONE),
                                IrTableCellHeaderMeta(rowIndex = 1, colIndex = 1, isHeader = false, scope = IrTableHeaderScope.NONE),
                            ),
                    ),
                ),
        )

    @Test
    fun `window and full builders produce identical layout metadata and preserve splits and cell links`() {
        val (manifest, chapter) = sampleManifestAndChapter()
        val ext = sampleLayout(chapter)
        val layouts = mapOf(0 to ext)

        val windowBook =
            NativeBookIrSession.buildWindowAnalyzedTextBook(
                manifest = manifest,
                indexedChapters = listOf(0 to chapter),
                chapterStartLines = intArrayOf(0),
                totalVirtualLines = 2000,
                chapterLayouts = layouts,
                appliedFeatureMask = IrLayoutFeatures.ALL,
            )
        val fullBook =
            NativeBookIrSession.buildAnalyzedTextBook(
                manifest = manifest,
                chapters = listOf(chapter),
                chapterLayouts = layouts,
                appliedFeatureMask = IrLayoutFeatures.ALL,
            )

        assertEquals(fullBook.blocks.size, windowBook.blocks.size)
        // Paragraph 0 has typography
        val p0 = windowBook.blocks[0] as TextBlock.Paragraph
        assertEquals(700, p0.typography?.fontWeight)
        assertEquals(IrTextAlign.CENTER, p0.align)
        // Image 1 has sizeHint + group
        val img = windowBook.blocks[1] as TextBlock.Image
        assertNotNull(img.sizeHint)
        assertEquals(1, img.layoutGroup?.groupId)
        assertTrue(img.layoutGroup?.isFirstInGroup == true)
        assertFalse(img.layoutGroup?.isLastInGroup == true)
        // Caption 2 has isCaption + isLastInGroup
        val cap = windowBook.blocks[2] as TextBlock.Paragraph
        assertTrue(cap.layoutGroup?.isCaption == true)
        assertTrue(cap.layoutGroup?.isLastInGroup == true)
        // Table 3 preserves per-cell header and internal link
        val table = windowBook.blocks[3] as TextBlock.Table
        assertEquals(true, table.hasExplicitHeader)
        assertTrue(isTableCellHeader(table, 0, 2, table.richRows[0][0]))
        assertFalse(isTableCellHeader(table, 0, 2, table.richRows[0][1]))
        assertEquals(
            0,
            table.richRows[0][0]
                .spans
                .firstOrNull()
                ?.internalChapterIndex,
        )
        // Long paragraph 4 was split into 2 chunks preserving typography and group start/end flags
        val longChunk0 = windowBook.blocks[4] as TextBlock.Paragraph
        val longChunk1 = windowBook.blocks[5] as TextBlock.Paragraph
        assertEquals(IrTextAlign.END, longChunk0.align)
        assertEquals(IrTextAlign.END, longChunk1.align)
        assertTrue(longChunk0.layoutGroup?.isFirstInGroup == true)
        assertFalse(longChunk0.layoutGroup?.isLastInGroup == true)
        assertFalse(longChunk1.layoutGroup?.isFirstInGroup == true)
        assertTrue(longChunk1.layoutGroup?.isLastInGroup == true)
    }

    @Test
    fun `selective appliedFeatureMask isolates typography groups image size and table headers`() {
        val (manifest, chapter) = sampleManifestAndChapter()
        val ext = sampleLayout(chapter)
        val layouts = mapOf(0 to ext)

        val typoOnly =
            NativeBookIrSession.buildAnalyzedTextBook(
                manifest = manifest,
                chapters = listOf(chapter),
                chapterLayouts = layouts,
                appliedFeatureMask = IrLayoutFeatures.TYPOGRAPHY,
            )
        assertNotNull((typoOnly.blocks[0] as TextBlock.Paragraph).typography)
        assertNull((typoOnly.blocks[1] as TextBlock.Image).layoutGroup)
        assertNull((typoOnly.blocks[1] as TextBlock.Image).sizeHint)

        val imageOnly =
            NativeBookIrSession.buildAnalyzedTextBook(
                manifest = manifest,
                chapters = listOf(chapter),
                chapterLayouts = layouts,
                appliedFeatureMask = IrLayoutFeatures.IMAGE_SIZE,
            )
        val img = imageOnly.blocks[1] as TextBlock.Image
        assertNull(img.layoutGroup)
        assertNotNull(img.sizeHint)
        // Reducible 50% inside 80% container = 40% of 300dp = 120dp
        val resolvedReducible =
            resolveImageTargetSizeDp(
                sizeHint = img.sizeHint,
                hasActiveGroup = false,
                intrinsicWidthPx = 400,
                intrinsicHeightPx = 200,
                availableWidthDp = 300.dp,
                baseFontSizeSp = 16f,
            )
        assertEquals(120f, resolvedReducible.widthDp?.value ?: -1f, 0.5f)
        assertEquals(60f, resolvedReducible.heightDp?.value ?: -1f, 0.5f)

        // Non-reducible percentage inside disabled group must ignore percentage width
        val nonReducibleHint = img.sizeHint!!.copy(hasReducibleContentWidth = false)
        val resolvedNonReducible =
            resolveImageTargetSizeDp(
                sizeHint = nonReducibleHint,
                hasActiveGroup = false,
                intrinsicWidthPx = 400,
                intrinsicHeightPx = 200,
                availableWidthDp = 300.dp,
                baseFontSizeSp = 16f,
            )
        assertNull(resolvedNonReducible.widthDp)
        assertNull(resolvedNonReducible.heightDp)
    }

    @Test
    fun `applyTypographyToTextStyle respects weight style size align and indent`() {
        val base = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
        val typo =
            IrTypographyRecord(
                blockIndex = 0,
                presentFlags =
                    IrTypographyFlags.FONT_WEIGHT or
                        IrTypographyFlags.FONT_STYLE or
                        IrTypographyFlags.FONT_SIZE or
                        IrTypographyFlags.TEXT_ALIGN or
                        IrTypographyFlags.TEXT_INDENT,
                fontWeight = 700,
                fontStyle = 1,
                fontSizeX100 = 150,
                textAlign = IrTextAlign.CENTER,
                textIndent = IrCssLength(IrCssLengthUnit.EM, 200),
            )
        val styled = applyTypographyToTextStyle(base, typo, baseFontSizeSp = 16f)
        assertEquals(FontWeight(700), styled.fontWeight)
        assertEquals(FontStyle.Italic, styled.fontStyle)
        assertEquals(24.sp, styled.fontSize)
        assertEquals(TextAlign.Center, styled.textAlign)
        assertEquals(TextIndent(firstLine = 48.sp), styled.textIndent)
    }

    @Test
    fun `applyTypographyToTextStyle applies publisher justify when enabled and respects user alignment when disabled`() {
        val leftBase = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Start)
        val justifyBase = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Justify)
        val publisherJustify =
            IrTypographyRecord(
                blockIndex = 0,
                presentFlags = IrTypographyFlags.TEXT_ALIGN,
                textAlign = IrTextAlign.JUSTIFY,
            )
        assertEquals(
            TextAlign.Justify,
            applyTypographyToTextStyle(leftBase, publisherJustify, baseFontSizeSp = 16f, respectPublisherStyles = true).textAlign,
        )
        assertEquals(
            TextAlign.Start,
            applyTypographyToTextStyle(leftBase, publisherJustify, baseFontSizeSp = 16f, respectPublisherStyles = false).textAlign,
        )
        assertEquals(
            TextAlign.Justify,
            applyTypographyToTextStyle(justifyBase, publisherJustify, baseFontSizeSp = 16f, respectPublisherStyles = false).textAlign,
        )
    }

    @Test
    fun `applyTypographyToTextStyle respects publisher fontFamily and fontSize multiplier when enabled and user style when disabled`() {
        val userBase =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 18.sp,
                lineHeight = 27.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Start,
            )
        val publisherTypo =
            IrTypographyRecord(
                blockIndex = 0,
                presentFlags =
                    IrTypographyFlags.FONT_FAMILY or
                        IrTypographyFlags.FONT_SIZE or
                        IrTypographyFlags.FONT_WEIGHT or
                        IrTypographyFlags.TEXT_ALIGN,
                fontWeight = 700,
                fontSizeX100 = 125,
                textAlign = IrTextAlign.CENTER,
                fontFamilyKind = IrFontFamilyKind.SERIF,
                fontFamilyName = "",
            )
        val respected = applyTypographyToTextStyle(userBase, publisherTypo, baseFontSizeSp = 18f, respectPublisherStyles = true)
        assertEquals(FontFamily.Serif, respected.fontFamily)
        assertEquals(22.5f.sp, respected.fontSize)
        assertEquals(FontWeight(700), respected.fontWeight)
        assertEquals(TextAlign.Center, respected.textAlign)

        val enlarged = applyTypographyToTextStyle(userBase, publisherTypo, baseFontSizeSp = 27f, respectPublisherStyles = true)
        assertEquals(33.75f.sp, enlarged.fontSize)

        val userOwned = applyTypographyToTextStyle(userBase, publisherTypo, baseFontSizeSp = 18f, respectPublisherStyles = false)
        assertEquals(FontFamily.SansSerif, userOwned.fontFamily)
        assertEquals(18.sp, userOwned.fontSize)
        assertEquals(FontWeight.Normal, userOwned.fontWeight)
        assertEquals(TextAlign.Start, userOwned.textAlign)
    }
}
