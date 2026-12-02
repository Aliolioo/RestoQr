package com.restoqr.app.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.restoqr.app.data.model.DiningTable
import com.restoqr.app.data.model.TableShape
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

enum class CheckInResult { SEATED, OCCUPIED_BY_OTHER, NOT_FOUND }

class TableRepository(private val db: FirebaseFirestore) {

    private fun tables(restaurantId: String) =
        db.collection("restaurants").document(restaurantId).collection("tables")

    fun observeTable(restaurantId: String, tableId: String): Flow<DiningTable?> =
        tables(restaurantId).document(tableId).observe { it.toObject(DiningTable::class.java) }

    fun observeTables(restaurantId: String): Flow<List<DiningTable>> =
        tables(restaurantId).observe { snap ->
            snap.toObjects(DiningTable::class.java).sortedWith(TABLE_ORDER)
        }

    /**
     * Claims the table for [uid]. Re-scanning a table you already hold is fine, and
     * a guest may take over a table staff marked as a walk-in (they're the walk-in).
     */
    suspend fun checkIn(restaurantId: String, tableId: String, uid: String): CheckInResult {
        val ref = tables(restaurantId).document(tableId)
        return db.runTransaction { tx ->
            val table = tx.get(ref).toObject(DiningTable::class.java)
            when {
                table == null -> CheckInResult.NOT_FOUND
                table.occupied && table.occupiedBy == uid -> CheckInResult.SEATED
                table.occupied && table.occupiedBy == DiningTable.WALK_IN -> {
                    tx.update(ref, "occupiedBy", uid) // keep the original occupiedAt
                    CheckInResult.SEATED
                }
                table.occupied -> CheckInResult.OCCUPIED_BY_OTHER
                else -> {
                    tx.update(
                        ref, mapOf(
                            "occupied" to true,
                            "occupiedBy" to uid,
                            "occupiedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                    CheckInResult.SEATED
                }
            }
        }.await()
    }

    /** The diner frees their own table when leaving. */
    suspend fun leave(restaurantId: String, tableId: String, uid: String) {
        val ref = tables(restaurantId).document(tableId)
        db.runTransaction { tx ->
            val table = tx.get(ref).toObject(DiningTable::class.java)
            if (table != null && table.occupied && table.occupiedBy == uid) tx.update(ref, FREE)
        }.await()
    }

    // ---- Staff actions ----

    /** Staff can free any table (e.g. a guest left without tapping "Leave"). */
    suspend fun release(restaurantId: String, tableId: String) {
        tables(restaurantId).document(tableId).update(FREE).await()
    }

    /** Staff seat guests who didn't scan. A guest scanning later takes the table over. */
    suspend fun seatWalkIn(restaurantId: String, tableId: String) {
        tables(restaurantId).document(tableId).update(
            mapOf(
                "occupied" to true,
                "occupiedBy" to DiningTable.WALK_IN,
                "occupiedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    suspend fun move(restaurantId: String, tableId: String, x: Double, y: Double) {
        tables(restaurantId).document(tableId).update(mapOf("x" to x, "y" to y)).await()
    }

    suspend fun configure(restaurantId: String, tableId: String, seats: Long, shape: TableShape) {
        tables(restaurantId).document(tableId)
            .update(mapOf("seats" to seats, "shape" to shape.key)).await()
    }

    /** Adds the next numbered table (T1, T2, ...) at [x], [y]. Returns its id. */
    suspend fun add(restaurantId: String, existing: List<DiningTable>, x: Double, y: Double): String {
        val next = (existing.mapNotNull { it.id.removePrefix("T").toIntOrNull() }.maxOrNull() ?: 0) + 1
        val id = "T$next"
        tables(restaurantId).document(id).set(
            mapOf(
                "label" to "Table $next",
                "seats" to 4,
                "shape" to TableShape.SQUARE.key,
                "x" to x,
                "y" to y,
                "occupied" to false,
                "occupiedBy" to null,
                "occupiedAt" to null,
            )
        ).await()
        return id
    }

    suspend fun delete(restaurantId: String, tableId: String) {
        tables(restaurantId).document(tableId).delete().await()
    }

    private companion object {
        val FREE: Map<String, Any?> = mapOf("occupied" to false, "occupiedBy" to null, "occupiedAt" to null)

        /** T2 before T10: sort by the number in the id when there is one. */
        val TABLE_ORDER = compareBy<DiningTable>(
            { it.id.removePrefix("T").toIntOrNull() ?: Int.MAX_VALUE },
            { it.id },
        )
    }
}
