package com.restoqr.app.data

import com.google.firebase.firestore.FirebaseFirestore
import com.restoqr.app.data.model.TableShape
import kotlinx.coroutines.tasks.await

/** Writes a sample restaurant so the app can be tried end to end. Requires a staff account. */
class DemoSeeder(private val db: FirebaseFirestore) {

    suspend fun seed(restaurantId: String = DEMO_RESTAURANT_ID) {
        val restaurant = db.collection("restaurants").document(restaurantId)
        val batch = db.batch()

        batch.set(restaurant, mapOf("name" to "Warung Demo", "address" to "Jl. Contoh No. 1"))

        listOf(
            Item("nasi-goreng", "Nasi Goreng", "Fried rice with egg and crackers", "Mains", 35_000, 20),
            Item("mie-ayam", "Mie Ayam", "Chicken noodles with bok choy", "Mains", 30_000, 15),
            Item("sate-ayam", "Sate Ayam", "10 skewers with peanut sauce", "Mains", 40_000, 3),
            Item("gado-gado", "Gado-Gado", "Vegetables with peanut dressing", "Mains", 28_000, 0),
            Item("es-teh", "Es Teh Manis", "Sweet iced tea", "Drinks", 8_000, 50),
            Item("es-jeruk", "Es Jeruk", "Fresh iced orange", "Drinks", 12_000, 30),
            Item("pisang-goreng", "Pisang Goreng", "Fried banana with palm sugar", "Desserts", 15_000, 10),
        ).forEach { item ->
            batch.set(
                restaurant.collection("menu").document(item.id),
                mapOf(
                    "name" to item.name,
                    "description" to item.description,
                    "category" to item.category,
                    "price" to item.price,
                    "stock" to item.stock,
                    "active" to true,
                )
            )
        }

        DEMO_LAYOUT.forEachIndexed { index, t ->
            val n = index + 1
            batch.set(
                restaurant.collection("tables").document("T$n"),
                mapOf(
                    "label" to "Table $n",
                    "seats" to t.seats,
                    "shape" to t.shape.key,
                    "x" to t.x,
                    "y" to t.y,
                    "occupied" to false,
                    "occupiedBy" to null,
                    "occupiedAt" to null,
                )
            )
        }

        batch.commit().await()
    }

    private data class Item(
        val id: String, val name: String, val description: String,
        val category: String, val price: Long, val stock: Long,
    )

    data class TableSpot(val shape: TableShape, val seats: Long, val x: Double, val y: Double)

    companion object {
        const val DEMO_RESTAURANT_ID = "demo"

        /** A small dining room on the 12 x 15 floor grid (kitchen along the top). */
        val DEMO_LAYOUT = listOf(
            TableSpot(TableShape.SQUARE, 4, 0.75, 2.5),
            TableSpot(TableShape.SQUARE, 4, 4.5, 2.5),
            TableSpot(TableShape.ROUND, 2, 8.75, 2.7),
            TableSpot(TableShape.SQUARE, 4, 0.75, 6.75),
            TableSpot(TableShape.LONG, 6, 4.5, 6.75),
            TableSpot(TableShape.ROUND, 2, 8.75, 6.95),
            TableSpot(TableShape.LONG, 8, 0.75, 10.75),
            TableSpot(TableShape.ROUND, 2, 8.75, 10.95),
        )
    }
}
