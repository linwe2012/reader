package com.linleon.reader.feature.reader.lookup.custom

import android.graphics.Paint
import android.graphics.Typeface
import android.util.Xml
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/**
 * Lightweight, zero-dependency Compose Canvas renderer for self-contained mini SVG diagrams
 * (`<svg>`, `<g>`, `<rect>`, `<line>`, `<circle>`, `<ellipse>`, `<polygon>`, `<polyline>`,
 * `<path>`, `<text>`). Safe on Android and Robolectric unit tests without WebView overhead.
 */
@Composable
internal fun SvgFrameCanvas(
    svgMarkup: String,
    fallbackWidth: Int,
    fallbackHeight: Int,
    modifier: Modifier = Modifier,
) {
    val document =
        remember(svgMarkup, fallbackWidth, fallbackHeight) {
            parseSvgDocument(
                svgMarkup = svgMarkup,
                fallbackWidth = fallbackWidth.coerceAtLeast(1).toFloat(),
                fallbackHeight = fallbackHeight.coerceAtLeast(1).toFloat(),
            )
        }
    Canvas(modifier = modifier) {
        if (document.viewWidth <= 0f || document.viewHeight <= 0f) return@Canvas
        val scale = minOf(size.width / document.viewWidth, size.height / document.viewHeight)
        val offsetX = (size.width - document.viewWidth * scale) / 2f - document.viewMinX * scale
        val offsetY = (size.height - document.viewHeight * scale) / 2f - document.viewMinY * scale
        withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            for (node in document.nodes) {
                drawSvgNode(node)
            }
        }
    }
}

internal data class SvgDocument(
    val viewMinX: Float,
    val viewMinY: Float,
    val viewWidth: Float,
    val viewHeight: Float,
    val nodes: List<SvgNode>,
)

internal data class SvgPaintStyle(
    val fill: Color?,
    val stroke: Color?,
    val strokeWidth: Float,
    val dashArray: FloatArray?,
)

internal sealed interface SvgNode {
    data class Rect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val rx: Float,
        val ry: Float,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class Circle(
        val cx: Float,
        val cy: Float,
        val r: Float,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class Ellipse(
        val cx: Float,
        val cy: Float,
        val rx: Float,
        val ry: Float,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class Poly(
        val points: List<Offset>,
        val closed: Boolean,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class PathNode(
        val pathData: String,
        val style: SvgPaintStyle,
    ) : SvgNode

    data class Text(
        val x: Float,
        val y: Float,
        val text: String,
        val fontSize: Float,
        val bold: Boolean,
        val anchor: Paint.Align,
        val centerVertical: Boolean,
        val fill: Color,
    ) : SvgNode
}

internal fun parseSvgDocument(
    svgMarkup: String,
    fallbackWidth: Float,
    fallbackHeight: Float,
): SvgDocument {
    var minX = 0f
    var minY = 0f
    var viewW = fallbackWidth
    var viewH = fallbackHeight
    val nodes = mutableListOf<SvgNode>()
    val groupAlphaStack = ArrayDeque<Float>().apply { addLast(1f) }
    val groupOffsetStack = ArrayDeque<Offset>().apply { addLast(Offset.Zero) }

    runCatching {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(svgMarkup))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name?.lowercase().orEmpty()
                    val parentAlpha = groupAlphaStack.last()
                    val parentOffset = groupOffsetStack.last()
                    when (tag) {
                        "svg" -> {
                            val vb = parseNumberList(parser.getAttributeValue(null, "viewBox"))
                            if (vb.size == 4 && vb[2] > 0f && vb[3] > 0f) {
                                minX = vb[0]
                                minY = vb[1]
                                viewW = vb[2]
                                viewH = vb[3]
                            } else {
                                viewW = parser.attrFloat("width", fallbackWidth)
                                viewH = parser.attrFloat("height", fallbackHeight)
                            }
                        }
                        "g" -> {
                            val alpha = parentAlpha * parser.attrFloat("opacity", 1f).coerceIn(0f, 1f)
                            val shift = parseTranslate(parser.getAttributeValue(null, "transform"))
                            groupAlphaStack.addLast(alpha)
                            groupOffsetStack.addLast(parentOffset + shift)
                        }
                        "rect" -> parseRectNode(parser, parentOffset, parentAlpha)?.let(nodes::add)
                        "line" -> nodes.add(parseLineNode(parser, parentOffset, parentAlpha))
                        "circle" -> parseCircleNode(parser, parentOffset, parentAlpha)?.let(nodes::add)
                        "ellipse" -> parseEllipseNode(parser, parentOffset, parentAlpha)?.let(nodes::add)
                        "polygon" -> parsePolyNode(parser, closed = true, parentOffset, parentAlpha)?.let(nodes::add)
                        "polyline" -> parsePolyNode(parser, closed = false, parentOffset, parentAlpha)?.let(nodes::add)
                        "path" -> parsePathNode(parser, parentAlpha)?.let(nodes::add)
                        "text" -> parseTextNode(parser, parentOffset, parentAlpha)?.let(nodes::add)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name?.equals("g", ignoreCase = true) == true && groupAlphaStack.size > 1) {
                        groupAlphaStack.removeLast()
                        groupOffsetStack.removeLast()
                    }
                }
            }
            event = parser.next()
        }
    }
    return SvgDocument(minX, minY, viewW, viewH, nodes)
}

private fun parseRectNode(
    parser: XmlPullParser,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Rect? {
    val w = parser.attrFloat("width", 0f)
    val h = parser.attrFloat("height", 0f)
    if (w <= 0f || h <= 0f) return null
    val rx = parser.attrFloat("rx", 0f)
    val ry = parser.attrFloat("ry", rx)
    return SvgNode.Rect(
        x = parser.attrFloat("x", 0f) + offset.x,
        y = parser.attrFloat("y", 0f) + offset.y,
        width = w,
        height = h,
        rx = rx,
        ry = ry,
        style = parseStyle(parser, parentAlpha, defaultFill = Color.Black),
    )
}

private fun parseLineNode(
    parser: XmlPullParser,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Line =
    SvgNode.Line(
        x1 = parser.attrFloat("x1", 0f) + offset.x,
        y1 = parser.attrFloat("y1", 0f) + offset.y,
        x2 = parser.attrFloat("x2", 0f) + offset.x,
        y2 = parser.attrFloat("y2", 0f) + offset.y,
        style = parseStyle(parser, parentAlpha, defaultFill = null),
    )

private fun parseCircleNode(
    parser: XmlPullParser,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Circle? {
    val r = parser.attrFloat("r", 0f)
    if (r <= 0f) return null
    return SvgNode.Circle(
        cx = parser.attrFloat("cx", 0f) + offset.x,
        cy = parser.attrFloat("cy", 0f) + offset.y,
        r = r,
        style = parseStyle(parser, parentAlpha, defaultFill = Color.Black),
    )
}

private fun parseEllipseNode(
    parser: XmlPullParser,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Ellipse? {
    val rx = parser.attrFloat("rx", 0f)
    val ry = parser.attrFloat("ry", 0f)
    if (rx <= 0f || ry <= 0f) return null
    return SvgNode.Ellipse(
        cx = parser.attrFloat("cx", 0f) + offset.x,
        cy = parser.attrFloat("cy", 0f) + offset.y,
        rx = rx,
        ry = ry,
        style = parseStyle(parser, parentAlpha, defaultFill = Color.Black),
    )
}

private fun parsePolyNode(
    parser: XmlPullParser,
    closed: Boolean,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Poly? {
    val nums = parseNumberList(parser.getAttributeValue(null, "points"))
    if (nums.size < 4) return null
    val pts =
        buildList {
            var i = 0
            while (i + 1 < nums.size) {
                add(Offset(nums[i] + offset.x, nums[i + 1] + offset.y))
                i += 2
            }
        }
    return SvgNode.Poly(
        points = pts,
        closed = closed,
        style = parseStyle(parser, parentAlpha, defaultFill = if (closed) Color.Black else null),
    )
}

private fun parsePathNode(
    parser: XmlPullParser,
    parentAlpha: Float,
): SvgNode.PathNode? {
    val d = parser.getAttributeValue(null, "d")?.trim().orEmpty()
    if (d.isEmpty()) return null
    return SvgNode.PathNode(
        pathData = d,
        style = parseStyle(parser, parentAlpha, defaultFill = null),
    )
}

private fun parseTextNode(
    parser: XmlPullParser,
    offset: Offset,
    parentAlpha: Float,
): SvgNode.Text? {
    val x = parser.attrFloat("x", 0f) + offset.x
    val y = parser.attrFloat("y", 0f) + offset.y
    val fontSize = parser.attrFloat("font-size", DEFAULT_FONT_SIZE)
    val weight = parser.getAttributeValue(null, "font-weight").orEmpty().lowercase()
    val bold = weight == "bold" || (weight.toIntOrNull() ?: 400) >= 600
    val anchor =
        when (parser.getAttributeValue(null, "text-anchor")?.lowercase()) {
            "middle" -> Paint.Align.CENTER
            "end" -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }
    val baseline = parser.getAttributeValue(null, "dominant-baseline").orEmpty().lowercase()
    val centerVertical = baseline == "central" || baseline == "middle"
    val opacity = (parentAlpha * parser.attrFloat("opacity", 1f) * parser.attrFloat("fill-opacity", 1f)).coerceIn(0f, 1f)
    val fill = parseSvgColor(parser.getAttributeValue(null, "fill")) ?: Color.Black
    val content = parser.nextText().trim()
    if (content.isEmpty()) return null
    return SvgNode.Text(
        x = x,
        y = y,
        text = content,
        fontSize = fontSize,
        bold = bold,
        anchor = anchor,
        centerVertical = centerVertical,
        fill = fill.copy(alpha = fill.alpha * opacity),
    )
}

private fun parseStyle(
    parser: XmlPullParser,
    parentAlpha: Float,
    defaultFill: Color?,
): SvgPaintStyle {
    val opacity = (parentAlpha * parser.attrFloat("opacity", 1f)).coerceIn(0f, 1f)
    val fillRaw = parser.getAttributeValue(null, "fill")
    val fillBase =
        when {
            fillRaw == null -> defaultFill
            fillRaw.equals("none", ignoreCase = true) -> null
            else -> parseSvgColor(fillRaw)
        }
    val fillAlpha = (opacity * parser.attrFloat("fill-opacity", 1f)).coerceIn(0f, 1f)
    val strokeRaw = parser.getAttributeValue(null, "stroke")
    val strokeBase =
        if (strokeRaw == null || strokeRaw.equals("none", ignoreCase = true)) {
            null
        } else {
            parseSvgColor(strokeRaw)
        }
    val strokeAlpha = (opacity * parser.attrFloat("stroke-opacity", 1f)).coerceIn(0f, 1f)
    val dashNums = parseNumberList(parser.getAttributeValue(null, "stroke-dasharray"))
    val dashArray = if (dashNums.size >= 2) dashNums.toFloatArray() else null
    return SvgPaintStyle(
        fill = fillBase?.copy(alpha = fillBase.alpha * fillAlpha),
        stroke = strokeBase?.copy(alpha = strokeBase.alpha * strokeAlpha),
        strokeWidth = parser.attrFloat("stroke-width", 1f).coerceAtLeast(0.25f),
        dashArray = dashArray,
    )
}

private fun DrawScope.drawSvgNode(node: SvgNode) {
    when (node) {
        is SvgNode.Rect -> drawSvgRect(node)
        is SvgNode.Line -> {
            val strokeColor = node.style.stroke ?: return
            drawLine(
                color = strokeColor,
                start = Offset(node.x1, node.y1),
                end = Offset(node.x2, node.y2),
                strokeWidth = node.style.strokeWidth,
                cap = StrokeCap.Round,
                pathEffect = node.style.dashArray?.let { PathEffect.dashPathEffect(it, 0f) },
            )
        }
        is SvgNode.Circle -> {
            node.style.fill?.let { drawCircle(color = it, radius = node.r, center = Offset(node.cx, node.cy)) }
            node.style.stroke?.let {
                drawCircle(
                    color = it,
                    radius = node.r,
                    center = Offset(node.cx, node.cy),
                    style = node.style.toStroke(),
                )
            }
        }
        is SvgNode.Ellipse -> {
            val topLeft = Offset(node.cx - node.rx, node.cy - node.ry)
            val ellipseSize = Size(node.rx * 2f, node.ry * 2f)
            node.style.fill?.let { drawOval(color = it, topLeft = topLeft, size = ellipseSize) }
            node.style.stroke?.let {
                drawOval(color = it, topLeft = topLeft, size = ellipseSize, style = node.style.toStroke())
            }
        }
        is SvgNode.Poly -> {
            val path =
                Path().apply {
                    moveTo(node.points.first().x, node.points.first().y)
                    for (i in 1 until node.points.size) {
                        lineTo(node.points[i].x, node.points[i].y)
                    }
                    if (node.closed) close()
                }
            node.style.fill?.let { drawPath(path = path, color = it) }
            node.style.stroke?.let { drawPath(path = path, color = it, style = node.style.toStroke()) }
        }
        is SvgNode.PathNode -> {
            val path = parseSvgPathData(node.pathData)
            node.style.fill?.let { drawPath(path = path, color = it) }
            node.style.stroke?.let { drawPath(path = path, color = it, style = node.style.toStroke()) }
        }
        is SvgNode.Text -> drawSvgText(node)
    }
}

private fun DrawScope.drawSvgRect(node: SvgNode.Rect) {
    val topLeft = Offset(node.x, node.y)
    val rectSize = Size(node.width, node.height)
    val corner = CornerRadius(node.rx, node.ry)
    node.style.fill?.let {
        drawRoundRect(color = it, topLeft = topLeft, size = rectSize, cornerRadius = corner)
    }
    node.style.stroke?.let {
        drawRoundRect(
            color = it,
            topLeft = topLeft,
            size = rectSize,
            cornerRadius = corner,
            style = node.style.toStroke(),
        )
    }
}

private fun DrawScope.drawSvgText(node: SvgNode.Text) {
    val argb =
        android.graphics.Color.argb(
            (node.fill.alpha * 255).toInt(),
            (node.fill.red * 255).toInt(),
            (node.fill.green * 255).toInt(),
            (node.fill.blue * 255).toInt(),
        )
    drawIntoCanvas { canvas ->
        val paint =
            Paint().apply {
                color = argb
                textAlign = node.anchor
                textSize = node.fontSize
                isAntiAlias = true
                typeface = if (node.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        val baseline =
            if (node.centerVertical) {
                node.y - (paint.descent() + paint.ascent()) / 2f
            } else {
                node.y
            }
        canvas.nativeCanvas.drawText(node.text, node.x, baseline, paint)
    }
}

private fun SvgPaintStyle.toStroke(): Stroke =
    Stroke(
        width = strokeWidth,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = dashArray?.let { PathEffect.dashPathEffect(it, 0f) },
    )

private fun parseSvgPathData(data: String): Path {
    val path = Path()
    val tokens = PATH_TOKEN_REGEX.findAll(data).map { it.value }.toList()
    var i = 0
    var cmd = ' '
    var curX = 0f
    var curY = 0f
    while (i < tokens.size) {
        val tok = tokens[i]
        if (tok.length == 1 && tok[0].isLetter()) {
            cmd = tok[0]
            i++
            if (cmd == 'Z' || cmd == 'z') {
                path.close()
                continue
            }
        }
        when (cmd) {
            'M', 'm' -> {
                if (i + 1 >= tokens.size) break
                val x = tokens[i++].toFloatOrNull() ?: break
                val y = tokens[i++].toFloatOrNull() ?: break
                curX = if (cmd == 'm') curX + x else x
                curY = if (cmd == 'm') curY + y else y
                path.moveTo(curX, curY)
                cmd = if (cmd == 'm') 'l' else 'L'
            }
            'L', 'l' -> {
                if (i + 1 >= tokens.size) break
                val x = tokens[i++].toFloatOrNull() ?: break
                val y = tokens[i++].toFloatOrNull() ?: break
                curX = if (cmd == 'l') curX + x else x
                curY = if (cmd == 'l') curY + y else y
                path.lineTo(curX, curY)
            }
            'H', 'h' -> {
                val x = tokens[i++].toFloatOrNull() ?: break
                curX = if (cmd == 'h') curX + x else x
                path.lineTo(curX, curY)
            }
            'V', 'v' -> {
                val y = tokens[i++].toFloatOrNull() ?: break
                curY = if (cmd == 'v') curY + y else y
                path.lineTo(curX, curY)
            }
            'Q', 'q' -> {
                if (i + 3 >= tokens.size) break
                val x1 = tokens[i++].toFloatOrNull() ?: break
                val y1 = tokens[i++].toFloatOrNull() ?: break
                val x2 = tokens[i++].toFloatOrNull() ?: break
                val y2 = tokens[i++].toFloatOrNull() ?: break
                val cx1 = if (cmd == 'q') curX + x1 else x1
                val cy1 = if (cmd == 'q') curY + y1 else y1
                curX = if (cmd == 'q') curX + x2 else x2
                curY = if (cmd == 'q') curY + y2 else y2
                path.quadraticTo(cx1, cy1, curX, curY)
            }
            'C', 'c' -> {
                if (i + 5 >= tokens.size) break
                val x1 = tokens[i++].toFloatOrNull() ?: break
                val y1 = tokens[i++].toFloatOrNull() ?: break
                val x2 = tokens[i++].toFloatOrNull() ?: break
                val y2 = tokens[i++].toFloatOrNull() ?: break
                val x3 = tokens[i++].toFloatOrNull() ?: break
                val y3 = tokens[i++].toFloatOrNull() ?: break
                val cx1 = if (cmd == 'c') curX + x1 else x1
                val cy1 = if (cmd == 'c') curY + y1 else y1
                val cx2 = if (cmd == 'c') curX + x2 else x2
                val cy2 = if (cmd == 'c') curY + y2 else y2
                curX = if (cmd == 'c') curX + x3 else x3
                curY = if (cmd == 'c') curY + y3 else y3
                path.cubicTo(cx1, cy1, cx2, cy2, curX, curY)
            }
            else -> i++
        }
    }
    return path
}

private fun XmlPullParser.attrFloat(
    name: String,
    default: Float,
): Float =
    getAttributeValue(null, name)
        ?.trim()
        ?.removeSuffix("px")
        ?.toFloatOrNull()
        ?: default

private fun parseNumberList(raw: String?): List<Float> {
    if (raw.isNullOrBlank()) return emptyList()
    return NUMBER_REGEX.findAll(raw).mapNotNull { it.value.toFloatOrNull() }.toList()
}

private fun parseTranslate(transform: String?): Offset {
    if (transform.isNullOrBlank()) return Offset.Zero
    val match = TRANSLATE_REGEX.find(transform) ?: return Offset.Zero
    val nums = parseNumberList(match.groupValues[1])
    return Offset(nums.getOrElse(0) { 0f }, nums.getOrElse(1) { 0f })
}

private fun parseSvgColor(raw: String?): Color? {
    val trimmed = raw?.trim()?.lowercase().orEmpty()
    if (trimmed.isEmpty() || trimmed == "none" || trimmed == "transparent") return null
    if (trimmed.startsWith("#")) {
        val hex = trimmed.removePrefix("#")
        val argb =
            when (hex.length) {
                3 -> {
                    val r = hex[0].toString().repeat(2)
                    val g = hex[1].toString().repeat(2)
                    val b = hex[2].toString().repeat(2)
                    ("ff$r$g$b").toLongOrNull(16)
                }
                6 -> ("ff$hex").toLongOrNull(16)
                8 -> hex.toLongOrNull(16)
                else -> null
            } ?: return null
        return Color(argb.toInt())
    }
    return NAMED_COLORS[trimmed]
}

private const val DEFAULT_FONT_SIZE = 12f
private val NUMBER_REGEX = Regex("[-+]?(?:\\d+\\.\\d+|\\d+|\\.\\d+)")
private val PATH_TOKEN_REGEX = Regex("[MmLlHhVvQqCcZz]|[-+]?(?:\\d+\\.\\d+|\\d+|\\.\\d+)")
private val TRANSLATE_REGEX = Regex("translate\\(([^)]+)\\)", RegexOption.IGNORE_CASE)
private val NAMED_COLORS =
    mapOf(
        "black" to Color.Black,
        "white" to Color.White,
        "red" to Color(0xFFD32F2F),
        "green" to Color(0xFF2E7D32),
        "blue" to Color(0xFF1976D2),
        "gold" to Color(0xFFD4AF37),
        "gray" to Color(0xFF808080),
        "grey" to Color(0xFF808080),
    )
