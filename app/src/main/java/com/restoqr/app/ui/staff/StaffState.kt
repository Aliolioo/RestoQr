package com.restoqr.app.ui.staff

import com.google.firebase.Timestamp
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.isPaid
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.TableShape
import com.restoqr.app.data.model.isOpen
import com.restoqr.app.data.model.tableShape

data class StaffUi(
    val restaurantName: String = "",
    val tables: List<DiningTable> = emptyList(),
    val items: List<MenuItem> = emptyList(),
    /** Today's orders, newest first. */
    val orders: List<Order> = emptyList(),
    val loading: Boolean = true,
    val message: String? = null,
) {
    val openOrders: List<Order> get() = orders.filter { it.isOpen }
    val newOrderCount: Int get() = orders.count { it.status == OrderStatus.PLACED }
    val occupiedCount: Int get() = tables.count { it.occupied }
    val freeCount: Int get() = tables.size - occupiedCount
    val guestCount: Long get() = tables.filter { it.occupied }.sumOf { it.seats }

    fun openOrdersFor(tableId: String): List<Order> = openOrders.filter { it.tableId == tableId }
    /** Today's orders at this table nobody has paid for yet, served ones included. */
    fun unpaidTotalFor(tableId: String): Long =
        orders.filter { it.tableId == tableId && !it.isPaid }.sumOf { it.total }
    fun tableLabel(tableId: String): String = tables.firstOrNull { it.id == tableId }?.label ?: tableId
}

/** Everything the staff screens can do. Backed by Firebase, or by sample data in the preview. */
interface StaffActions {
    fun release(table: DiningTable)
    fun seatWalkIn(table: DiningTable)
    fun moveTable(table: DiningTable, x: Double, y: Double)
    fun addTable()
    fun configureTable(table: DiningTable, seats: Long, shape: TableShape)
    fun deleteTable(table: DiningTable)
    fun adjustStock(item: MenuItem, delta: Long)
    fun setActive(item: MenuItem, active: Boolean)
    fun advanceOrder(order: Order)
    fun giftVoucher(order: Order)
    fun markPaid(order: Order)
    fun seedDemo()
    fun messageShown()
}

/** The floor plan is a 12 x 15 grid; tables store their top-left corner in grid units. */
object FloorGrid {
    const val COLS = 12f
    const val ROWS = 15f
    /** Rows along the top reserved for the kitchen / bar counter. */
    const val KITCHEN_ROWS = 1.6f
    private const val SNAP = 0.25

    fun snap(value: Double): Double = Math.round(value / SNAP) * SNAP

    fun clampX(x: Double, shape: TableShape) = x.coerceIn(0.0, (COLS - shape.width).toDouble())
    fun clampY(y: Double, shape: TableShape) =
        y.coerceIn(KITCHEN_ROWS.toDouble(), (ROWS - shape.height).toDouble())

    /** Where to draw a table; tables without a saved position are laid out in a simple grid. */
    fun positionOf(table: DiningTable, index: Int): Pair<Double, Double> {
        if (table.x >= 0 && table.y >= 0) return table.x to table.y
        val col = index % 3
        val row = index / 3
        return clampX(0.75 + col * 4.0, table.tableShape) to clampY(2.5 + row * 4.25, table.tableShape)
    }

    /** First spot (scanning top-left to bottom-right) where a new square table doesn't overlap another. */
    fun freeSpot(tables: List<DiningTable>): Pair<Double, Double> {
        val shape = TableShape.SQUARE
        val placed = tables.mapIndexed { i, t ->
            val (x, y) = positionOf(t, i)
            Rect(x, y, x + t.tableShape.width, y + t.tableShape.height)
        }
        var y = KITCHEN_ROWS + 0.5
        while (y + shape.height <= ROWS) {
            var x = 0.5
            while (x + shape.width <= COLS) {
                val candidate = Rect(x, y, x + shape.width, y + shape.height)
                if (placed.none { it.overlaps(candidate) }) return x to y
                x += 0.5
            }
            y += 0.5
        }
        return (COLS - shape.width) / 2.0 to (ROWS - shape.height) / 2.0
    }

    private data class Rect(val l: Double, val t: Double, val r: Double, val b: Double) {
        fun overlaps(o: Rect) = l < o.r && o.l < r && t < o.b && o.t < b
    }
}

fun minutesSince(ts: Timestamp?, nowMillis: Long): Long? =
    ts?.let { ((nowMillis - it.toDate().time) / 60_000).coerceAtLeast(0) }

fun formatDuration(minutes: Long): String = when {
    minutes < 1 -> "just now"
    minutes < 60 -> "${minutes}m"
    else -> "${minutes / 60}h ${"%02d".format(minutes % 60)}m"
}
