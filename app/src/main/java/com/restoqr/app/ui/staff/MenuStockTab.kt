package com.restoqr.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.restoqr.app.data.Money
import com.restoqr.app.data.model.MenuItem

private const val LOW_STOCK = 5L

@Composable
fun MenuStockTab(items: List<MenuItem>, actions: StaffActions) {
    val colors = statusColors()
    val soldOut = items.count { it.active && it.stock <= 0 }
    val low = items.count { it.active && it.stock in 1..LOW_STOCK }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (soldOut + low > 0) {
            item(key = "alert") {
                StatusPill(
                    text = listOfNotNull(
                        soldOut.takeIf { it > 0 }?.let { "$it sold out" },
                        low.takeIf { it > 0 }?.let { "$it running low" },
                    ).joinToString(" · "),
                    container = colors.attention.copy(alpha = 0.18f),
                    content = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        items.groupBy { it.category.ifEmpty { "Other" } }.forEach { (category, group) ->
            item(key = "cat-$category") {
                Text(category, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            items(group, key = { it.id }) { item -> StockRow(item, actions) }
        }
    }
}

@Composable
private fun StockRow(item: MenuItem, actions: StaffActions) {
    val colors = statusColors()
    val stockColor = when {
        item.stock <= 0 -> colors.occupied
        item.stock <= LOW_STOCK -> colors.attention
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (item.active) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (item.active) Money.format(item.price) else "Hidden from menu",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = { actions.adjustStock(item, -1) }, enabled = item.stock > 0) {
                Icon(Icons.Filled.Remove, contentDescription = "Decrease stock of ${item.name}")
            }
            Text(
                if (item.stock <= 0) "0" else "${item.stock}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = stockColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 36.dp),
            )
            FilledTonalIconButton(onClick = { actions.adjustStock(item, 1) }) {
                Icon(Icons.Filled.Add, contentDescription = "Increase stock of ${item.name}")
            }
            Switch(
                checked = item.active,
                onCheckedChange = { actions.setActive(item, it) },
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}
