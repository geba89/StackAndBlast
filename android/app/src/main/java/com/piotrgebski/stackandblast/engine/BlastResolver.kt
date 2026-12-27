package com.piotrgebski.stackandblast.engine

import com.piotrgebski.stackandblast.model.BlastEvent
import com.piotrgebski.stackandblast.model.Block
import com.piotrgebski.stackandblast.model.Grid
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.PushedBlock
import kotlin.math.abs

/** Finds groups that blast, clears them and pushes the blocks around them outward. */
internal object BlastResolver {
    private val directions = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1) // up, down, left, right

    /**
     * Resolve one step of a blast, changing [grid]. Every group is found and cleared before
     * anything is pushed; otherwise one blast could tear apart another that already qualified.
     *
     * @param touching if given, only groups containing one of these blocks count. Chains pass the
     *   blocks that were just pushed, so nothing explodes without a visible cause.
     */
    fun resolve(grid: Grid, cascadeLevel: Int, minGroupSize: Int, touching: Set<Long>? = null): List<BlastEvent> {
        val visited = HashSet<GridPosition>()
        val groups = mutableListOf<Pair<List<GridPosition>, List<Block>>>()
        for (row in grid.indices) for (col in grid[row].indices) {
            val start = GridPosition(row, col)
            if (start in visited || grid[row][col] == null) continue
            val cells = floodFill(start, grid, visited)
            if (cells.size < minGroupSize) continue
            val blocks = cells.map { grid[it.row][it.col]!! }
            if (touching != null && blocks.none { it.id in touching }) continue
            groups += cells to blocks
        }
        for ((cells, _) in groups) for (cell in cells) grid[cell.row][cell.col] = null
        return groups.map { (cells, blocks) ->
            BlastEvent(
                clearedPositions = cells,
                clearedBlockIds = blocks.map { it.id },
                groupColor = blocks[0].color,
                cascadeLevel = cascadeLevel,
                pushedBlocks = pushNeighbours(cells.toSet(), grid),
            )
        }
    }

    /** All blocks of the same colour connected to [start], breadth first. */
    private fun floodFill(start: GridPosition, grid: Grid, visited: MutableSet<GridPosition>): List<GridPosition> {
        val color = grid[start.row][start.col]!!.color
        val group = mutableListOf(start)
        visited += start
        var next = 0
        while (next < group.size) {
            val current = group[next++]
            for ((dRow, dCol) in directions) {
                val neighbour = GridPosition(current.row + dRow, current.col + dCol)
                if (!neighbour.isValid(grid.size) || neighbour in visited) continue
                if (grid[neighbour.row][neighbour.col]?.color != color) continue
                visited += neighbour
                group += neighbour
            }
        }
        return group
    }

    /** Push every block next to the cleared cells one cell away from the middle of the blast. */
    private fun pushNeighbours(cleared: Set<GridPosition>, grid: Grid): List<PushedBlock> {
        val centerRow = cleared.sumOf { it.row }.toDouble() / cleared.size
        val centerCol = cleared.sumOf { it.col }.toDouble() / cleared.size
        val neighbours = LinkedHashSet<GridPosition>()
        for (cell in cleared) for ((dRow, dCol) in directions) {
            val neighbour = GridPosition(cell.row + dRow, cell.col + dCol)
            if (neighbour.isValid(grid.size) && neighbour !in cleared && grid[neighbour.row][neighbour.col] != null) {
                neighbours += neighbour
            }
        }
        // Farthest first, then reading order: a fixed order, so every phone gets the same result
        val ordered = neighbours.sortedWith(
            compareByDescending<GridPosition> { abs(it.row - centerRow) + abs(it.col - centerCol) }
                .thenBy { it.row }.thenBy { it.col }
        )
        val pushed = mutableListOf<PushedBlock>()
        val movedIds = HashSet<Long>()
        for (cell in ordered) {
            // A block moves at most once per blast; an earlier push may have moved it, or
            // moved another block into this cell
            val block = grid[cell.row][cell.col] ?: continue
            if (block.id in movedIds) continue
            val dRow = cell.row - centerRow
            val dCol = cell.col - centerCol
            val line = if (abs(dRow) >= abs(dCol)) {
                pushLine(cell, if (dRow >= 0) 1 else -1, 0, grid)
            } else {
                pushLine(cell, 0, if (dCol >= 0) 1 else -1, grid)
            }
            pushed += line
            line.mapTo(movedIds) { it.blockId }
        }
        return pushed
    }

    /** Shift [start] and all blocks directly behind it by one cell; the last may fall off the board. */
    private fun pushLine(start: GridPosition, dRow: Int, dCol: Int, grid: Grid): List<PushedBlock> {
        val line = mutableListOf<GridPosition>()
        var current = start
        while (current.isValid(grid.size) && grid[current.row][current.col] != null) {
            line += current
            current = GridPosition(current.row + dRow, current.col + dCol)
        }
        // From the far end, so no block is overwritten
        return line.asReversed().map { from ->
            val block = grid[from.row][from.col]!!
            val to = GridPosition(from.row + dRow, from.col + dCol).takeIf { it.isValid(grid.size) }
            grid[from.row][from.col] = null
            if (to != null) grid[to.row][to.col] = block.copy(position = to)
            PushedBlock(block.id, from, to)
        }
    }
}
