package com.restoqr.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.restoqr.app.data.Money
import com.restoqr.app.data.TableCode
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.TableShape
import com.restoqr.app.data.model.isWalkIn
import com.restoqr.app.data.model.tableShape
import java.text.DateFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TableSheet(
    table: DiningTable,
    restaurantId: String,
    orders: List<Order>,
    unpaidTotal: Long,
    editing: Boolean,
    nowMillis: Long,
    actions: StaffActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        TableSheetContent(table, restaurantId, orders, unpaidTotal, editing, nowMillis, actions, onDismiss)
    }
}

/** Separate from the sheet so it can be previewed and reused. */
@Composable
fun TableSheetContent(
    table: DiningTable,
    restaurantId: String,
    orders: List<Order>,
    unpaidTotal: Long,
    editing: Boolean,
    nowMillis: Long,
    actions: StaffActions,
    onDismiss: () -> Unit,
) {
    val colors = statusColors()
    val minutes = minutesSince(table.occupiedAt, nowMillis)

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(table.label, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${table.seats} seats · ${table.tableShape.displayName} table",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(
                text = if (table.occupied) "Occupied" else "Free",
                container = if (table.occupied) colors.occupiedContainer else colors.freeContainer,
                content = if (table.occupied) colors.occupied else colors.free,
            )
        }

        if (editing) {
            LayoutEditor(table, actions, onDismiss)
            return@Column
        }

        // Occupancy details
        if (table.occupied) {
            val since = table.occupiedAt?.toDate()?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(it) }
            Text(
                buildString {
                    append(if (table.isWalkIn) "Walk-in guests" else "Checked in by QR")
                    if (minutes != null) append(" · ${formatDuration(minutes)}")
                    if (since != null) append(" (since $since)")
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        // Open orders on this table
        if (orders.isNotEmpty()) {
            Text("Open orders", style = MaterialTheme.typography.titleSmall)
            orders.forEach { order ->
                OrderCard(
                    order, tableLabel = null, nowMillis = nowMillis,
                    onAdvance = { actions.advanceOrder(order) },
                    onGift = { actions.giftVoucher(order) },
                    onMarkPaid = { actions.markPaid(order) },
                )
            }
        } else if (table.occupied) {
            Text(
                "No open orders.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Main action
        if (table.occupied && unpaidTotal > 0) {
            Text(
                "${Money.format(unpaidTotal)} not paid yet at this table.",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.occupied,
            )
        }
        if (table.occupied) {
            Button(
                onClick = { actions.release(table); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Free table") }
            if (orders.isNotEmpty()) {
                Text(
                    "Guests still have open orders. Free the table only once they've left.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Button(
                onClick = { actions.seatWalkIn(table); onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Seat walk-in guests") }
        }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                TableCode(restaurantId, table.id).toUri(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LayoutEditor(table: DiningTable, actions: StaffActions, onDismiss: () -> Unit) {
    val shape = table.tableShape

    Text("Seats", style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(
            onClick = { actions.configureTable(table, table.seats - 1, shape) },
            enabled = table.seats > 1,
        ) { Icon(Icons.Filled.Remove, contentDescription = "Fewer seats") }
        Text(
            "${table.seats}",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        FilledTonalIconButton(
            onClick = { actions.configureTable(table, table.seats + 1, shape) },
            enabled = table.seats < 12,
        ) { Icon(Icons.Filled.Add, contentDescription = "More seats") }
    }

    Text("Shape", style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        TableShape.entries.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == shape,
                onClick = { actions.configureTable(table, table.seats, option) },
                shape = SegmentedButtonDefaults.itemShape(i, TableShape.entries.size),
            ) { Text(option.displayName) }
        }
    }

    Text(
        "Drag the table on the floor plan to move it.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    TextButton(
        onClick = { actions.deleteTable(table); onDismiss() },
        enabled = !table.occupied,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Filled.DeleteOutline, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(if (table.occupied) "Free the table before deleting it" else "Delete table")
    }
}

@Composable
fun StatusPill(text: String, container: androidx.compose.ui.graphics.Color, content: androidx.compose.ui.graphics.Color) {
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
