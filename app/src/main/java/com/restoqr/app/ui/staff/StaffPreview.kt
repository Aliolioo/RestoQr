package com.restoqr.app.ui.staff

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import com.google.firebase.Timestamp
import com.restoqr.app.data.DemoSeeder
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.PaymentStatus
import com.restoqr.app.data.model.OrderLine
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.TableShape
import com.restoqr.app.ui.theme.RestoTheme
import java.util.Date

/**
 * Staff mode running on in-memory sample data: no Firebase or staff account
 * needed. Used by the debug-only "Staff preview" entry and Android Studio previews.
 * Everything is interactive (drag tables, accept orders, change stock) but
 * nothing is saved.
 */
@Composable
fun StaffPreviewScreen(onBack: () -> Unit, initialTab: StaffTab = StaffTab.FLOOR) {
    var ui by remember { mutableStateOf(SampleStaff.ui()) }
    val actions = remember {
        object : StaffActions {
            fun mapTables(f: (DiningTable) -> DiningTable?) = ui.tables.mapNotNull(f)
            fun updateTable(id: String, f: (DiningTable) -> DiningTable) {
                ui = ui.copy(tables = mapTables { if (it.id == id) f(it) else it })
            }

            override fun release(table: DiningTable) =
                updateTable(table.id) { it.copy(occupied = false, occupiedBy = null, occupiedAt = null) }

            override fun seatWalkIn(table: DiningTable) =
                updateTable(table.id) { it.copy(occupied = true, occupiedBy = DiningTable.WALK_IN, occupiedAt = Timestamp.now()) }

            override fun moveTable(table: DiningTable, x: Double, y: Double) = updateTable(table.id) { it.copy(x = x, y = y) }

            override fun addTable() {
                val (x, y) = FloorGrid.freeSpot(ui.tables)
                val n = (ui.tables.mapNotNull { it.id.removePrefix("T").toIntOrNull() }.maxOrNull() ?: 0) + 1
                ui = ui.copy(
                    tables = ui.tables + DiningTable("T$n", "Table $n", 4, x = x, y = y),
                    message = "Added T$n. Drag it into place.",
                )
            }

            override fun configureTable(table: DiningTable, seats: Long, shape: TableShape) =
                updateTable(table.id) {
                    it.copy(
                        seats = seats, shape = shape.key,
                        x = FloorGrid.clampX(it.x, shape), y = FloorGrid.clampY(it.y, shape),
                    )
                }

            override fun deleteTable(table: DiningTable) {
                ui = ui.copy(tables = mapTables { if (it.id == table.id) null else it })
            }

            override fun adjustStock(item: MenuItem, delta: Long) {
                ui = ui.copy(items = ui.items.map {
                    if (it.id == item.id) it.copy(stock = (it.stock + delta).coerceAtLeast(0)) else it
                })
            }

            override fun setActive(item: MenuItem, active: Boolean) {
                ui = ui.copy(items = ui.items.map { if (it.id == item.id) it.copy(active = active) else it })
            }

            override fun advanceOrder(order: Order) {
                val next = OrderStatus.next(order.status) ?: return
                ui = ui.copy(orders = ui.orders.map { if (it.id == order.id) it.copy(status = next) else it })
            }

            override fun giftVoucher(order: Order) {
                ui = ui.copy(
                    orders = ui.orders.map { if (it.id == order.id) it.copy(voucherGifted = true) else it },
                    message = "Voucher sent to the guest.",
                )
            }

            override fun markPaid(order: Order) {
                ui = ui.copy(
                    orders = ui.orders.map {
                        if (it.id == order.id) it.copy(paymentStatus = PaymentStatus.PAID, paymentMethod = "cash") else it
                    },
                )
            }

            override fun seedDemo() {
                ui = SampleStaff.ui().copy(message = "Sample data reset.")
            }

            override fun messageShown() {
                ui = ui.copy(message = null)
            }
        }
    }
    StaffContent(
        ui = ui,
        restaurantId = DemoSeeder.DEMO_RESTAURANT_ID,
        actions = actions,
        onBack = onBack,
        showSeed = true,
        initialTab = initialTab,
        title = "Staff (preview)",
    )
}

object SampleStaff {
    private fun minutesAgo(m: Long) = Timestamp(Date(System.currentTimeMillis() - m * 60_000))

    fun ui(): StaffUi {
        val layout = DemoSeeder.DEMO_LAYOUT
        fun table(n: Int, occupiedMinutes: Long? = null, walkIn: Boolean = false): DiningTable {
            val spot = layout[n - 1]
            return DiningTable(
                id = "T$n", label = "Table $n", seats = spot.seats,
                occupied = occupiedMinutes != null,
                occupiedBy = when {
                    occupiedMinutes == null -> null
                    walkIn -> DiningTable.WALK_IN
                    else -> "guest-$n"
                },
                occupiedAt = occupiedMinutes?.let(::minutesAgo),
                x = spot.x, y = spot.y, shape = spot.shape.key,
            )
        }

        val tables = listOf(
            table(1, occupiedMinutes = 42),
            table(2),
            table(3, occupiedMinutes = 8),
            table(4),
            table(5, occupiedMinutes = 75, walkIn = true),
            table(6),
            table(7, occupiedMinutes = 18),
            table(8),
        )

        val items = listOf(
            MenuItem("nasi-goreng", "Nasi Goreng", "", "Mains", 35_000, 14),
            MenuItem("mie-ayam", "Mie Ayam", "", "Mains", 30_000, 9),
            MenuItem("sate-ayam", "Sate Ayam", "", "Mains", 40_000, 2),
            MenuItem("gado-gado", "Gado-Gado", "", "Mains", 28_000, 0),
            MenuItem("es-teh", "Es Teh Manis", "", "Drinks", 8_000, 41),
            MenuItem("es-jeruk", "Es Jeruk", "", "Drinks", 12_000, 23),
            MenuItem("pisang-goreng", "Pisang Goreng", "", "Desserts", 15_000, 6, active = false),
        )

        fun order(id: String, table: String, status: String, ago: Long, tier: MemberTier, vararg lines: Pair<Int, String>): Order {
            val orderLines = lines.map { (qty, itemId) ->
                val item = items.first { it.id == itemId }
                OrderLine(item.id, item.name, item.price, qty.toLong())
            }
            val subtotal = orderLines.sumOf { it.price * it.qty }
            val discount = subtotal * tier.discountPercent / 100
            return Order(
                id = id, uid = "guest", tableId = table, items = orderLines,
                subtotal = subtotal, discount = discount, total = subtotal - discount,
                memberTier = tier.name, status = status, createdAt = minutesAgo(ago),
            )
        }

        val orders = listOf(
            order("o6", "T3", OrderStatus.PLACED, 2, MemberTier.GOLD, 1 to "sate-ayam", 2 to "es-teh"),
            order("o5", "T7", OrderStatus.PLACED, 12, MemberTier.NONE, 3 to "nasi-goreng", 1 to "mie-ayam", 4 to "es-jeruk"),
            order("o4", "T1", OrderStatus.PREPARING, 20, MemberTier.SILVER, 2 to "mie-ayam", 2 to "es-teh"),
            order("o3", "T1", OrderStatus.SERVED, 38, MemberTier.SILVER, 2 to "es-jeruk"),
            order("o2", "T5", OrderStatus.SERVED, 70, MemberTier.NONE, 4 to "nasi-goreng", 6 to "es-teh"),
            order("o1", "T2", OrderStatus.SERVED, 160, MemberTier.NONE, 2 to "gado-gado"),
        )

        return StaffUi(
            restaurantName = "Warung Demo",
            tables = tables,
            items = items,
            orders = orders,
            loading = false,
        )
    }
}

@Preview(name = "Floor", showBackground = true, widthDp = 400, heightDp = 880)
@Composable
private fun FloorPreview() = RestoTheme { StaffPreviewScreen(onBack = {}) }

@Preview(name = "Orders", showBackground = true, widthDp = 400, heightDp = 880)
@Composable
private fun OrdersPreview() = RestoTheme { StaffPreviewScreen(onBack = {}, initialTab = StaffTab.ORDERS) }

@Preview(name = "Menu stock", showBackground = true, widthDp = 400, heightDp = 880)
@Composable
private fun MenuPreview() = RestoTheme { StaffPreviewScreen(onBack = {}, initialTab = StaffTab.MENU) }
