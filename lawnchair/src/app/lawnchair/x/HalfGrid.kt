package app.lawnchair.x

/** Positions and sizes are integers measured in half cells. */
data class HalfGrid(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun fits(columns: Int, rows: Int) =
        x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= columns * 2 && y + h <= rows * 2

    fun intersects(other: HalfGrid) =
        x < other.x + other.w && other.x < x + w && y < other.y + other.h && other.y < y + h

    fun move(dx: Int, dy: Int) = copy(x = x + dx, y = y + dy)
}
