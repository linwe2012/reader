package com.linleon.reader.feature.reader.ir

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.graphics.Canvas as AndroidCanvas

private const val RBDL_HEADER_LEN = 24
private const val RBDL_VERSION = 1
private const val OP_FILL_RECT: Byte = 1
private const val OP_STROKE_LINE: Byte = 2
private const val OP_DRAW_TEXT_RUN: Byte = 3
private const val OP_DRAW_IMAGE_REF: Byte = 4
private const val OP_PUSH_CLIP_RECT: Byte = 5
private const val OP_POP_CLIP: Byte = 6

private const val STYLE_BOLD = 1 shl 0
private const val STYLE_ITALIC = 1 shl 1
private const val STYLE_UNDERLINE = 1 shl 2
private const val STYLE_STRIKE = 1 shl 3
private const val STYLE_MONOSPACE = 1 shl 5

private const val MAX_COMMANDS = 1_000_000
private const val MAX_FONT_FAMILY_BYTES = 1024
private const val MAX_TEXT_BYTES = 4 * 1024 * 1024
private const val MAX_RESOURCE_PATH_BYTES = 64 * 1024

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
}

data class RustDisplayList(
    val widthPx: Float,
    val heightPx: Float,
    val bgArgb: Int,
    val commands: List<RustDisplayCommand>,
)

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
    private val typefaceCache = HashMap<Int, Typeface>(12)

    fun draw(
        canvas: AndroidCanvas,
        displayList: RustDisplayList,
        imageBitmaps: Map<String, Bitmap>,
    ) {
        val saveCount = canvas.save()
        if (displayList.widthPx > 0f && displayList.heightPx > 0f) {
            val scaleX = canvas.width.toFloat() / displayList.widthPx
            val scaleY = canvas.height.toFloat() / displayList.heightPx
            if (scaleX > 0f && scaleY > 0f && (scaleX != 1f || scaleY != 1f)) {
                canvas.scale(scaleX, scaleY)
            }
        }

        fillPaint.color = displayList.bgArgb
        canvas.drawRect(0f, 0f, displayList.widthPx, displayList.heightPx, fillPaint)

        var clipDepth = 0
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

                is RustDisplayCommand.DrawTextRun -> drawTextRun(canvas, cmd)

                is RustDisplayCommand.DrawImageRef -> drawImageRef(canvas, cmd, imageBitmaps)

                is RustDisplayCommand.PushClipRect -> {
                    canvas.save()
                    canvas.clipRect(cmd.x, cmd.y, cmd.x + cmd.w, cmd.y + cmd.h)
                    clipDepth++
                }

                RustDisplayCommand.PopClip -> {
                    if (clipDepth > 0) {
                        canvas.restore()
                        clipDepth--
                    }
                }
            }
        }
        canvas.restoreToCount(saveCount)
    }

    private fun drawTextRun(
        canvas: AndroidCanvas,
        cmd: RustDisplayCommand.DrawTextRun,
    ) {
        textPaint.color = cmd.argb
        textPaint.textSize = cmd.fontSizePx
        textPaint.isUnderlineText = (cmd.styleFlags and STYLE_UNDERLINE) != 0
        textPaint.isStrikeThruText = (cmd.styleFlags and STYLE_STRIKE) != 0
        textPaint.typeface = resolveTypeface(cmd.styleFlags, cmd.fontFamily)
        canvas.drawText(cmd.text, cmd.x, cmd.baselineY, textPaint)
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

    private fun resolveTypeface(
        styleFlags: Int,
        fontFamily: String,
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
        val familyBucket =
            when {
                (styleFlags and STYLE_MONOSPACE) != 0 ||
                    fontFamily.contains("mono", ignoreCase = true) -> 2

                fontFamily.contains("sans", ignoreCase = true) -> 1
                else -> 0 // serif default for book prose
            }
        val key = (familyBucket shl 2) or style
        return typefaceCache.getOrPut(key) {
            val base =
                when (familyBucket) {
                    2 -> Typeface.MONOSPACE
                    1 -> Typeface.SANS_SERIF
                    else -> Typeface.SERIF
                }
            Typeface.create(base, style)
        }
    }
}

@Composable
fun RustDisplayListPage(
    displayList: RustDisplayList,
    imageBitmaps: Map<String, Bitmap>,
    modifier: Modifier = Modifier,
) {
    val painter = remember { RustDisplayListPainter() }
    Canvas(modifier = modifier) {
        painter.draw(
            canvas = drawContext.canvas.nativeCanvas,
            displayList = displayList,
            imageBitmaps = imageBitmaps,
        )
    }
}
