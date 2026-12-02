package com.restoqr.app.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.restoqr.app.BuildConfig
import com.restoqr.app.data.DemoSeeder
import com.restoqr.app.ui.common.BackButton
import com.restoqr.app.ui.common.containerViewModel
import com.restoqr.app.ui.common.rememberNowMillis

enum class StaffTab(val title: String) { FLOOR("Floor"), ORDERS("Orders"), MENU("Menu") }

/**
 * Staff mode. MVP assumption: one restaurant per install (DemoSeeder.DEMO_RESTAURANT_ID).
 */
@Composable
fun StaffScreen(onBack: () -> Unit, restaurantId: String = DemoSeeder.DEMO_RESTAURANT_ID) {
    val vm = containerViewModel(key = "staff-$restaurantId") {
        StaffViewModel(
            restaurantId, it.menuRepository, it.tableRepository, it.orderRepository, it.demoSeeder,
            it.voucherRepository,
        )
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    StaffContent(ui, restaurantId, vm, onBack, showSeed = BuildConfig.DEBUG)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffContent(
    ui: StaffUi,
    restaurantId: String,
    actions: StaffActions,
    onBack: () -> Unit,
    showSeed: Boolean,
    initialTab: StaffTab = StaffTab.FLOOR,
    title: String = "Staff",
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var selectedTableId by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val now = rememberNowMillis()

    LaunchedEffect(ui.message) {
        ui.message?.let {
            snackbar.showSnackbar(it)
            actions.messageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (editing) "Edit floor layout" else title)
                        if (ui.restaurantName.isNotEmpty() && !editing) {
                            Text(ui.restaurantName, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (tab == StaffTab.FLOOR && ui.tables.isNotEmpty()) {
                        if (editing) {
                            TextButton(onClick = { editing = false }) { Text("Done") }
                        } else {
                            TextButton(onClick = { editing = true }) {
                                Icon(Icons.Filled.Edit, contentDescription = null)
                                Text("  Edit layout")
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (tab == StaffTab.FLOOR && editing) {
                ExtendedFloatingActionButton(
                    onClick = actions::addTable,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add table") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!editing) SummaryStrip(ui)

            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                StaffTab.entries.forEach { t ->
                    Tab(
                        selected = t == tab,
                        onClick = { tab = t; if (t != StaffTab.FLOOR) editing = false },
                        text = {
                            val badge = if (t == StaffTab.ORDERS) ui.newOrderCount else 0
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(t.title)
                                if (badge > 0) {
                                    Spacer(Modifier.width(6.dp))
                                    Badge { Text("$badge") }
                                }
                            }
                        },
                    )
                }
            }

            when {
                ui.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                tab == StaffTab.FLOOR -> FloorTab(
                    ui, editing, now, showSeed, actions,
                    onTableClick = { selectedTableId = it.id },
                )
                tab == StaffTab.ORDERS -> OrdersTab(ui, now, actions::advanceOrder, actions::giftVoucher, actions::markPaid)
                tab == StaffTab.MENU -> MenuStockTab(ui.items, actions)
            }
        }
    }

    val selected = ui.tables.firstOrNull { it.id == selectedTableId }
    if (selected != null) {
        TableSheet(
            table = selected,
            restaurantId = restaurantId,
            orders = ui.openOrdersFor(selected.id),
            unpaidTotal = ui.unpaidTotalFor(selected.id),
            editing = editing,
            nowMillis = now,
            actions = actions,
            onDismiss = { selectedTableId = null },
        )
    }
}

@Composable
private fun SummaryStrip(ui: StaffUi) {
    val c = statusColors()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatTile("Free", "${ui.freeCount}", c.free, Modifier.weight(1f))
        StatTile("Occupied", "${ui.occupiedCount}", c.occupied, Modifier.weight(1f))
        StatTile("Guests", "~${ui.guestCount}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        StatTile(
            "New orders", "${ui.newOrderCount}",
            if (ui.newOrderCount > 0) c.attention else MaterialTheme.colorScheme.onSurface,
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, valueColor: Color, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = valueColor)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun FloorTab(
    ui: StaffUi,
    editing: Boolean,
    nowMillis: Long,
    showSeed: Boolean,
    actions: StaffActions,
    onTableClick: (com.restoqr.app.data.model.DiningTable) -> Unit,
) {
    if (ui.tables.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No tables yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Add your tables, then drag them to match your dining room.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = actions::addTable) { Text("Add first table") }
            if (showSeed) {
                TextButton(onClick = actions::seedDemo) { Text("Or load the demo restaurant") }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FloorPlan(
            tables = ui.tables,
            openOrders = ui.openOrders,
            editing = editing,
            nowMillis = nowMillis,
            onTableClick = onTableClick,
            onMove = actions::moveTable,
        )
        if (editing) {
            Text(
                "Drag tables to match your dining room. Tap a table to change its seats or shape.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(72.dp)) // room for the Add table button
        } else {
            FloorLegend()
            Text(
                "Tap a table to see its orders, free it, or seat walk-in guests.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showSeed) {
                TextButton(onClick = actions::seedDemo) { Text("Reset demo data") }
            }
        }
    }
}
