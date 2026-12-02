package com.restoqr.app.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.OrderStatus
import com.restoqr.app.data.model.PaymentStatus
import com.restoqr.app.data.model.PointsEntry
import com.restoqr.app.data.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import java.util.Calendar

class OrderRepository(private val db: FirebaseFirestore) {

    private fun orders(restaurantId: String) =
        db.collection("restaurants").document(restaurantId).collection("orders")

    /**
     * Today's orders, newest first. Filtering by date only (and status on the
     * phone) avoids needing a composite Firestore index.
     */
    fun observeToday(restaurantId: String): Flow<List<Order>> {
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.time
        return orders(restaurantId)
            .whereGreaterThanOrEqualTo("createdAt", Timestamp(startOfDay))
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .observe { it.toObjects(Order::class.java) }
    }

    /**
     * A guest's own orders at this restaurant. Filtering by uid only (date and table on
     * the phone) keeps this within the security rules without a composite index.
     */
    fun observeMine(restaurantId: String, uid: String): Flow<List<Order>> =
        orders(restaurantId).whereEqualTo("uid", uid)
            .observe { snap -> snap.toObjects(Order::class.java).sortedByDescending { it.createdAt } }

    /** Staff: the guest paid at the cashier. */
    suspend fun markPaidCash(restaurantId: String, orderId: String) {
        orders(restaurantId).document(orderId).update(
            mapOf(
                "paymentStatus" to PaymentStatus.PAID,
                "paymentMethod" to "cash",
                "paidAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    suspend fun setStatus(restaurantId: String, orderId: String, status: String) {
        if (status == OrderStatus.SERVED) return serve(restaurantId, orderId)
        orders(restaurantId).document(orderId).update("status", status).await()
    }

    /** Marks an order served and credits the guest's loyalty points, exactly once. */
    private suspend fun serve(restaurantId: String, orderId: String) {
        val orderRef = orders(restaurantId).document(orderId)
        db.runTransaction { tx ->
            val order = tx.get(orderRef).toObject(Order::class.java) ?: return@runTransaction
            val guestRef = order.uid.takeIf { it.isNotEmpty() }?.let { db.collection("users").document(it) }
            val guest = guestRef?.let { tx.get(it).toObject(UserProfile::class.java) }
            if (order.pointsEarned != null) {
                tx.update(orderRef, "status", OrderStatus.SERVED)
                return@runTransaction
            }
            val earned = Points.earned(order.total, MemberTier.fromName(order.memberTier))
            tx.update(orderRef, mapOf("status" to OrderStatus.SERVED, "pointsEarned" to earned))
            if (earned > 0 && guestRef != null) {
                tx.update(guestRef, "points", FieldValue.increment(earned))
                tx.set(
                    guestRef.collection("points").document(),
                    mapOf(
                        "delta" to earned,
                        "reason" to PointsEntry.EARNED,
                        "orderId" to orderId,
                        "restaurantId" to restaurantId,
                        "createdAt" to FieldValue.serverTimestamp(),
                    )
                )
            }
            // A friend's first served order rewards whoever invited them.
            val inviter = guest?.referredBy
            if (guestRef != null && inviter != null && !guest.referralRewarded) {
                val inviterRef = db.collection("users").document(inviter)
                val reward = Vouchers.referralReward(order.uid)
                tx.update(guestRef, "referralRewarded", true)
                tx.set(inviterRef.collection("vouchers").document(reward.id), reward.toDocument(System.currentTimeMillis()))
                tx.update(
                    inviterRef.collection("referrals").document(order.uid),
                    mapOf("rewarded" to true, "rewardedAt" to FieldValue.serverTimestamp()),
                )
            }
        }.await()
    }
}
