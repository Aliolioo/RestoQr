package com.restoqr.app.ui.menu

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.restoqr.app.data.AuthRepository
import com.restoqr.app.data.CheckInResult
import com.restoqr.app.data.MemberRepository
import com.restoqr.app.data.MenuRepository
import com.restoqr.app.data.Points
import com.restoqr.app.data.OrderRepository
import com.restoqr.app.data.PaymentRepository
import com.restoqr.app.data.PaymentStart
import com.restoqr.app.data.TableRepository
import com.restoqr.app.data.VoucherRepository
import com.restoqr.app.data.Vouchers
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.isPaid
import com.restoqr.app.data.model.Restaurant
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.Voucher
import com.restoqr.app.data.model.isActive
import com.restoqr.app.data.model.activeTier
import com.restoqr.app.data.userMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SeatStatus { CHECKING, SEATED, OCCUPIED_BY_OTHER, NOT_FOUND, RELEASED, ERROR }

data class CartLine(val item: MenuItem, val qty: Int) {
    val lineTotal: Long get() = item.price * qty
}

data class MenuUi(
    val restaurantName: String = "",
    val tableLabel: String = "",
    val seat: SeatStatus = SeatStatus.CHECKING,
    val items: List<MenuItem> = emptyList(),
    val cart: List<CartLine> = emptyList(),
    val tier: MemberTier = MemberTier.NONE,
    val pointsBalance: Long = 0,
    val usePoints: Boolean = false,
    /** The guest's unused, unexpired vouchers. */
    val vouchers: List<Voucher> = emptyList(),
    val selectedVoucherId: String? = null,
    /** This guest's orders at this table today, newest first. */
    val myOrders: List<Order> = emptyList(),
    /** The order whose payment page is being prepared. */
    val payingOrderId: String? = null,
    /** A payment page for the screen to open; cleared with paymentPageOpened(). */
    val paymentUrl: String? = null,
    val placing: Boolean = false,
    val message: String? = null,
) {
    val unpaidTotal: Long get() = myOrders.filterNot { it.isPaid }.sumOf { it.total }
    val itemCount: Int get() = cart.sumOf { it.qty }
    val subtotal: Long get() = cart.sumOf { it.lineTotal }
    val discount: Long get() = subtotal * tier.discountPercent / 100
    val voucher: Voucher? get() = vouchers.firstOrNull { it.id == selectedVoucherId }
    /** What [v] would take off this cart; 0 when its minimum spend isn't met. */
    fun voucherDiscountFor(v: Voucher): Long =
        Vouchers.discount(v.type, v.value, v.maxDiscount, v.minSpend, subtotal - discount)
    val voucherDiscount: Long get() = voucher?.let(::voucherDiscountFor) ?: 0
    /** Points that could go towards this bill, whether or not the guest chose to use them. */
    val redeemablePoints: Long get() = Points.maxRedeemable(pointsBalance, subtotal - discount - voucherDiscount)
    val pointsRedeemed: Long get() = if (usePoints) redeemablePoints else 0
    val pointsDiscount: Long get() = Points.value(pointsRedeemed)
    val total: Long get() = subtotal - discount - voucherDiscount - pointsDiscount
    val pointsToEarn: Long get() = Points.earned(total, tier)
    val canOrder: Boolean get() = seat == SeatStatus.SEATED && cart.isNotEmpty() && !placing
    fun qtyOf(itemId: String): Int = cart.firstOrNull { it.item.id == itemId }?.qty ?: 0
}

private data class LocalState(
    val uid: String? = null,
    val checkIn: SeatStatus = SeatStatus.CHECKING,
    val cart: Map<String, Int> = emptyMap(),
    val usePoints: Boolean = false,
    val voucherId: String? = null,
    val payingOrderId: String? = null,
    val paymentUrl: String? = null,
    val placing: Boolean = false,
    val message: String? = null,
)

private data class Account(
    val profile: UserProfile? = null,
    val vouchers: List<Voucher> = emptyList(),
    val orders: List<Order> = emptyList(),
)

class MenuViewModel(
    private val restaurantId: String,
    private val tableId: String,
    private val auth: AuthRepository,
    private val menu: MenuRepository,
    private val tables: TableRepository,
    private val members: MemberRepository,
    private val voucherRepo: VoucherRepository,
    private val orderRepo: OrderRepository,
    private val payments: PaymentRepository,
) : ViewModel() {

    private val local = MutableStateFlow(LocalState())
    private val uid = viewModelScope.async { auth.ensureSignedIn() }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val account: Flow<Account> =
        auth.uid.flatMapLatest { uid ->
            combine(
                members.observeProfile(uid),
                // Vouchers are optional extras; ordering must keep working without them.
                voucherRepo.observe(uid).catch { emit(emptyList()) },
                orderRepo.observeMine(restaurantId, uid),
            ) { profile, vouchers, orders ->
                val startOfDay = startOfToday()
                Account(
                    profile = profile,
                    vouchers = vouchers.filter { it.isActive() },
                    orders = orders.filter {
                        it.tableId == tableId && (it.createdAt?.toDate()?.time ?: Long.MAX_VALUE) >= startOfDay
                    },
                )
            }
        }
            .onStart { emit(Account()) }
            .catch { reportError(it); emit(Account()) }

    val ui: StateFlow<MenuUi> = combine(
        menu.observeRestaurant(restaurantId).orNull(),
        menu.observeMenu(restaurantId).orEmpty(),
        tables.observeTable(restaurantId, tableId).orNull(),
        account,
        local,
    ) { restaurant: Restaurant?, items: List<MenuItem>, table: DiningTable?, account: Account, state ->
        val profile = account.profile
        // The cart only shows what is still in stock right now; the order
        // transaction re-checks stock on the server side anyway.
        val cart = state.cart.mapNotNull { (id, qty) ->
            val item = items.firstOrNull { it.id == id } ?: return@mapNotNull null
            val allowed = if (item.soldOut) 0 else minOf(qty.toLong(), item.stock).toInt()
            if (allowed > 0) CartLine(item, allowed) else null
        }
        val seat = when {
            state.checkIn == SeatStatus.SEATED && table != null && table.occupiedBy != state.uid ->
                SeatStatus.RELEASED
            else -> state.checkIn
        }
        MenuUi(
            restaurantName = restaurant?.name.orEmpty(),
            tableLabel = table?.label ?: tableId,
            seat = seat,
            items = items,
            cart = cart,
            tier = profile?.activeTier() ?: MemberTier.NONE,
            pointsBalance = profile?.points ?: 0,
            usePoints = state.usePoints,
            vouchers = account.vouchers,
            selectedVoucherId = state.voucherId?.takeIf { id -> account.vouchers.any { it.id == id } },
            myOrders = account.orders,
            payingOrderId = state.payingOrderId,
            paymentUrl = state.paymentUrl,
            placing = state.placing,
            message = state.message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MenuUi(tableLabel = tableId))

    init {
        checkIn()
    }

    fun checkIn() {
        local.update { it.copy(checkIn = SeatStatus.CHECKING) }
        viewModelScope.launch {
            try {
                val me = uid.await()
                val result = tables.checkIn(restaurantId, tableId, me)
                val seat = when (result) {
                    CheckInResult.SEATED -> SeatStatus.SEATED
                    CheckInResult.OCCUPIED_BY_OTHER -> SeatStatus.OCCUPIED_BY_OTHER
                    CheckInResult.NOT_FOUND -> SeatStatus.NOT_FOUND
                }
                local.update { it.copy(uid = me, checkIn = seat) }
            } catch (e: Exception) {
                local.update { it.copy(checkIn = SeatStatus.ERROR, message = e.userMessage()) }
            }
        }
    }

    fun add(item: MenuItem) = local.update { state ->
        val current = state.cart[item.id] ?: 0
        if (current >= item.stock) state
        else state.copy(cart = state.cart + (item.id to current + 1))
    }

    fun remove(item: MenuItem) = local.update { state ->
        val current = state.cart[item.id] ?: 0
        if (current <= 1) state.copy(cart = state.cart - item.id)
        else state.copy(cart = state.cart + (item.id to current - 1))
    }

    fun placeOrder() {
        val snapshot = ui.value
        if (!snapshot.canOrder) return
        local.update { it.copy(placing = true) }
        viewModelScope.launch {
            try {
                menu.placeOrder(
                    restaurantId = restaurantId,
                    tableId = tableId,
                    uid = uid.await(),
                    cart = snapshot.cart.associate { it.item.id to it.qty },
                    tier = snapshot.tier,
                    redeemPoints = snapshot.pointsRedeemed,
                    voucherId = snapshot.voucher?.takeIf { snapshot.voucherDiscount > 0 }?.id,
                )
                val earn = snapshot.pointsToEarn
                local.update {
                    it.copy(
                        placing = false, cart = emptyMap(), usePoints = false, voucherId = null,
                        message = "Order sent to the kitchen!" +
                            if (earn > 0) " You'll earn $earn points once it's served." else "",
                    )
                }
            } catch (e: Exception) {
                local.update { it.copy(placing = false, message = e.userMessage()) }
            }
        }
    }

    fun leaveTable(onDone: () -> Unit) {
        viewModelScope.launch {
            try {
                tables.leave(restaurantId, tableId, uid.await())
                onDone()
            } catch (e: Exception) {
                local.update { it.copy(message = e.userMessage()) }
            }
        }
    }

    fun setUsePoints(use: Boolean) = local.update { it.copy(usePoints = use) }

    fun selectVoucher(id: String?) = local.update { it.copy(voucherId = id) }

    fun pay(order: Order) {
        if (local.value.payingOrderId != null) return
        local.update { it.copy(payingOrderId = order.id) }
        viewModelScope.launch {
            try {
                when (val start = payments.start(restaurantId, order.id)) {
                    is PaymentStart.Redirect -> local.update { it.copy(payingOrderId = null, paymentUrl = start.url) }
                    PaymentStart.AlreadyPaid -> local.update { it.copy(payingOrderId = null, message = "All paid. Thank you!") }
                }
            } catch (e: Exception) {
                local.update { it.copy(payingOrderId = null, message = e.userMessage()) }
            }
        }
    }

    fun paymentPageOpened() = local.update { it.copy(paymentUrl = null) }

    fun messageShown() = local.update { it.copy(message = null) }

    private fun <T> Flow<T?>.orNull(): Flow<T?> = onStart { emit(null) }.catch { reportError(it); emit(null) }
    private fun <T> Flow<List<T>>.orEmpty(): Flow<List<T>> = catch { reportError(it); emit(emptyList()) }
    private fun reportError(e: Throwable) = local.update { it.copy(message = e.userMessage()) }
}

private fun startOfToday(): Long = java.util.Calendar.getInstance().apply {
    set(java.util.Calendar.HOUR_OF_DAY, 0)
    set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0)
    set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis
