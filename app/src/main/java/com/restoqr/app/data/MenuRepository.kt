package com.restoqr.app.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.MenuItem
import com.restoqr.app.data.model.PaymentStatus
import com.restoqr.app.data.model.PointsEntry
import com.restoqr.app.data.model.Voucher
import com.restoqr.app.data.model.isActive
import com.restoqr.app.data.model.Restaurant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

class MenuRepository(private val db: FirebaseFirestore) {

    private fun restaurant(id: String) = db.collection("restaurants").document(id)
    private fun menu(restaurantId: String) = restaurant(restaurantId).collection("menu")

    fun observeRestaurant(id: String): Flow<Restaurant?> =
        restaurant(id).observe { it.toObject(Restaurant::class.java) }

    /** Live menu: any stock change by staff or other diners shows up immediately. */
    fun observeMenu(restaurantId: String): Flow<List<MenuItem>> =
        menu(restaurantId).observe { snap ->
            snap.toObjects(MenuItem::class.java).sortedWith(compareBy({ it.category }, { it.name }))
        }

    /**
     * Places an order and takes the items out of stock in one transaction, so two
     * diners cannot both buy the last portion. [redeemPoints] are taken off the
     * guest's balance in the same transaction. Returns the new order id.
     */
    suspend fun placeOrder(
        restaurantId: String,
        tableId: String,
        uid: String,
        cart: Map<String, Int>,
        tier: MemberTier,
        redeemPoints: Long = 0,
        voucherId: String? = null,
    ): String {
        val wanted = cart.filterValues { it > 0 }
        if (wanted.isEmpty()) throw UserFacingException("Your cart is empty.")
        val orderRef = restaurant(restaurantId).collection("orders").document()
        val userRef = db.collection("users").document(uid)

        db.runTransaction { tx ->
            // All reads must happen before any writes in a Firestore transaction.
            val lines = wanted.map { (itemId, qty) ->
                val snap = tx.get(menu(restaurantId).document(itemId))
                val item = snap.toObject(MenuItem::class.java)
                    ?: throw UserFacingException("An item in your cart is no longer on the menu.")
                if (item.soldOut) throw UserFacingException("${item.name} is sold out.")
                if (item.stock < qty) throw UserFacingException("Only ${item.stock} x ${item.name} left.")
                Triple(snap.reference, item, qty)
            }
            val balance = if (redeemPoints > 0) tx.get(userRef).getLong("points") ?: 0 else 0
            val voucherRef = voucherId?.let { userRef.collection("vouchers").document(it) }
            val voucher = voucherRef?.let {
                tx.get(it).toObject(Voucher::class.java)?.takeIf { v -> v.isActive() }
                    ?: throw UserFacingException("That voucher has already been used or has expired.")
            }

            val subtotal = lines.sumOf { (_, item, qty) -> item.price * qty }
            val discount = subtotal * tier.discountPercent / 100
            val voucherDiscount = voucher?.let {
                Vouchers.discount(it.type, it.value, it.maxDiscount, it.minSpend, subtotal - discount)
            } ?: 0
            if (voucher != null && voucherDiscount == 0L) {
                throw UserFacingException("Spend at least ${Money.format(voucher.minSpend)} to use ${voucher.title}.")
            }
            val afterVoucher = subtotal - discount - voucherDiscount
            // Re-check against the live balance and bill: another phone may have spent points.
            if (redeemPoints > Points.maxRedeemable(balance, afterVoucher)) {
                throw UserFacingException("You don't have enough points for that. Check your cart again.")
            }
            val pointsDiscount = Points.value(redeemPoints)

            lines.forEach { (ref, item, qty) -> tx.update(ref, "stock", item.stock - qty) }

            if (voucherRef != null) {
                tx.update(voucherRef, mapOf("usedAt" to FieldValue.serverTimestamp(), "usedOrderId" to orderRef.id))
            }

            if (redeemPoints > 0) {
                tx.update(userRef, "points", balance - redeemPoints)
                tx.set(
                    userRef.collection("points").document(),
                    mapOf(
                        "delta" to -redeemPoints,
                        "reason" to PointsEntry.REDEEMED,
                        "orderId" to orderRef.id,
                        "restaurantId" to restaurantId,
                        "createdAt" to FieldValue.serverTimestamp(),
                    )
                )
            }
            tx.set(
                orderRef,
                mapOf(
                    "uid" to uid,
                    "tableId" to tableId,
                    "items" to lines.map { (_, item, qty) ->
                        mapOf("itemId" to item.id, "name" to item.name, "price" to item.price, "qty" to qty)
                    },
                    "subtotal" to subtotal,
                    "memberTier" to tier.name,
                    "discount" to discount,
                    "voucherId" to voucher?.id,
                    "voucherTitle" to voucher?.title,
                    "voucherDiscount" to voucherDiscount,
                    "pointsRedeemed" to redeemPoints,
                    "pointsDiscount" to pointsDiscount,
                    "total" to afterVoucher - pointsDiscount,
                    "status" to "placed",
                    "paymentStatus" to PaymentStatus.UNPAID,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            )
        }.await()

        return orderRef.id
    }

    // ---- Staff actions ----

    suspend fun adjustStock(restaurantId: String, itemId: String, delta: Long) {
        val ref = menu(restaurantId).document(itemId)
        db.runTransaction { tx ->
            val current = tx.get(ref).getLong("stock") ?: 0
            tx.update(ref, "stock", (current + delta).coerceAtLeast(0))
        }.await()
    }

    suspend fun setActive(restaurantId: String, itemId: String, active: Boolean) {
        menu(restaurantId).document(itemId).update("active", active).await()
    }
}
