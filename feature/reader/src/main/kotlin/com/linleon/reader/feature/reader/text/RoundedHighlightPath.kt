package com.linleon.reader.feature.reader.text

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Axis-aligned bounding box for one highlighted line segment in local text coordinates. */
internal data class HighlightLineBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** 2D point in local text coordinates used to construct orthogonal highlight contours. */
internal data class HighlightPoint(
    val x: Float,
    val y: Float,
)

/**
 * Extracts per-line highlight boxes for [range] from a Compose [TextLayoutResult], expanding
 * horizontally by [padH] (clamped to `[0f, maxWidth]`) while keeping exact vertical line bounds
 * so consecutive lines touch cleanly without overlap.
 */
internal fun extractHighlightLineBoxes(
    layout: TextLayoutResult,
    range: IntRange,
    padH: Float,
    maxWidth: Float,
): List<HighlightLineBox> {
    val textLen = layout.layoutInput.text.length
    if (textLen <= 0 || range.isEmpty()) return emptyList()
    val safeStart = range.first.coerceIn(0, textLen - 1)
    val safeEnd = range.last.coerceIn(safeStart, textLen - 1)
    val startLine = layout.getLineForOffset(safeStart)
    val endLine = layout.getLineForOffset(safeEnd)
    val boxes = ArrayList<HighlightLineBox>(endLine - startLine + 1)
    for (line in startLine..endLine) {
        val lineStart = max(safeStart, layout.getLineStart(line))
        val lineEndExclusive = layout.getLineEnd(line, visibleEnd = true)
        val lineEnd = min(safeEnd, (lineEndExclusive - 1).coerceAtLeast(lineStart))
        if (lineEnd < lineStart) continue
        var minLeft = Float.MAX_VALUE
        var maxRight = -Float.MAX_VALUE
        for (ch in lineStart..lineEnd) {
            val box = layout.getBoundingBox(ch)
            if (box.right > box.left) {
                if (box.left < minLeft) minLeft = box.left
                if (box.right > maxRight) maxRight = box.right
            }
        }
        if (minLeft < maxRight) {
            val left = (minLeft - padH).coerceAtLeast(0f)
            val right = (maxRight + padH).coerceAtMost(maxWidth.coerceAtLeast(left))
            val top = layout.getLineTop(line)
            val bottom = layout.getLineBottom(line)
            if (right > left && bottom > top) {
                boxes += HighlightLineBox(left = left, top = top, right = right, bottom = bottom)
            }
        }
    }
    return boxes
}

/**
 * Merges overlapping or adjacent [IntRange]s so multiple highlights of the same style never
 * double-darken when drawn.
 */
internal fun mergeOverlappingRanges(ranges: List<IntRange>): List<IntRange> {
    val nonEmpty = ranges.filter { !it.isEmpty() }.sortedWith(compareBy<IntRange> { it.first }.thenBy { it.last })
    if (nonEmpty.size <= 1) return nonEmpty
    val merged = ArrayList<IntRange>(nonEmpty.size)
    var curStart = nonEmpty[0].first
    var curEnd = nonEmpty[0].last
    for (i in 1 until nonEmpty.size) {
        val next = nonEmpty[i]
        if (next.first <= curEnd + 1) {
            curEnd = max(curEnd, next.last)
        } else {
            merged += curStart..curEnd
            curStart = next.first
            curEnd = next.last
        }
    }
    merged += curStart..curEnd
    return merged
}

/**
 * Groups line boxes into vertically & horizontally connected bands, normalizes shared seams to
 * eliminate any vertical overlap, snaps nearly-aligned side edges, and returns minimal closed
 * orthogonal polygons (one per connected group).
 */
internal fun buildHighlightPolygons(
    rawBoxes: List<HighlightLineBox>,
    padV: Float = 0f,
    minTop: Float = 0f,
    edgeSnapTolerancePx: Float = 2f,
    verticalJoinTolerancePx: Float = 4f,
): List<List<HighlightPoint>> {
    val valid =
        rawBoxes
            .filter { it.width > EPS && it.height > EPS }
            .sortedWith(compareBy<HighlightLineBox> { it.top }.thenBy { it.left })
    if (valid.isEmpty()) return emptyList()

    // Merge boxes that belong to the same visual line (e.g., multiple DOM inline runs on one line).
    val lineMerged = ArrayList<HighlightLineBox>(valid.size)
    for (box in valid) {
        val prev = lineMerged.lastOrNull()
        if (prev != null && isSameVisualLine(prev, box)) {
            lineMerged[lineMerged.lastIndex] =
                HighlightLineBox(
                    left = min(prev.left, box.left),
                    top = min(prev.top, box.top),
                    right = max(prev.right, box.right),
                    bottom = max(prev.bottom, box.bottom),
                )
        } else {
            lineMerged += box
        }
    }

    // Partition into vertically & horizontally connected groups.
    val groups = ArrayList<MutableList<HighlightLineBox>>()
    for (box in lineMerged) {
        val currentGroup = groups.lastOrNull()
        val prev = currentGroup?.lastOrNull()
        if (prev != null && canConnectVertically(prev, box, verticalJoinTolerancePx)) {
            currentGroup += box
        } else {
            groups += mutableListOf(box)
        }
    }

    return groups.mapNotNull { group ->
        val normalized = normalizeGroup(group, padV = padV, minTop = minTop, edgeSnapTolerancePx = edgeSnapTolerancePx)
        traceOrthogonalPolygon(normalized).takeIf { it.size >= 4 }
    }
}

/**
 * Builds a single Compose [Path] containing all connected rounded highlight polygons for [rawBoxes].
 * Both convex outer corners (start, end, step-outs) and concave inner junctions (where a wider line
 * meets a narrower line) are smoothly rounded with circular cubic Bézier arcs.
 */
internal fun buildRoundedHighlightPath(
    rawBoxes: List<HighlightLineBox>,
    cornerRadiusPx: Float,
    padV: Float = 0f,
    minTop: Float = 0f,
    edgeSnapTolerancePx: Float = 2f,
    verticalJoinTolerancePx: Float = 4f,
): Path {
    val path = Path()
    val polygons =
        buildHighlightPolygons(
            rawBoxes = rawBoxes,
            padV = padV,
            minTop = minTop,
            edgeSnapTolerancePx = edgeSnapTolerancePx,
            verticalJoinTolerancePx = verticalJoinTolerancePx,
        )
    for (polygon in polygons) {
        appendRoundedPolygon(path, polygon, cornerRadiusPx.coerceAtLeast(0f))
    }
    return path
}

private fun isSameVisualLine(
    a: HighlightLineBox,
    b: HighlightLineBox,
): Boolean {
    val verticalOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
    val minHeight = min(a.height, b.height)
    return verticalOverlap > minHeight * 0.5f
}

private fun canConnectVertically(
    prev: HighlightLineBox,
    curr: HighlightLineBox,
    verticalJoinTolerancePx: Float,
): Boolean {
    val verticalGap = curr.top - prev.bottom
    if (verticalGap > verticalJoinTolerancePx) return false
    val horizontalOverlap = min(prev.right, curr.right) - max(prev.left, curr.left)
    return horizontalOverlap >= MIN_HORIZONTAL_OVERLAP_PX
}

internal fun normalizeGroup(
    group: List<HighlightLineBox>,
    padV: Float,
    minTop: Float,
    edgeSnapTolerancePx: Float,
): List<HighlightLineBox> {
    if (group.isEmpty()) return emptyList()
    val lefts = FloatArray(group.size) { group[it].left }
    val rights = FloatArray(group.size) { group[it].right }
    val tops = FloatArray(group.size) { group[it].top }
    val bottoms = FloatArray(group.size) { group[it].bottom }

    // Apply vertical padding only to exposed outer top and outer bottom of the group.
    tops[0] = (tops[0] - padV).coerceAtLeast(minTop)
    bottoms[group.lastIndex] = bottoms[group.lastIndex] + padV

    // Snap consecutive line seams to their exact midpoint so there is zero overlap and zero gap.
    for (i in 0 until group.lastIndex) {
        val seamY = (bottoms[i] + tops[i + 1]) * 0.5f
        bottoms[i] = seamY
        tops[i + 1] = seamY
    }

    // Snap nearly-aligned consecutive left/right edges to avoid micro-jogs on wrapped lines.
    if (edgeSnapTolerancePx > 0f && group.size > 1) {
        var runStart = 0
        while (runStart < group.size) {
            var runEnd = runStart
            var minLeft = lefts[runStart]
            while (runEnd + 1 < group.size && abs(lefts[runEnd + 1] - lefts[runEnd]) <= edgeSnapTolerancePx) {
                runEnd++
                minLeft = min(minLeft, lefts[runEnd])
            }
            if (runEnd > runStart) {
                for (k in runStart..runEnd) lefts[k] = minLeft
            }
            runStart = runEnd + 1
        }

        runStart = 0
        while (runStart < group.size) {
            var runEnd = runStart
            var maxRight = rights[runStart]
            while (runEnd + 1 < group.size && abs(rights[runEnd + 1] - rights[runEnd]) <= edgeSnapTolerancePx) {
                runEnd++
                maxRight = max(maxRight, rights[runEnd])
            }
            if (runEnd > runStart) {
                for (k in runStart..runEnd) rights[k] = maxRight
            }
            runStart = runEnd + 1
        }
    }

    return List(group.size) { i ->
        HighlightLineBox(
            left = lefts[i],
            top = tops[i],
            right = rights[i],
            bottom = bottoms[i],
        )
    }
}

private fun traceOrthogonalPolygon(boxes: List<HighlightLineBox>): List<HighlightPoint> {
    if (boxes.isEmpty()) return emptyList()
    val raw = ArrayList<HighlightPoint>(boxes.size * 4)
    for (box in boxes) {
        raw += HighlightPoint(box.left, box.top)
        raw += HighlightPoint(box.left, box.bottom)
    }
    for (i in boxes.lastIndex downTo 0) {
        val box = boxes[i]
        raw += HighlightPoint(box.right, box.bottom)
        raw += HighlightPoint(box.right, box.top)
    }
    return simplifyOrthogonalPolygon(raw)
}

private fun simplifyOrthogonalPolygon(points: List<HighlightPoint>): List<HighlightPoint> {
    var current = points.toMutableList()
    var changed = true
    while (changed && current.size >= 3) {
        changed = false
        // 1. Remove consecutive duplicates (including wrap-around).
        val deduped = ArrayList<HighlightPoint>(current.size)
        for (pt in current) {
            val prev = deduped.lastOrNull()
            if (prev == null || abs(pt.x - prev.x) > EPS || abs(pt.y - prev.y) > EPS) {
                deduped += pt
            } else {
                changed = true
            }
        }
        while (deduped.size >= 2 &&
            abs(deduped.first().x - deduped.last().x) <= EPS &&
            abs(deduped.first().y - deduped.last().y) <= EPS
        ) {
            deduped.removeAt(deduped.lastIndex)
            changed = true
        }
        current = deduped
        if (current.size < 3) break

        // 2. Remove collinear intermediate vertices on horizontal or vertical segments.
        val simplified = ArrayList<HighlightPoint>(current.size)
        val n = current.size
        for (i in 0 until n) {
            val prev = current[(i - 1 + n) % n]
            val pt = current[i]
            val next = current[(i + 1) % n]
            val sameX = abs(prev.x - pt.x) <= EPS && abs(pt.x - next.x) <= EPS
            val sameY = abs(prev.y - pt.y) <= EPS && abs(pt.y - next.y) <= EPS
            if (sameX || sameY) {
                changed = true
            } else {
                simplified += pt
            }
        }
        current = simplified
    }
    return current
}

private fun appendRoundedPolygon(
    path: Path,
    vertices: List<HighlightPoint>,
    cornerRadiusPx: Float,
) {
    val n = vertices.size
    if (n < 3) return
    for (i in 0 until n) {
        val prev = vertices[(i - 1 + n) % n]
        val curr = vertices[i]
        val next = vertices[(i + 1) % n]

        val dxIn = prev.x - curr.x
        val dyIn = prev.y - curr.y
        val lenIn = hypot(dxIn, dyIn)

        val dxOut = next.x - curr.x
        val dyOut = next.y - curr.y
        val lenOut = hypot(dxOut, dyOut)

        if (lenIn <= EPS || lenOut <= EPS) continue

        val r = minOf(cornerRadiusPx, lenIn * 0.5f, lenOut * 0.5f)
        val pInX = curr.x + (dxIn / lenIn) * r
        val pInY = curr.y + (dyIn / lenIn) * r
        val pOutX = curr.x + (dxOut / lenOut) * r
        val pOutY = curr.y + (dyOut / lenOut) * r

        if (i == 0) {
            path.moveTo(pInX, pInY)
        } else {
            path.lineTo(pInX, pInY)
        }

        if (r > EPS) {
            val c1X = pInX + (curr.x - pInX) * CIRCLE_BEZIER_KAPPA
            val c1Y = pInY + (curr.y - pInY) * CIRCLE_BEZIER_KAPPA
            val c2X = pOutX + (curr.x - pOutX) * CIRCLE_BEZIER_KAPPA
            val c2Y = pOutY + (curr.y - pOutY) * CIRCLE_BEZIER_KAPPA
            path.cubicTo(c1X, c1Y, c2X, c2Y, pOutX, pOutY)
        } else {
            path.lineTo(curr.x, curr.y)
        }
    }
    path.close()
}

private const val EPS = 0.01f
private const val MIN_HORIZONTAL_OVERLAP_PX = 1f
private const val CIRCLE_BEZIER_KAPPA = 0.55228475f
