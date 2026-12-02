package com.restoqr.app.ui.staff

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.TableShape
import com.restoqr.app.data.model.isWalkIn
import com.restoqr.app.data.model.tableShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- Status colors (fixed meaning, tuned for light and dark) ----------

@Immutable
data class StatusColors(
    val free: Color, val freeContainer: Color,
    val occupied: Color, val occupiedContainer: Color,
    val attention: Color, val onAttention: Color,
)

@Composable
fun statusColors(): StatusColors = if (isSystemInDarkTheme()) {
    StatusColors(
        free = Color(0xFF6FD39A), freeContainer = Color(0xFF1C3A27),
        occupied = Color(0xFFFF8A80), occupiedContainer = Color(0xFF4A2220),
        attention = Color(0xFFFFC94D), onAttention = Color(0xFF3A2A00),
    )
} else {
    StatusColors(
        free = Color(0xFF1B873F), freeContainer = Color(0xFFDDF3E4),
        occupied = Color(0xFFC62828), occupiedContainer = Color(0xFFFBE3E1),
        attention = Color(0xFFE8A200), onAttention = Color(0xFF2B1E00),
    )
}

// ---------- Floor plan ----------

/**
 * Bird's-eye view of the dining room. Tables keep their real proportions and
 * show their chairs. In [editing] mode tables can be dragged; positions snap
 * to a quarter grid unit when dropped.
 */
@Composable
fun FloorPlan(
    tables: List<DiningTable>,
    openOrders: List<Order>,
    editing: Boolean,
    nowMillis: Long,
    onTableClick: (DiningTable) -> Unit,
    onMove: (DiningTable, Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ordersByTable = remember(openOrders) { openOrders.groupBy { it.tableId } }
    val floorShape = RoundedCornerShape(20.dp)

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .aspectRatio(FloorGrid.COLS / FloorGrid.ROWS)
            .clip(floorShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, floorShape)
    ) {
        val unitPx = constraints.maxWidth / FloorGrid.COLS
        val unitDp = maxWidth / FloorGrid.COLS

        FloorBackground(editing)

        // Kitchen / bar counter along the top wall.
        Box(
            Modifier
                .fillMaxWidth()
                .height(unitDp * (FloorGrid.KITCHEN_ROWS - 0.4f))
                .padding(horizontal = unitDp * 0.5f, vertical = unitDp * 0.3f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "KITCHEN  ·  BAR",
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }

        // Entrance marker on the bottom wall.
        Text(
            "▲ ENTRANCE",
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
        )

        tables.forEachIndexed { index, table ->
            val (x, y) = FloorGrid.positionOf(table, index)
            TableNode(
                table = table,
                x = x, y = y,
                orders = ordersByTable[table.id].orEmpty(),
                unitPx = unitPx,
                unitDp = unitDp,
                editing = editing,
                nowMillis = nowMillis,
                onClick = { onTableClick(table) },
                onMove = { nx, ny -> onMove(table, nx, ny) },
            )
        }
    }
}

@Composable
private fun FloorBackground(editing: Boolean) {
    val dot = MaterialTheme.colorScheme.outlineVariant
    val wall = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxSize()) {
        val unit = size.width / FloorGrid.COLS
        if (editing) {
            // Grid dots help line tables up while arranging.
            var gx = 1
            while (gx < FloorGrid.COLS) {
                var gy = 2
                while (gy < FloorGrid.ROWS) {
                    drawCircle(dot, radius = 1.6f, center = Offset(gx * unit, gy * unit))
                    gy++
                }
                gx++
            }
        }
        // Door gap in the bottom wall.
        val doorHalf = unit * 1.4f
        val bottom = size.height - 1.5f
        drawLine(wall, Offset(0f, bottom), Offset(size.width / 2 - doorHalf, bottom), strokeWidth = 3f)
        drawLine(wall, Offset(size.width / 2 + doorHalf, bottom), Offset(size.width, bottom), strokeWidth = 3f)
    }
}

@Composable
private fun TableNode(
    table: DiningTable,
    x: Double,
    y: Double,
    orders: List<Order>,
    unitPx: Float,
    unitDp: Dp,
    editing: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    onMove: (Double, Double) -> Unit,
) {
    val colors = statusColors()
    val shape = table.tableShape
    val needsAttention = orders.any { it.status == OrderStatus.PLACED }

    // While dragging we draw at (saved position + drag). Once Firestore reports the
    // new position (x/y change), the offset is cleared, so the table never jumps back.
    var drag by remember(table.id) { mutableStateOf(Offset.Zero) }
    var dragging by remember(table.id) { mutableStateOf(false) }
    LaunchedEffect(x, y) { drag = Offset.Zero }
    val latestMove by rememberUpdatedState(onMove)

    val (fill, accent) = when {
        table.occupied -> colors.occupiedContainer to colors.occupied
        else -> colors.freeContainer to colors.free
    }
    val ring = if (needsAttention) colors.attention else accent
    val chairColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val bodyShape: Shape = if (shape == TableShape.ROUND) CircleShape else RoundedCornerShape(10.dp)
    val chairInset = unitDp * 0.42f

    val minutes = if (table.occupied) minutesSince(table.occupiedAt, nowMillis) else null
    val statusText = when {
        !table.occupied -> "Free"
        table.isWalkIn -> "Walk-in" + (minutes?.let { " · ${formatDuration(it)}" } ?: "")
        else -> "Occupied" + (minutes?.let { " for ${formatDuration(it)}" } ?: "")
    }

    Box(
        Modifier
            .offset {
                IntOffset(
                    (x * unitPx + drag.x).roundToInt(),
                    (y * unitPx + drag.y).roundToInt(),
                )
            }
            .size(unitDp * shape.width, unitDp * shape.height)
            .then(
                if (editing) Modifier.pointerInput(table.id, x, y, unitPx) {
                    detectDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = {
                            dragging = false
                            val nx = FloorGrid.clampX(FloorGrid.snap(x + drag.x / unitPx), shape)
                            val ny = FloorGrid.clampY(FloorGrid.snap(y + drag.y / unitPx), shape)
                            if (nx != x || ny != y) latestMove(nx, ny) else drag = Offset.Zero
                        },
                        onDragCancel = { dragging = false; drag = Offset.Zero },
                    ) { change, amount ->
                        change.consume()
                        drag += amount
                    }
                } else Modifier
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "${table.label}, ${table.seats} seats, $statusText" +
                    if (orders.isNotEmpty()) ", ${orders.size} open orders" else ""
            }
    ) {
        // Chairs around the table.
        Canvas(Modifier.fillMaxSize()) {
            drawChairs(shape, table.seats.toInt(), chairInset.toPx(), chairColor)
        }

        // Table top.
        Box(
            Modifier
                .fillMaxSize()
                .padding(chairInset)
                .shadow(if (dragging) 10.dp else 1.dp, bodyShape)
                .clip(bodyShape)
                .background(fill)
                .border(if (needsAttention) 3.dp else 2.dp, ring, bodyShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    table.shortLabel(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    when {
                        editing -> "${table.seats} seats"
                        table.occupied && minutes != null -> formatDuration(minutes)
                        table.occupied -> "In use"
                        else -> "${table.seats} seats"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }

        // Open-order badge: amber = waiting for the kitchen to accept.
        if (orders.isNotEmpty() && !editing) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (needsAttention) colors.attention else MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${orders.size}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (needsAttention) colors.onAttention else MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** "Table 12" -> "T12"; anything else is shown as-is. */
fun DiningTable.shortLabel(): String =
    label.removePrefix("Table ").takeIf { it != label }?.let { "T$it" } ?: label.ifEmpty { id }

/** Chairs sit in the [inset] band around the table top. */
private fun DrawScope.drawChairs(shape: TableShape, seats: Int, inset: Float, color: Color) {
    if (seats <= 0) return
    val depth = inset * 0.62f
    val chairLen = inset * 1.5f
    val radius = CornerRadius(depth / 2.5f)

    fun chair(center: Offset, horizontal: Boolean) {
        val s = if (horizontal) Size(chairLen, depth) else Size(depth, chairLen)
        drawRoundRect(color, topLeft = center - Offset(s.width / 2, s.height / 2), size = s, cornerRadius = radius)
    }

    when (shape) {
        TableShape.ROUND -> {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2 - inset / 2
            repeat(seats) { i ->
                val angle = (2 * PI * i / seats - PI / 2).toFloat()
                val p = Offset(c.x + r * cos(angle), c.y + r * sin(angle))
                rotate(degrees = angle * 180f / PI.toFloat() + 90f, pivot = p) { chair(p, horizontal = true) }
            }
        }
        else -> {
            // Long tables seat people along the two long sides; square tables use all four.
            val sides = IntArray(4) // top, bottom, left, right
            val order = if (shape == TableShape.LONG) intArrayOf(0, 1) else intArrayOf(0, 1, 2, 3)
            repeat(seats) { i -> sides[order[i % order.size]]++ }
            val top = inset / 2
            val bottom = size.height - inset / 2
            val left = inset / 2
            val right = size.width - inset / 2
            fun spread(count: Int, from: Float, to: Float) =
                (1..count).map { from + (to - from) * it / (count + 1) }
            spread(sides[0], inset, size.width - inset).forEach { chair(Offset(it, top), true) }
            spread(sides[1], inset, size.width - inset).forEach { chair(Offset(it, bottom), true) }
            spread(sides[2], inset, size.height - inset).forEach { chair(Offset(left, it), false) }
            spread(sides[3], inset, size.height - inset).forEach { chair(Offset(right, it), false) }
        }
    }
}

// ---------- Legend ----------

@Composable
fun FloorLegend(modifier: Modifier = Modifier) {
    val c = statusColors()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(c.freeContainer, c.free, "Free")
        LegendItem(c.occupiedContainer, c.occupied, "Occupied")
        LegendItem(c.attention, c.attention, "New order", round = true)
    }
}

@Composable
private fun LegendItem(fill: Color, border: Color, label: String, round: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val s = if (round) CircleShape else RoundedCornerShape(4.dp)
        Box(Modifier.size(14.dp).clip(s).background(fill).border(2.dp, border, s))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
