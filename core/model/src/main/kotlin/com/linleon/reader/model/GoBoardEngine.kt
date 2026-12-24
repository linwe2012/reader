package com.linleon.reader.model

/** Stone color on a Go board. */
enum class StoneColor {
    BLACK,
    WHITE,
    ;

    val opposite: StoneColor
        get() = if (this == BLACK) WHITE else BLACK
}

/** Zero-indexed board intersection coordinate where `x` grows right and `y` grows down. */
data class GoPoint(
    val x: Int,
    val y: Int,
)

/** Optional annotation overlay drawn on an intersection for teaching diagrams. */
enum class GoMarkerType {
    LIBERTY,
    DANGER,
    FORBIDDEN_KO,
    TRIANGLE,
    CIRCLE,
}

/** Visual highlight attached to a board intersection at a specific step. */
data class GoMarker(
    val point: GoPoint,
    val type: GoMarkerType,
)

/** A single animated move inside a [DictionaryVisual.GoBoard] sequence. */
data class GoStep(
    val color: StoneColor,
    val point: GoPoint,
    val note: LocalizedDictText,
    val markers: List<GoMarker> = emptyList(),
)

/** Result of inspecting one connected stone group on a board. */
data class GoGroupInfo(
    val stones: Set<GoPoint>,
    val liberties: Set<GoPoint>,
)

/** Immutable board state corresponding to step `stepIndex` (0 = initial setup). */
data class GoBoardSnapshot(
    val boardSize: Int,
    val stepIndex: Int,
    val stones: Map<GoPoint, StoneColor>,
    val lastMove: GoPoint?,
    val lastMoveColor: StoneColor?,
    val capturedLastMove: Set<GoPoint>,
    val moveNumbers: Map<GoPoint, Int>,
    val markers: List<GoMarker>,
    val note: LocalizedDictText?,
)

/** Pure Go board simulation engine supporting liberty counting, captures, and legality checks. */
object GoBoardEngine {
    private val ORTHO_DELTAS =
        listOf(
            GoPoint(-1, 0),
            GoPoint(1, 0),
            GoPoint(0, -1),
            GoPoint(0, 1),
        )

    fun inBounds(
        size: Int,
        point: GoPoint,
    ): Boolean = point.x in 0 until size && point.y in 0 until size

    fun neighbors(
        size: Int,
        point: GoPoint,
    ): List<GoPoint> =
        ORTHO_DELTAS
            .map { GoPoint(point.x + it.x, point.y + it.y) }
            .filter { inBounds(size, it) }

    fun groupAndLiberties(
        size: Int,
        board: Map<GoPoint, StoneColor>,
        start: GoPoint,
    ): GoGroupInfo {
        val color = requireNotNull(board[start]) { "No stone at $start" }
        val visited = mutableSetOf(start)
        val liberties = mutableSetOf<GoPoint>()
        val stack = ArrayDeque<GoPoint>()
        stack.addLast(start)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            for (nb in neighbors(size, current)) {
                val occupant = board[nb]
                when {
                    occupant == null -> liberties.add(nb)
                    occupant == color && visited.add(nb) -> stack.addLast(nb)
                }
            }
        }
        return GoGroupInfo(stones = visited, liberties = liberties)
    }

    /**
     * Applies a single legal move to [board] and returns the next board along with captured stones.
     * Throws [IllegalArgumentException] for out-of-bounds, occupied, or illegal suicide moves.
     */
    fun applyMove(
        size: Int,
        board: Map<GoPoint, StoneColor>,
        color: StoneColor,
        point: GoPoint,
    ): Pair<Map<GoPoint, StoneColor>, Set<GoPoint>> {
        require(inBounds(size, point)) { "Point $point out of bounds for board size $size" }
        require(point !in board) { "Intersection $point is already occupied" }

        val next = board.toMutableMap()
        next[point] = color
        val opponent = color.opposite
        val captured = mutableSetOf<GoPoint>()

        for (nb in neighbors(size, point)) {
            if (next[nb] == opponent) {
                val group = groupAndLiberties(size, next, nb)
                if (group.liberties.isEmpty()) {
                    captured.addAll(group.stones)
                }
            }
        }
        for (stone in captured) {
            next.remove(stone)
        }
        val selfGroup = groupAndLiberties(size, next, point)
        require(selfGroup.liberties.isNotEmpty()) { "Illegal suicide move $color at $point" }
        return next to captured
    }

    fun initialBoard(
        entryId: String,
        visual: DictionaryVisual.GoBoard,
    ): Map<GoPoint, StoneColor> {
        val board = mutableMapOf<GoPoint, StoneColor>()
        for (pt in visual.initialBlack) {
            require(inBounds(visual.boardSize, pt)) { "$entryId: black stone $pt out of bounds" }
            require(board.put(pt, StoneColor.BLACK) == null) { "$entryId: duplicate stone at $pt" }
        }
        for (pt in visual.initialWhite) {
            require(inBounds(visual.boardSize, pt)) { "$entryId: white stone $pt out of bounds" }
            require(board.put(pt, StoneColor.WHITE) == null) { "$entryId: overlapping stone at $pt" }
        }
        for (pt in board.keys) {
            val group = groupAndLiberties(visual.boardSize, board, pt)
            require(group.liberties.isNotEmpty()) { "$entryId: initial group at $pt has zero liberties" }
        }
        return board
    }

    fun simulate(
        entryId: String,
        visual: DictionaryVisual.GoBoard,
    ): List<GoBoardSnapshot> {
        var currentBoard = initialBoard(entryId, visual)
        val moveNumbers = mutableMapOf<GoPoint, Int>()
        val snapshots = mutableListOf<GoBoardSnapshot>()

        snapshots.add(
            GoBoardSnapshot(
                boardSize = visual.boardSize,
                stepIndex = 0,
                stones = currentBoard.toMap(),
                lastMove = null,
                lastMoveColor = null,
                capturedLastMove = emptySet(),
                moveNumbers = emptyMap(),
                markers = visual.initialMarkers,
                note = visual.initialNote,
            ),
        )

        visual.steps.forEachIndexed { idx, step ->
            val (nextBoard, captured) = applyMove(visual.boardSize, currentBoard, step.color, step.point)
            for (stone in captured) {
                moveNumbers.remove(stone)
            }
            moveNumbers[step.point] = idx + 1
            currentBoard = nextBoard
            snapshots.add(
                GoBoardSnapshot(
                    boardSize = visual.boardSize,
                    stepIndex = idx + 1,
                    stones = currentBoard.toMap(),
                    lastMove = step.point,
                    lastMoveColor = step.color,
                    capturedLastMove = captured,
                    moveNumbers = moveNumbers.toMap(),
                    markers = step.markers,
                    note = step.note,
                ),
            )
        }
        return snapshots
    }
}
