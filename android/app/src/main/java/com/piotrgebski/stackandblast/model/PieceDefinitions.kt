package com.piotrgebski.stackandblast.model

/**
 * All piece shapes. The order of [all], the order of the cells and the weights are part of the
 * Daily Challenge: changing any of them gives Android players different pieces than iOS players.
 */
object PieceDefinitions {

    /** How often pieces of a size appear, shared evenly by the shapes of that size. */
    enum class Category(val weight: Double) {
        MONOMINO(0.10), DOMINO(0.15), TRIOMINO(0.30), TETROMINO(0.30), PENTOMINO(0.15)
    }

    data class Template(val name: String, val cells: List<GridPosition>, val category: Category)

    /** Reads a shape from "row,col" pairs, e.g. `"00 01 11"`. */
    private fun shape(name: String, category: Category, cells: String) =
        Template(name, cells.split(" ").map { GridPosition(it[0].digitToInt(), it[1].digitToInt()) }, category)

    val dot = shape("dot", Category.MONOMINO, "00")
    val dominoH = shape("domino_h", Category.DOMINO, "00 01")
    val dominoV = shape("domino_v", Category.DOMINO, "00 10")
    val lineH3 = shape("line_h3", Category.TRIOMINO, "00 01 02")
    val lineH4 = shape("line_h4", Category.TETROMINO, "00 01 02 03")

    val all: List<Template> = listOf(
        dot,
        dominoH, dominoV,
        lineH3,
        shape("line_v3", Category.TRIOMINO, "00 10 20"),
        shape("l_small_right", Category.TRIOMINO, "00 10 11"),
        shape("l_small_left", Category.TRIOMINO, "01 10 11"),
        shape("l_small_up_right", Category.TRIOMINO, "00 01 10"),
        shape("l_small_up_left", Category.TRIOMINO, "00 01 11"),
        lineH4,
        shape("line_v4", Category.TETROMINO, "00 10 20 30"),
        shape("square", Category.TETROMINO, "00 01 10 11"),
        shape("t_up", Category.TETROMINO, "00 01 02 11"),
        shape("t_down", Category.TETROMINO, "01 10 11 12"),
        shape("t_left", Category.TETROMINO, "00 10 11 20"),
        shape("t_right", Category.TETROMINO, "01 10 11 21"),
        shape("l_right", Category.TETROMINO, "00 10 20 21"),
        shape("l_left", Category.TETROMINO, "01 11 20 21"),
        shape("s_shape", Category.TETROMINO, "01 02 10 11"),
        shape("z_shape", Category.TETROMINO, "00 01 11 12"),
        shape("plus", Category.PENTOMINO, "01 10 11 12 21"),
        shape("u_shape", Category.PENTOMINO, "00 02 10 11 12"),
        shape("large_l_right", Category.PENTOMINO, "00 10 20 30 31"),
        shape("large_l_left", Category.PENTOMINO, "01 11 21 30 31"),
    )

    private val shapeCount: Map<Category, Int> = all.groupingBy { it.category }.eachCount()

    /** Spawn weight of one shape: its size's weight divided by the number of shapes of that size. */
    fun spawnWeight(template: Template): Double =
        template.category.weight / shapeCount.getValue(template.category).toDouble()
}
