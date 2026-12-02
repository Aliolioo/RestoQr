package com.restoqr.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.restoqr.app.data.Money
import com.restoqr.app.data.Vouchers
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.PaymentStatus
import com.restoqr.app.data.model.isPaid

/** Kitchen queue: new orders first, then ones being prepared, then today's served orders. */
@Composable
fun OrdersTab(
    ui: StaffUi,
    nowMillis: Long,
    onAdvance: (Order) -> Unit,
    onGift: (Order) -> Unit,
    onMarkPaid: (Order) -> Unit,
) {
    // Oldest first inside each group, so the longest-waiting table is on top.
    val placed = ui.orders.filter { it.status == OrderStatus.PLACED }.sortedBy { it.createdAt }
    val preparing = ui.orders.filter { it.status == OrderStatus.PREPARING }.sortedBy { it.createdAt }
    val served = ui.orders.filter { it.status == OrderStatus.SERVED }

    if (placed.isEmpty() && preparing.isEmpty() && served.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "No orders yet today.\nNew orders appear here the moment guests place them.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        section("New", placed, ui, nowMillis, onAdvance, onGift, onMarkPaid)
        section("Preparing", preparing, ui, nowMillis, onAdvance, onGift, onMarkPaid)
        if (served.isNotEmpty()) {
            item(key = "served-header") {
                Text(
                    "Served today: ${served.size} orders · ${Money.format(served.sumOf { it.total })}" +
                        served.count { !it.isPaid }.let { if (it > 0) " · $it unpaid" else "" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(served, key = { it.id }) { order ->
                OrderCard(
                    order, ui.tableLabel(order.tableId), nowMillis,
                    onAdvance = {}, onGift = { onGift(order) }, onMarkPaid = { onMarkPaid(order) },
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: String,
    orders: List<Order>,
    ui: StaffUi,
    nowMillis: Long,
    onAdvance: (Order) -> Unit,
    onGift: (Order) -> Unit,
    onMarkPaid: (Order) -> Unit,
) {
    if (orders.isEmpty()) return
    item(key = "header-$title") {
        Text("$title (${orders.size})", style = MaterialTheme.typography.titleMedium)
    }
    items(orders, key = { it.id }) { order ->
        OrderCard(order, ui.tableLabel(order.tableId), nowMillis, { onAdvance(order) }, { onGift(order) }, { onMarkPaid(order) })
    }
}

@Composable
fun OrderCard(
    order: Order,
    tableLabel: String?,
    nowMillis: Long,
    onAdvance: () -> Unit,
    onGift: () -> Unit,
    onMarkPaid: () -> Unit,
) {
    val colors = statusColors()
    val isNew = order.status == OrderStatus.PLACED
    val waited = minutesSince(order.createdAt, nowMillis)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (isNew) CardDefaults.cardColors(containerColor = colors.attention.copy(alpha = 0.14f))
        else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tableLabel ?: "Order",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    waited?.let { if (it < 1) "just now" else "${formatDuration(it)} ago" } ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isNew && (waited ?: 0) >= 10) colors.occupied
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            order.items.forEach { line ->
                Row {
                    Text("${line.qty} ×", fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                    Text(line.name)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(Money.format(order.total), style = MaterialTheme.typography.titleSmall)
                    val tier = MemberTier.fromName(order.memberTier)
                    if (tier != MemberTier.NONE) {
                        Text(
                            "${tier.displayName} member · ${tier.discountPercent}% off",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    val points = listOfNotNull(
                        order.voucherTitle?.let { "Voucher: $it" },
                        order.pointsRedeemed.takeIf { it > 0 }?.let { "$it pts used" },
                        order.pointsEarned?.takeIf { it > 0 }?.let { "+$it pts earned" },
                    )
                    if (points.isNotEmpty()) {
                        Text(
                            points.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                when (order.status) {
                    OrderStatus.PLACED -> Button(
                        onClick = onAdvance,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.attention, contentColor = colors.onAttention,
                        ),
                    ) { Text("Accept") }
                    OrderStatus.PREPARING -> FilledTonalButton(onClick = onAdvance) { Text("Mark served") }
                    else -> Text("Served", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PaymentLabel(order, Modifier.weight(1f))
                if (!order.isPaid) {
                    TextButton(onClick = onMarkPaid) { Text("Paid in cash") }
                }
            }
            // Service recovery: once the kitchen has the order, staff can make up for a slow or wrong dish.
            if (order.status != OrderStatus.PLACED && order.uid.isNotEmpty()) {
                if (order.voucherGifted) {
                    Text(
                        "Voucher sent to guest",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    TextButton(onClick = onGift, contentPadding = PaddingValues(0.dp)) {
                        Text("Gift ${Money.format(Vouchers.gift(order.id).value)} voucher")
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentLabel(order: Order, modifier: Modifier = Modifier) {
    val colors = statusColors()
    val (text, color) = when {
        order.isPaid -> "Paid · ${PaymentStatus.methodName(order.paymentMethod)}" to colors.free
        order.paymentStatus == PaymentStatus.PENDING -> "Payment pending" to colors.attention
        else -> "Unpaid" to colors.occupied
    }
    Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color, modifier = modifier)
}
