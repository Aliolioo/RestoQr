package com.restoqr.app.ui.menu

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.restoqr.app.data.Money
import com.restoqr.app.data.Points
import com.restoqr.app.ui.vouchers.VoucherPicker
import com.restoqr.app.ui.vouchers.VoucherRow
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.PaymentStatus
import com.restoqr.app.data.model.isPaid
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel

private const val LOW_STOCK = 5

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuScreen(
    restaurantId: String,
    tableId: String,
    onBack: () -> Unit,
    onMembership: () -> Unit,
) {
    val vm = containerViewModel(key = "$restaurantId/$tableId") {
        MenuViewModel(
            restaurantId, tableId,
            it.authRepository, it.menuRepository, it.tableRepository, it.memberRepository,
            it.voucherRepository, it.orderRepository, it.paymentRepository,
        )
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmLeave by remember { mutableStateOf(false) }

    val context = LocalContext.current
    LaunchedEffect(ui.paymentUrl) {
        val url = ui.paymentUrl ?: return@LaunchedEffect
        // Midtrans' hosted page; the order updates live here once payment is confirmed.
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        vm.paymentPageOpened()
    }

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(ui.restaurantName.ifEmpty { "Menu" })
                        Text(ui.tableLabel, style = MaterialTheme.typography.labelMedium)
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (ui.seat == SeatStatus.SEATED) {
                        TextButton(onClick = { confirmLeave = true }) { Text("Leave table") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (ui.cart.isNotEmpty()) CartBar(ui, onOrder = vm::placeOrder, onUsePoints = vm::setUsePoints, onSelectVoucher = vm::selectVoucher)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SeatBanner(ui.seat, onRetry = vm::checkIn) }
            item { MemberBanner(ui.tier, onMembership) }
            if (ui.myOrders.isNotEmpty()) {
                item { YourOrders(ui, onPay = vm::pay) }
            }

            ui.items.groupBy { it.category.ifEmpty { "Other" } }.forEach { (category, items) ->
                item(key = "header-$category") {
                    Text(
                        category, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(items, key = { it.id }) { item ->
                    MenuItemCard(
                        item = item,
                        qty = ui.qtyOf(item.id),
                        canOrder = ui.seat == SeatStatus.SEATED,
                        onAdd = { vm.add(item) },
                        onRemove = { vm.remove(item) },
                    )
                }
            }
        }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave ${ui.tableLabel}?") },
            text = {
                Text(
                    if (ui.unpaidTotal > 0) "You still have ${Money.format(ui.unpaidTotal)} to pay. " +
                        "Please pay online or at the cashier before you go."
                    else "The table will be marked free for other guests."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; vm.leaveTable(onBack) }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Stay") } },
        )
    }
}

@Composable
private fun SeatBanner(seat: SeatStatus, onRetry: () -> Unit) {
    val (text, isProblem) = when (seat) {
        SeatStatus.CHECKING -> "Checking in to your table..." to false
        SeatStatus.SEATED -> "You're checked in. Order whenever you're ready." to false
        SeatStatus.OCCUPIED_BY_OTHER -> "This table is already taken. Please ask our staff for help." to true
        SeatStatus.NOT_FOUND -> "We couldn't find this table. Please ask our staff for help." to true
        SeatStatus.RELEASED -> "This table was released by staff. Check in again to order." to true
        SeatStatus.ERROR -> "Couldn't check in. Check your connection and try again." to true
    }
    Surface(
        color = if (isProblem) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (seat == SeatStatus.CHECKING) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), strokeWidth = 2.dp)
            }
            Text(text, modifier = Modifier.weight(1f))
            if (seat == SeatStatus.ERROR || seat == SeatStatus.RELEASED || seat == SeatStatus.OCCUPIED_BY_OTHER) {
                TextButton(onClick = onRetry) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun MemberBanner(tier: MemberTier, onMembership: () -> Unit) {
    if (tier == MemberTier.NONE) {
        AssistChip(
            onClick = onMembership,
            label = { Text("Members save up to ${MemberTier.GOLD.discountPercent}%. Join now") },
        )
    } else {
        AssistChip(
            onClick = onMembership,
            label = { Text("${tier.displayName} member: ${tier.discountPercent}% off applied") },
        )
    }
}

@Composable
private fun MenuItemCard(
    item: MenuItem,
    qty: Int,
    canOrder: Boolean,
    onAdd: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        colors = if (item.soldOut) CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ) else CardDefaults.cardColors(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (item.description.isNotEmpty()) {
                    Text(item.description, style = MaterialTheme.typography.bodySmall)
                }
                Text(Money.format(item.price), style = MaterialTheme.typography.bodyMedium)
                StockLabel(item)
            }
            if (canOrder && !item.soldOut) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (qty > 0) {
                        FilledTonalIconButton(onClick = onRemove) {
                            Icon(Icons.Filled.Remove, contentDescription = "Remove one ${item.name}")
                        }
                        Text("$qty", modifier = Modifier.padding(horizontal = 8.dp))
                    }
                    FilledTonalIconButton(onClick = onAdd, enabled = qty < item.stock) {
                        Icon(Icons.Filled.Add, contentDescription = "Add one ${item.name}")
                    }
                }
            }
        }
    }
}

@Composable
private fun StockLabel(item: MenuItem) {
    when {
        item.soldOut -> Text(
            "Sold out", color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelMedium,
        )
        item.stock <= LOW_STOCK -> Text(
            "Only ${item.stock} left", color = MaterialTheme.colorScheme.tertiary,
            style = MaterialTheme.typography.labelMedium,
        )
        else -> Text("${item.stock} available", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun CartBar(
    ui: MenuUi,
    onOrder: () -> Unit,
    onUsePoints: (Boolean) -> Unit,
    onSelectVoucher: (String?) -> Unit,
) {
    var pickingVoucher by remember { mutableStateOf(false) }
    if (pickingVoucher) {
        VoucherPicker(ui, onSelect = { onSelectVoucher(it); pickingVoucher = false }, onDismiss = { pickingVoucher = false })
    }
    Surface(tonalElevation = 6.dp, shadowElevation = 6.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ui.cart.forEach { line ->
                Row {
                    Text("${line.qty} x ${line.item.name}", modifier = Modifier.weight(1f))
                    Text(Money.format(line.lineTotal))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            if (ui.discount > 0) {
                Row {
                    Text("${ui.tier.displayName} discount (${ui.tier.discountPercent}%)", modifier = Modifier.weight(1f))
                    Text("-" + Money.format(ui.discount), color = MaterialTheme.colorScheme.primary)
                }
            }
            if (ui.vouchers.isNotEmpty()) {
                VoucherRow(ui, enabled = !ui.placing, onClick = { pickingVoucher = true })
            }
            if (ui.redeemablePoints > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use ${ui.redeemablePoints} points")
                        Text(
                            "-" + Money.format(Points.value(ui.redeemablePoints)) +
                                " · you have ${ui.pointsBalance}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = ui.usePoints, onCheckedChange = onUsePoints, enabled = !ui.placing)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${ui.itemCount} items", style = MaterialTheme.typography.labelMedium)
                    Text(Money.format(ui.total), style = MaterialTheme.typography.titleLarge)
                    if (ui.pointsToEarn > 0) {
                        Text(
                            "Earn ${ui.pointsToEarn} points",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Button(onClick = onOrder, enabled = ui.canOrder) {
                    Text(if (ui.placing) "Sending..." else "Place order")
                }
            }
        }
    }
}

/** The guest's orders at this table: kitchen progress and paying. */
@Composable
private fun YourOrders(ui: MenuUi, onPay: (Order) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your orders", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (ui.unpaidTotal > 0) {
                    Text("To pay: ${Money.format(ui.unpaidTotal)}", style = MaterialTheme.typography.labelLarge)
                }
            }
            ui.myOrders.forEach { order ->
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            order.items.joinToString { "${it.qty}x ${it.name}" },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                        )
                        Text(
                            "${Money.format(order.total)} · " + when (order.status) {
                                OrderStatus.PLACED -> "Sent to the kitchen"
                                OrderStatus.PREPARING -> "Being prepared"
                                else -> "Served"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    when {
                        order.isPaid -> Text(
                            "Paid · ${PaymentStatus.methodName(order.paymentMethod)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        order.paymentStatus == PaymentStatus.PENDING -> Column(horizontalAlignment = Alignment.End) {
                            Text("Waiting for payment", style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = { onPay(order) }, enabled = ui.payingOrderId == null) {
                                Text("Open again")
                            }
                        }
                        ui.payingOrderId == order.id -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        else -> Button(onClick = { onPay(order) }, enabled = ui.payingOrderId == null) { Text("Pay now") }
                    }
                }
            }
            if (ui.unpaidTotal > 0) {
                Text(
                    "Pay with QRIS, GoPay, ShopeePay, bank transfer or card, or pay at the cashier.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
