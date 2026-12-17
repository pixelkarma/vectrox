package com.pixelkarma.vectrox

import kotlin.math.abs

internal class Board(val width: Int = 78, val height: Int = 151) {
    val cells = IntArray(width * height) { cell ->
        val x = cell % width
        val y = cell / width
        if (x == 0 || x == width - 1 || y == 0 || y == height - 1) WALL else OPEN
    }
    val size get() = cells.size
    val interiorSize = (width - 2) * (height - 2)
    var claimed = 0
        private set
    var revision = 0
        private set
    var nextPattern = FIRST_PATTERN
        private set

    fun index(x: Int, y: Int): Int = if (x in 0 until width && y in 0 until height) {
        y * width + x
    } else OUTSIDE

    fun step(cell: Int, direction: Direction) =
        index(cell % width + direction.dx, cell / width + direction.dy)

    fun activeWall(cell: Int): Boolean {
        if (cell == OUTSIDE || cells[cell] != WALL) return false
        val x = cell % width
        val y = cell / width
        for (dy in -1..1) {
            for (dx in -1..1) {
                if (cells.getOrNull(index(x + dx, y + dy)) in OPEN..TRAIL) return true
            }
        }
        return false
    }

    fun nearestWall(cell: Int, safe: (Int) -> Boolean): Int {
        val x = cell % width
        val y = cell / width
        return cells.indices.asSequence().filter { activeWall(it) && safe(it) }
            .minByOrNull { abs(it % width - x) + abs(it / width - y) }
            ?: cells.indices.firstOrNull(::activeWall) ?: cell
    }

    fun restore(values: ByteArray, pattern: Int) {
        require(values.size == size && pattern in FIRST_PATTERN until FIRST_PATTERN + PATTERN_CYCLE)
        for (cell in cells.indices) {
            val value = values[cell].toInt() and 255
            require(value == OPEN || value == WALL || value in FIRST_PATTERN until FIRST_PATTERN + PATTERN_CYCLE)
            val x = cell % width
            val y = cell / width
            if (x == 0 || x == width - 1 || y == 0 || y == height - 1) require(value == WALL)
            cells[cell] = value
        }
        claimed = cells.count { it >= FIRST_PATTERN }
        nextPattern = pattern
        revision++
    }

    // A closed trail divides the board. Space that a Baton can still reach stays open.
    fun closeTrail(trail: List<Int>, batonCells: List<Int>): Int {
        val reachable = BooleanArray(size)
        val queue = IntArray(size)
        var tail = 0
        fun visit(cell: Int) {
            if (cell != OUTSIDE && cells[cell] == OPEN && !reachable[cell]) {
                reachable[cell] = true
                queue[tail++] = cell
            }
        }
        batonCells.forEach(::visit)
        if (tail == 0) {
            trail.forEach { cells[it] = OPEN }
            return 0
        }
        var head = 0
        while (head < tail) {
            val cell = queue[head++]
            for (direction in Direction.entries) visit(step(cell, direction))
        }

        var count = 0
        for (cell in cells.indices) {
            if (cells[cell] == OPEN && !reachable[cell]) {
                cells[cell] = nextPattern
                count++
            }
        }
        trail.forEach { cells[it] = if (count > 0) WALL else OPEN }
        if (count > 0) {
            nextPattern = (nextPattern - FIRST_PATTERN + 1) % PATTERN_CYCLE + FIRST_PATTERN
            claimed += count
            revision++
        }
        return count
    }

    companion object {
        const val OUTSIDE = -1
        const val OPEN = 0
        const val TRAIL = 1
        const val WALL = 2
        const val FIRST_PATTERN = 3
        const val PATTERN_CYCLE = 24
    }
}

internal enum class Direction(val dx: Int, val dy: Int) {
    UP(0, -1), RIGHT(1, 0), DOWN(0, 1), LEFT(-1, 0);

    fun rotate(quarterTurns: Int) = entries[(ordinal + quarterTurns + 4) % 4]
}
