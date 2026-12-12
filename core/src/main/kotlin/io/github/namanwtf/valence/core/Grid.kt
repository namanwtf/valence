package io.github.namanwtf.valence.core

/** A home screen grid: columns by rows of cells. */
data class Grid(val columns: Int, val rows: Int) {
    init {
        require(columns in 2..12 && rows in 2..12) { "grid out of range: ${columns}x$rows" }
    }

    val cells: Int get() = columns * rows
}
