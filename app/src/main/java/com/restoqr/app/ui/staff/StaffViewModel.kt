package com.restoqr.app.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.DemoSeeder
import com.restoqr.app.data.MenuRepository
import com.restoqr.app.data.OrderRepository
import com.restoqr.app.data.TableRepository
import com.restoqr.app.data.VoucherRepository
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.TableShape
import com.restoqr.app.data.userMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StaffViewModel(
    private val restaurantId: String,
    private val menu: MenuRepository,
    private val tableRepo: TableRepository,
    private val orderRepo: OrderRepository,
    private val seeder: DemoSeeder,
    private val vouchers: VoucherRepository,
) : ViewModel(), StaffActions {

    private val message = MutableStateFlow<String?>(null)

    val ui: StateFlow<StaffUi> = combine(
        menu.observeRestaurant(restaurantId).map { it?.name.orEmpty() }.orDefault(""),
        tableRepo.observeTables(restaurantId).map<List<DiningTable>, List<DiningTable>?> { it }.orDefault(null),
        menu.observeMenu(restaurantId).orDefault(emptyList()),
        orderRepo.observeToday(restaurantId).orDefault(emptyList()),
        message,
    ) { name, tables, items, orders, msg ->
        StaffUi(
            restaurantName = name,
            tables = tables.orEmpty(),
            items = items,
            orders = orders,
            loading = tables == null, // null until the first table snapshot arrives
            message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StaffUi())

    override fun release(table: DiningTable) = launch { tableRepo.release(restaurantId, table.id) }
    override fun seatWalkIn(table: DiningTable) = launch { tableRepo.seatWalkIn(restaurantId, table.id) }
    override fun moveTable(table: DiningTable, x: Double, y: Double) =
        launch { tableRepo.move(restaurantId, table.id, x, y) }

    override fun addTable() = launch {
        val (x, y) = FloorGrid.freeSpot(ui.value.tables)
        val id = tableRepo.add(restaurantId, ui.value.tables, x, y)
        message.value = "Added $id. Drag it into place."
    }

    override fun configureTable(table: DiningTable, seats: Long, shape: TableShape) = launch {
        tableRepo.configure(restaurantId, table.id, seats, shape)
        // A bigger shape might now poke off the edge of the floor; pull it back in.
        val x = FloorGrid.clampX(table.x, shape)
        val y = FloorGrid.clampY(table.y, shape)
        if (table.x >= 0 && (x != table.x || y != table.y)) tableRepo.move(restaurantId, table.id, x, y)
    }

    override fun deleteTable(table: DiningTable) = launch { tableRepo.delete(restaurantId, table.id) }
    override fun adjustStock(item: MenuItem, delta: Long) = launch { menu.adjustStock(restaurantId, item.id, delta) }
    override fun setActive(item: MenuItem, active: Boolean) = launch { menu.setActive(restaurantId, item.id, active) }

    override fun advanceOrder(order: Order) {
        val next = OrderStatus.next(order.status) ?: return
        launch { orderRepo.setStatus(restaurantId, order.id, next) }
    }

    override fun giftVoucher(order: Order) = launch {
        vouchers.gift(restaurantId, order)
        message.value = "Voucher sent to the guest."
    }

    override fun markPaid(order: Order) = launch {
        orderRepo.markPaidCash(restaurantId, order.id)
        message.value = "Marked as paid in cash."
    }

    override fun seedDemo() = launch {
        seeder.seed(restaurantId)
        message.value = "Demo menu and tables written."
    }

    override fun messageShown() {
        message.value = null
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                message.value = e.userMessage()
            }
        }
    }

    private fun <T> Flow<T>.orDefault(default: T): Flow<T> =
        onStart { emit(default) }.catch { message.value = it.userMessage(); emit(default) }
}
