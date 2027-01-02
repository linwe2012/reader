package com.linleon.reader.feature.reader.ir

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.linleon.reader.feature.reader.style.PublisherColorMapper
import com.linleon.reader.feature.reader.style.SystemFontCatalog
import com.linleon.reader.model.CustomFont
import com.linleon.reader.model.PublisherColorMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import android.graphics.Canvas as AndroidCanvas

private const val RBDL_HEADER_LEN = 24
private const val RBDL_VERSION = 1
private const val OP_FILL_RECT: Byte = 1
private const val OP_STROKE_LINE: Byte = 2
private const val OP_DRAW_TEXT_RUN: Byte = 3
private const val OP_DRAW_IMAGE_REF: Byte = 4
private const val OP_PUSH_CLIP_RECT: Byte = 5
private const val OP_POP_CLIP: Byte = 6
private const val OP_DRAW_RUBY: Byte = 7
private const val OP_DRAW_INLINE_BITMAP: Byte = 8
private const val OP_DRAW_MEDIA_CARD: Byte = 9

private const val STYLE_BOLD = 1 shl 0
private const val STYLE_ITALIC = 1 shl 1
private const val STYLE_UNDERLINE = 1 shl 2
private const val STYLE_STRIKE = 1 shl 3
private const val STYLE_MONOSPACE = 1 shl 5
private const val STYLE_VERTICAL = 1 shl 6

private const val MAX_COMMANDS = 1_000_000
private const val MAX_FONT_FAMILY_BYTES = 1024
private const val MAX_TEXT_BYTES = 4 * 1024 * 1024
private const val MAX_RESOURCE_PATH_BYTES = 64 * 1024
private const val MAX_INLINE_BITMAP_BYTES = 16 * 1024 * 1024

sealed interface RustDisplayCommand {
    data class FillRect(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val rx: Float,
        val argb: Int,
    ) : RustDisplayCommand

    data class StrokeLine(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val strokeWidth: Float,
        val argb: Int,
    ) : RustDisplayCommand

    data class DrawTextRun(
        val x: Float,
        val baselineY: Float,
        val fontSizePx: Float,
        val widthPx: Float,
        val argb: Int,
        val styleFlags: Int,
        val fontFamily: String,
        val text: String,
    ) : RustDisplayCommand

    data class DrawImageRef(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val resourcePath: String,
    ) : RustDisplayCommand

    data class PushClipRect(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
    ) : RustDisplayCommand

    data object PopClip : RustDisplayCommand

    data class DrawRuby(
        val x: Float,
        val baselineY: Float,
        val fontSizePx: Float,
        val widthPx: Float,
        val argb: Int,
        val styleFlags: Int,
        val rubyFontSizePx: Float,
        val fontFamily: String,
        val baseText: String,
        val annotation: String,
    ) : RustDisplayCommand

    data class DrawInlineBitmap(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val pixelW: Int,
        val pixelH: Int,
        val rgba: ByteArray,
    ) : RustDisplayCommand {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is DrawInlineBitmap) return false
            return x == other.x &&
                y == other.y &&
                w == other.w &&
                h == other.h &&
                pixelW == other.pixelW &&
                pixelH == other.pixelH &&
                rgba.contentEquals(other.rgba)
        }

        override fun hashCode(): Int {
            var result = x.hashCode()
            result = 31 * result + y.hashCode()
            result = 31 * result + w.hashCode()
            result = 31 * result + h.hashCode()
            result = 31 * result + pixelW
            result = 31 * result + pixelH
            result = 31 * result + rgba.contentHashCode()
            return result
        }
    }

    data class DrawMediaCard(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val mediaKind: Int,
        val resourcePath: String,
        val label: String,
    ) : RustDisplayCommand
}

data class RustImageTarget(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val resourcePath: String,
)

data class RustMediaCardTarget(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val isVideo: Boolean,
    val resourcePath: String,
    val label: String,
)

data class RustDisplayList(
    val widthPx: Float,
    val heightPx: Float,
    val bgArgb: Int,
    val commands: List<RustDisplayCommand>,
)

internal fun RustDisplayList.extractImageTargets(): List<RustImageTarget> =
    commands.mapNotNull { cmd ->
        if (cmd is RustDisplayCommand.DrawImageRef && cmd.resourcePath.isNotBlank() && cmd.w > 0f && cmd.h > 0f) {
            RustImageTarget(
                x = cmd.x,
                y = cmd.y,
                w = cmd.w,
                h = cmd.h,
                resourcePath = cmd.resourcePath,
            )
        } else {
            null
        }
    }

internal fun RustDisplayList.extractMediaCards(): List<RustMediaCardTarget> =
    commands.mapNotNull { cmd ->
        if (cmd is RustDisplayCommand.DrawMediaCard && cmd.resourcePath.isNotBlank() && cmd.w > 0f && cmd.h > 0f) {
            RustMediaCardTarget(
                x = cmd.x,
                y = cmd.y,
                w = cmd.w,
                h = cmd.h,
                isVideo = cmd.mediaKind == 1,
                resourcePath = cmd.resourcePath,
                label = cmd.label,
            )
        } else {
            null
        }
    }

internal fun RustDisplayList.hitTestImage(
    tapX: Float,
    tapY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    slopPx: Float = 6f,
): RustImageTarget? {
    if (widthPx <= 0f || heightPx <= 0f || viewportWidthPx <= 0f || viewportHeightPx <= 0f) return null
    val dlX = tapX * (widthPx / viewportWidthPx)
    val dlY = tapY * (heightPx / viewportHeightPx)
    for (i in commands.lastIndex downTo 0) {
        val cmd = commands[i] as? RustDisplayCommand.DrawImageRef ?: continue
        if (cmd.resourcePath.isBlank() || cmd.w <= 0f || cmd.h <= 0f) continue
        if (dlX >= cmd.x - slopPx &&
            dlX <= cmd.x + cmd.w + slopPx &&
            dlY >= cmd.y - slopPx &&
            dlY <= cmd.y + cmd.h + slopPx
        ) {
            return RustImageTarget(
                x = cmd.x,
                y = cmd.y,
                w = cmd.w,
                h = cmd.h,
                resourcePath = cmd.resourcePath,
            )
        }
    }
    return null
}

/**
 * Decodes a compact `RBDL` v1 binary display list emitted by Rust's `render_page_display_list`.
 * Returns `null` if the buffer is truncated, malformed, or uses an unsupported version.
 */
fun parseRustDisplayList(bytes: ByteArray?): RustDisplayList? {
    if (bytes == null || bytes.size < RBDL_HEADER_LEN) return null
    if (bytes[0] != 'R'.code.toByte() ||
        bytes[1] != 'B'.code.toByte() ||
        bytes[2] != 'D'.code.toByte() ||
        bytes[3] != 'L'.code.toByte()
    ) {
        return null
    }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    buf.position(4)
    val version = buf.short.toInt() and 0xFFFF
    if (version != RBDL_VERSION) return null
    buf.short // reserved flags
    val widthPx = buf.float
    val heightPx = buf.float
    val bgArgb = buf.int
    val cmdCount = buf.int
    if (!widthPx.isFinite() || !heightPx.isFinite() || cmdCount < 0 || cmdCount > MAX_COMMANDS) {
        return null
    }

    val commands = ArrayList<RustDisplayCommand>(cmdCount.coerceAtMost(2048))
    repeat(cmdCount) {
        if (buf.remaining() < 1) return null
        val cmd = decodeCommand(buf) ?: return null
        commands.add(cmd)
    }
    return RustDisplayList(
        widthPx = widthPx,
        heightPx = heightPx,
        bgArgb = bgArgb,
        commands = commands,
    )
}

private fun decodeCommand(buf: ByteBuffer): RustDisplayCommand? =
    when (buf.get()) {
        OP_FILL_RECT -> {
            if (buf.remaining() < 24) return null
            RustDisplayCommand.FillRect(
                x = buf.float,
                y = buf.float,
                w = buf.float,
                h = buf.float,
                rx = buf.float,
                argb = buf.int,
            )
        }

        OP_STROKE_LINE -> {
            if (buf.remaining() < 24) return null
            RustDisplayCommand.StrokeLine(
                x1 = buf.float,
                y1 = buf.float,
                x2 = buf.float,
                y2 = buf.float,
                strokeWidth = buf.float,
                argb = buf.int,
            )
        }

        OP_DRAW_TEXT_RUN -> decodeTextRun(buf)

        OP_DRAW_IMAGE_REF -> {
            if (buf.remaining() < 20) return null
            val x = buf.float
            val y = buf.float
            val w = buf.float
            val h = buf.float
            val resLen = buf.int
            if (resLen < 0 || resLen > MAX_RESOURCE_PATH_BYTES || buf.remaining() < resLen) return null
            val resBytes = ByteArray(resLen)
            buf.get(resBytes)
            RustDisplayCommand.DrawImageRef(
                x = x,
                y = y,
                w = w,
                h = h,
                resourcePath = String(resBytes, Charsets.UTF_8),
            )
        }

        OP_PUSH_CLIP_RECT -> {
            if (buf.remaining() < 16) return null
            RustDisplayCommand.PushClipRect(
                x = buf.float,
                y = buf.float,
                w = buf.float,
                h = buf.float,
            )
        }

        OP_POP_CLIP -> RustDisplayCommand.PopClip

        OP_DRAW_RUBY -> decodeRuby(buf)

        OP_DRAW_INLINE_BITMAP -> decodeInlineBitmap(buf)

        OP_DRAW_MEDIA_CARD -> decodeMediaCard(buf)

        else -> null
    }

private fun decodeTextRun(buf: ByteBuffer): RustDisplayCommand.DrawTextRun? {
    if (buf.remaining() < 23) return null
    val x = buf.float
    val baselineY = buf.float
    val fontSizePx = buf.float
    val widthPx = buf.float
    val argb = buf.int
    val styleFlags = buf.get().toInt() and 0xFF
    val famLen = buf.short.toInt() and 0xFFFF
    if (famLen > MAX_FONT_FAMILY_BYTES || buf.remaining() < famLen + 4) return null
    val famBytes = ByteArray(famLen)
    buf.get(famBytes)
    val textLen = buf.int
    if (textLen < 0 || textLen > MAX_TEXT_BYTES || buf.remaining() < textLen) return null
    val textBytes = ByteArray(textLen)
    buf.get(textBytes)
    return RustDisplayCommand.DrawTextRun(
        x = x,
        baselineY = baselineY,
        fontSizePx = fontSizePx,
        widthPx = widthPx,
        argb = argb,
        styleFlags = styleFlags,
        fontFamily = String(famBytes, Charsets.UTF_8),
        text = String(textBytes, Charsets.UTF_8),
    )
}

private fun decodeRuby(buf: ByteBuffer): RustDisplayCommand.DrawRuby? {
    if (buf.remaining() < 27) return null
    val x = buf.float
    val baselineY = buf.float
    val fontSizePx = buf.float
    val widthPx = buf.float
    val argb = buf.int
    val styleFlags = buf.get().toInt() and 0xFF
    val rubyFontSizePx = buf.float
    val famLen = buf.short.toInt() and 0xFFFF
    if (famLen > MAX_FONT_FAMILY_BYTES || buf.remaining() < famLen + 8) return null
    val famBytes = ByteArray(famLen)
    buf.get(famBytes)
    val baseLen = buf.int
    if (baseLen < 0 || baseLen > MAX_TEXT_BYTES || buf.remaining() < baseLen + 4) return null
    val baseBytes = ByteArray(baseLen)
    buf.get(baseBytes)
    val annLen = buf.int
    if (annLen < 0 || annLen > MAX_TEXT_BYTES || buf.remaining() < annLen) return null
    val annBytes = ByteArray(annLen)
    buf.get(annBytes)
    return RustDisplayCommand.DrawRuby(
        x = x,
        baselineY = baselineY,
        fontSizePx = fontSizePx,
        widthPx = widthPx,
        argb = argb,
        styleFlags = styleFlags,
        rubyFontSizePx = rubyFontSizePx,
        fontFamily = String(famBytes, Charsets.UTF_8),
        baseText = String(baseBytes, Charsets.UTF_8),
        annotation = String(annBytes, Charsets.UTF_8),
    )
}

private fun decodeInlineBitmap(buf: ByteBuffer): RustDisplayCommand.DrawInlineBitmap? {
    if (buf.remaining() < 28) return null
    val x = buf.float
    val y = buf.float
    val w = buf.float
    val h = buf.float
    val pixelW = buf.int
    val pixelH = buf.int
    val rgbaLen = buf.int
    if (pixelW <= 0 || pixelH <= 0 || rgbaLen <= 0 || rgbaLen > MAX_INLINE_BITMAP_BYTES) return null
    val expected = pixelW.toLong() * pixelH.toLong() * 4L
    if (expected != rgbaLen.toLong() || buf.remaining() < rgbaLen) return null
    val rgba = ByteArray(rgbaLen)
    buf.get(rgba)
    return RustDisplayCommand.DrawInlineBitmap(
        x = x,
        y = y,
        w = w,
        h = h,
        pixelW = pixelW,
        pixelH = pixelH,
        rgba = rgba,
    )
}

private fun decodeMediaCard(buf: ByteBuffer): RustDisplayCommand.DrawMediaCard? {
    if (buf.remaining() < 25) return null
    val x = buf.float
    val y = buf.float
    val w = buf.float
    val h = buf.float
    val mediaKind = buf.get().toInt() and 0xFF
    val resLen = buf.int
    if (resLen < 0 || resLen > MAX_RESOURCE_PATH_BYTES || buf.remaining() < resLen + 4) return null
    val resBytes = ByteArray(resLen)
    buf.get(resBytes)
    val labelLen = buf.int
    if (labelLen < 0 || labelLen > MAX_TEXT_BYTES || buf.remaining() < labelLen) return null
    val labelBytes = ByteArray(labelLen)
    buf.get(labelBytes)
    return RustDisplayCommand.DrawMediaCard(
        x = x,
        y = y,
        w = w,
        h = h,
        mediaKind = mediaKind,
        resourcePath = String(resBytes, Charsets.UTF_8),
        label = String(labelBytes, Charsets.UTF_8),
    )
}

internal class RustDisplayListPainter {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            style = Paint.Style.FILL
        }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scratchRect = RectF()
    private val typefaceCache = HashMap<String, Typeface>(16)
    private val colorCache = HashMap<Long, Int>(32)
    private val inlineBitmapCache = HashMap<Int, Bitmap>(16)

    fun draw(
        canvas: AndroidCanvas,
        displayList: RustDisplayList,
        imageBitmaps: Map<String, Bitmap>,
        viewportWidthPx: Float = displayList.widthPx,
        viewportHeightPx: Float = displayList.heightPx,
        preferredFontFamily: String = "System Serif",
        selectedCustomFont: CustomFont? = null,
        respectPublisherStyles: Boolean = false,
        publisherColorMode: PublisherColorMode = PublisherColorMode.ADAPT_TO_THEME,
        defaultTextArgb: Int = 0xFF1A1A1A.toInt(),
        isDarkTheme: Boolean = false,
        drawBackground: Boolean = false,
    ) {
        val saveCount = canvas.save()
        if (displayList.widthPx > 0f && displayList.heightPx > 0f && viewportWidthPx > 0f && viewportHeightPx > 0f) {
            val scaleX = viewportWidthPx / displayList.widthPx
            val scaleY = viewportHeightPx / displayList.heightPx
            if (abs(scaleX - 1f) > 0.001f || abs(scaleY - 1f) > 0.001f) {
                canvas.scale(scaleX, scaleY)
            }
        }

        if (drawBackground) {
            fillPaint.color = displayList.bgArgb
            canvas.drawRect(0f, 0f, displayList.widthPx, displayList.heightPx, fillPaint)
        }

        var clipDepth = 0
        var lastBaselineY = Float.NaN
        var lastEndX = Float.NaN
        var lastPlannedEndX = Float.NaN
        for (cmd in displayList.commands) {
            when (cmd) {
                is RustDisplayCommand.FillRect -> {
                    fillPaint.color = cmd.argb
                    scratchRect.set(cmd.x, cmd.y, cmd.x + cmd.w, cmd.y + cmd.h)
                    if (cmd.rx > 0f) {
                        canvas.drawRoundRect(scratchRect, cmd.rx, cmd.rx, fillPaint)
                    } else {
                        canvas.drawRect(scratchRect, fillPaint)
                    }
                }

                is RustDisplayCommand.StrokeLine -> {
                    strokePaint.color = cmd.argb
                    strokePaint.strokeWidth = cmd.strokeWidth
                    canvas.drawLine(cmd.x1, cmd.y1, cmd.x2, cmd.y2, strokePaint)
                }

                is RustDisplayCommand.DrawTextRun -> {
                    val sameLine = lastBaselineY.isFinite() && abs(cmd.baselineY - lastBaselineY) <= 1.5f
                    val adjacent =
                        sameLine &&
                            lastPlannedEndX.isFinite() &&
                            abs(cmd.x - lastPlannedEndX) <= cmd.fontSizePx * 0.6f
                    val drawX = if (adjacent) lastEndX else cmd.x
                    val drawnWidth =
                        drawTextRun(
                            canvas = canvas,
                            cmd = cmd,
                            drawX = drawX,
                            maxRightX = displayList.widthPx - 8f,
                            preferredFontFamily = preferredFontFamily,
                            selectedCustomFont = selectedCustomFont,
                            respectPublisherStyles = respectPublisherStyles,
                            publisherColorMode = publisherColorMode,
                            bgArgb = displayList.bgArgb,
                            defaultTextArgb = defaultTextArgb,
                            isDarkTheme = isDarkTheme,
                        )
                    lastBaselineY = cmd.baselineY
                    lastEndX = drawX + drawnWidth
                    lastPlannedEndX = cmd.x + cmd.widthPx
                }

                is RustDisplayCommand.DrawImageRef -> {
                    lastBaselineY = Float.NaN
                    lastEndX = Float.NaN
                    lastPlannedEndX = Float.NaN
                    drawImageRef(canvas, cmd, imageBitmaps)
                }

                is RustDisplayCommand.PushClipRect -> {
                    lastBaselineY = Float.NaN
                    lastEndX = Float.NaN
                    lastPlannedEndX = Float.NaN
                    canvas.save()
                    canvas.clipRect(cmd.x, cmd.y, cmd.x + cmd.w, cmd.y + cmd.h)
                    clipDepth++
                }

                RustDisplayCommand.PopClip -> {
                    lastBaselineY = Float.NaN
                    lastEndX = Float.NaN
                    lastPlannedEndX = Float.NaN
                    if (clipDepth > 0) {
                        canvas.restore()
                        clipDepth--
                    }
                }

                is RustDisplayCommand.DrawRuby -> {
                    val sameLine = lastBaselineY.isFinite() && abs(cmd.baselineY - lastBaselineY) <= 1.5f
                    val adjacent =
                        sameLine &&
                            lastPlannedEndX.isFinite() &&
                            abs(cmd.x - lastPlannedEndX) <= cmd.fontSizePx * 0.6f
                    val drawX = if (adjacent) lastEndX else cmd.x
                    val drawnWidth =
                        drawRuby(
                            canvas = canvas,
                            cmd = cmd,
                            drawX = drawX,
                            preferredFontFamily = preferredFontFamily,
                            selectedCustomFont = selectedCustomFont,
                            respectPublisherStyles = respectPublisherStyles,
                            publisherColorMode = publisherColorMode,
                            bgArgb = displayList.bgArgb,
                            defaultTextArgb = defaultTextArgb,
                            isDarkTheme = isDarkTheme,
                        )
                    lastBaselineY = cmd.baselineY
                    lastEndX = drawX + drawnWidth
                    lastPlannedEndX = cmd.x + cmd.widthPx
                }

                is RustDisplayCommand.DrawInlineBitmap -> {
                    lastBaselineY = Float.NaN
                    lastEndX = Float.NaN
                    lastPlannedEndX = Float.NaN
                    drawInlineBitmap(canvas, cmd)
                }

                is RustDisplayCommand.DrawMediaCard -> {
                    // Rendered interactively by RustMediaOverlay.
                    lastBaselineY = Float.NaN
                    lastEndX = Float.NaN
                    lastPlannedEndX = Float.NaN
                }
            }
        }
        canvas.restoreToCount(saveCount)
    }

    private fun drawTextRun(
        canvas: AndroidCanvas,
        cmd: RustDisplayCommand.DrawTextRun,
        drawX: Float,
        maxRightX: Float,
        preferredFontFamily: String,
        selectedCustomFont: CustomFont?,
        respectPublisherStyles: Boolean,
        publisherColorMode: PublisherColorMode,
        bgArgb: Int,
        defaultTextArgb: Int,
        isDarkTheme: Boolean,
    ): Float {
        textPaint.color =
            resolveTextColorArgb(
                rawArgb = cmd.argb,
                mode = publisherColorMode,
                bgArgb = bgArgb,
                defaultTextArgb = defaultTextArgb,
                isDarkTheme = isDarkTheme,
                isLargeText = cmd.fontSizePx >= 42f,
            )
        textPaint.textSize = cmd.fontSizePx
        textPaint.textScaleX = 1f
        textPaint.isUnderlineText = (cmd.styleFlags and STYLE_UNDERLINE) != 0
        textPaint.isStrikeThruText = (cmd.styleFlags and STYLE_STRIKE) != 0
        textPaint.typeface =
            resolveTypeface(
                styleFlags = cmd.styleFlags,
                cmdFontFamily = cmd.fontFamily,
                preferredFontFamily = preferredFontFamily,
                selectedCustomFont = selectedCustomFont,
                respectPublisherStyles = respectPublisherStyles,
            )
        val measured = textPaint.measureText(cmd.text)
        val avail = (maxRightX - drawX).coerceAtLeast(1f)
        val effectiveWidth =
            if (measured > avail && avail > cmd.fontSizePx * 2f) {
                textPaint.textScaleX = (avail / measured).coerceIn(0.82f, 1f)
                measured * textPaint.textScaleX
            } else {
                measured
            }
        canvas.drawText(cmd.text, drawX, cmd.baselineY, textPaint)
        textPaint.textScaleX = 1f
        return effectiveWidth
    }

    private fun drawImageRef(
        canvas: AndroidCanvas,
        cmd: RustDisplayCommand.DrawImageRef,
        imageBitmaps: Map<String, Bitmap>,
    ) {
        val bmp = imageBitmaps[cmd.resourcePath] ?: return
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0 || cmd.w <= 0f || cmd.h <= 0f) return
        val scale = minOf(cmd.w / bmp.width.toFloat(), cmd.h / bmp.height.toFloat())
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val left = cmd.x + (cmd.w - drawW) * 0.5f
        val top = cmd.y + (cmd.h - drawH) * 0.5f
        scratchRect.set(left, top, left + drawW, top + drawH)
        canvas.drawBitmap(bmp, null, scratchRect, bitmapPaint)
    }

    private fun drawRuby(
        canvas: AndroidCanvas,
        cmd: RustDisplayCommand.DrawRuby,
        drawX: Float,
        preferredFontFamily: String,
        selectedCustomFont: CustomFont?,
        respectPublisherStyles: Boolean,
        publisherColorMode: PublisherColorMode,
        bgArgb: Int,
        defaultTextArgb: Int,
        isDarkTheme: Boolean,
    ): Float {
        val resolvedColor =
            resolveTextColorArgb(
                rawArgb = cmd.argb,
                mode = publisherColorMode,
                bgArgb = bgArgb,
                defaultTextArgb = defaultTextArgb,
                isDarkTheme = isDarkTheme,
                isLargeText = cmd.fontSizePx >= 42f,
            )
        val typeface =
            resolveTypeface(
                styleFlags = cmd.styleFlags,
                cmdFontFamily = cmd.fontFamily,
                preferredFontFamily = preferredFontFamily,
                selectedCustomFont = selectedCustomFont,
                respectPublisherStyles = respectPublisherStyles,
            )
        textPaint.color = resolvedColor
        textPaint.textSize = cmd.fontSizePx
        textPaint.textScaleX = 1f
        textPaint.isUnderlineText = (cmd.styleFlags and STYLE_UNDERLINE) != 0
        textPaint.isStrikeThruText = (cmd.styleFlags and STYLE_STRIKE) != 0
        textPaint.typeface = typeface
        val baseMeasured = textPaint.measureText(cmd.baseText)
        canvas.drawText(cmd.baseText, drawX, cmd.baselineY, textPaint)

        if (cmd.annotation.isNotBlank()) {
            textPaint.isUnderlineText = false
            textPaint.isStrikeThruText = false
            textPaint.textSize = cmd.rubyFontSizePx.coerceAtLeast(8f)
            val isVertical = (cmd.styleFlags and STYLE_VERTICAL) != 0
            if (isVertical) {
                val rubyX = drawX + cmd.fontSizePx * 0.95f
                var charY = cmd.baselineY - cmd.fontSizePx * 0.7f
                for (ch in cmd.annotation) {
                    canvas.drawText(ch.toString(), rubyX, charY, textPaint)
                    charY += cmd.rubyFontSizePx * 1.05f
                }
            } else {
                val annMeasured = textPaint.measureText(cmd.annotation)
                val maxAnnW = (baseMeasured * 1.45f).coerceAtLeast(cmd.fontSizePx)
                val effAnnW =
                    if (annMeasured > maxAnnW && annMeasured > 1f) {
                        textPaint.textScaleX = (maxAnnW / annMeasured).coerceIn(0.75f, 1f)
                        annMeasured * textPaint.textScaleX
                    } else {
                        annMeasured
                    }
                val annX = (drawX + (baseMeasured - effAnnW) * 0.5f).coerceAtLeast(0f)
                val annY = cmd.baselineY - cmd.fontSizePx * 0.92f
                canvas.drawText(cmd.annotation, annX, annY, textPaint)
                textPaint.textScaleX = 1f
            }
        }
        return baseMeasured
    }

    private fun drawInlineBitmap(
        canvas: AndroidCanvas,
        cmd: RustDisplayCommand.DrawInlineBitmap,
    ) {
        if (cmd.w <= 0f || cmd.h <= 0f || cmd.pixelW <= 0 || cmd.pixelH <= 0) return
        val cacheKey = System.identityHashCode(cmd)
        val bmp =
            inlineBitmapCache[cacheKey]?.takeIf { !it.isRecycled }
                ?: run {
                    if (inlineBitmapCache.size >= 48) {
                        inlineBitmapCache.clear()
                    }
                    val created = Bitmap.createBitmap(cmd.pixelW, cmd.pixelH, Bitmap.Config.ARGB_8888)
                    created.copyPixelsFromBuffer(ByteBuffer.wrap(cmd.rgba))
                    inlineBitmapCache[cacheKey] = created
                    created
                }
        scratchRect.set(cmd.x, cmd.y, cmd.x + cmd.w, cmd.y + cmd.h)
        canvas.drawBitmap(bmp, null, scratchRect, bitmapPaint)
    }

    private fun resolveTextColorArgb(
        rawArgb: Int,
        mode: PublisherColorMode,
        bgArgb: Int,
        defaultTextArgb: Int,
        isDarkTheme: Boolean,
        isLargeText: Boolean,
    ): Int {
        if (mode == PublisherColorMode.OFF || rawArgb == defaultTextArgb) return defaultTextArgb
        if (mode == PublisherColorMode.ORIGINAL) return rawArgb
        val opaqueBgArgb = bgArgb or 0xFF000000.toInt()
        val cacheKey =
            (rawArgb.toLong() and 0xFFFF_FFFFL) xor
                ((opaqueBgArgb.toLong() and 0xFFFF_FFFFL) shl 32) xor
                ((defaultTextArgb.toLong() and 0xFFFF_FFFFL) shl 16) xor
                (if (isDarkTheme) 1L else 0L) xor
                (if (isLargeText) 2L else 0L)
        return colorCache.getOrPut(cacheKey) {
            val mapped =
                PublisherColorMapper.mapTextColor(
                    rawArgb = rawArgb,
                    mode = mode,
                    backgroundColor = Color(opaqueBgArgb),
                    defaultTextColor = Color(defaultTextArgb),
                    isDarkTheme = isDarkTheme,
                    isLargeText = isLargeText,
                )
            if (mapped == Color.Unspecified) defaultTextArgb else mapped.toArgb()
        }
    }

    private fun resolveTypeface(
        styleFlags: Int,
        cmdFontFamily: String,
        preferredFontFamily: String,
        selectedCustomFont: CustomFont?,
        respectPublisherStyles: Boolean,
    ): Typeface {
        val isBold = (styleFlags and STYLE_BOLD) != 0
        val isItalic = (styleFlags and STYLE_ITALIC) != 0
        val style =
            when {
                isBold && isItalic -> Typeface.BOLD_ITALIC
                isBold -> Typeface.BOLD
                isItalic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
        val isExplicitMono =
            (styleFlags and STYLE_MONOSPACE) != 0 ||
                cmdFontFamily.contains("mono", ignoreCase = true)
        val cmdLower = cmdFontFamily.trim().lowercase()
        val usePublisherFamily =
            respectPublisherStyles &&
                cmdLower.isNotEmpty() &&
                cmdLower != "serif" &&
                cmdLower != "sans-serif" &&
                cmdLower != "inherit"
        val effectiveFamily =
            when {
                isExplicitMono -> "Monospace"
                usePublisherFamily -> cmdFontFamily.substringBefore(',').trim()
                else -> preferredFontFamily
            }
        val effectiveCustom = if (!isExplicitMono && !usePublisherFamily) selectedCustomFont else null
        val key = "$effectiveFamily|${effectiveCustom?.id.orEmpty()}|$style"
        return typefaceCache.getOrPut(key) {
            SystemFontCatalog.resolveTypeface(
                familyName = effectiveFamily,
                customFont = effectiveCustom,
                style = style,
            )
        }
    }
}

@Composable
fun RustDisplayListPage(
    displayList: RustDisplayList,
    imageBitmaps: Map<String, Bitmap>,
    preferredFontFamily: String = "System Serif",
    selectedCustomFont: CustomFont? = null,
    respectPublisherStyles: Boolean = false,
    publisherColorMode: PublisherColorMode = PublisherColorMode.ADAPT_TO_THEME,
    defaultTextArgb: Int = 0xFF1A1A1A.toInt(),
    isDarkTheme: Boolean = false,
    drawBackground: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val painter = remember { RustDisplayListPainter() }
    Canvas(modifier = modifier) {
        painter.draw(
            canvas = drawContext.canvas.nativeCanvas,
            displayList = displayList,
            imageBitmaps = imageBitmaps,
            viewportWidthPx = size.width,
            viewportHeightPx = size.height,
            preferredFontFamily = preferredFontFamily,
            selectedCustomFont = selectedCustomFont,
            respectPublisherStyles = respectPublisherStyles,
            publisherColorMode = publisherColorMode,
            defaultTextArgb = defaultTextArgb,
            isDarkTheme = isDarkTheme,
            drawBackground = drawBackground,
        )
    }
}
