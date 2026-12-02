package com.restoqr.app.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.restoqr.app.data.model.Order
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.Voucher
import com.restoqr.app.data.model.isGuest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import java.util.Date

class VoucherRepository(private val db: FirebaseFirestore) {

    private fun userRef(uid: String) = db.collection("users").document(uid)
    private fun vouchers(uid: String) = userRef(uid).collection("vouchers")

    /** All of the user's vouchers, used and expired included; newest first. */
    fun observe(uid: String): Flow<List<Voucher>> =
        vouchers(uid).observe { snap ->
            snap.toObjects(Voucher::class.java).sortedByDescending { it.createdAt }
        }

    /**
     * Hands out the welcome voucher and this year's birthday voucher when they're due.
     * Only phone-verified accounts qualify, so reinstalling the app can't farm vouchers.
     */
    suspend fun issueDue(profile: UserProfile, nowMillis: Long = System.currentTimeMillis()) {
        if (profile.isGuest || profile.uid.isEmpty()) return
        issueOnce(profile.uid, Vouchers.WELCOME, nowMillis)
        val (year, month) = Vouchers.utcYearMonth(nowMillis)
        if (profile.birthdayMonth?.toInt() == month) {
            issueOnce(profile.uid, Vouchers.birthday(year), nowMillis)
        }
    }

    /** Birthdays can be set once, so nobody moves theirs around for extra vouchers. */
    suspend fun setBirthday(uid: String, month: Int, day: Int) {
        userRef(uid).update(mapOf("birthdayMonth" to month.toLong(), "birthdayDay" to day.toLong())).await()
    }

    /** Staff: send the guest of [order] a voucher, once per order. */
    suspend fun gift(restaurantId: String, order: Order) {
        if (order.voucherGifted) throw UserFacingException("This guest already got a voucher for this order.")
        val terms = Vouchers.gift(order.id)
        db.batch()
            .set(vouchers(order.uid).document(terms.id), terms.toDocument(System.currentTimeMillis()))
            .update(
                db.collection("restaurants").document(restaurantId).collection("orders").document(order.id),
                "voucherGifted", true,
            )
            .commit()
            .await()
    }

    private suspend fun issueOnce(uid: String, terms: Vouchers.Terms, nowMillis: Long) {
        val ref = vouchers(uid).document(terms.id)
        db.runTransaction { tx ->
            if (!tx.get(ref).exists()) tx.set(ref, terms.toDocument(nowMillis))
        }.await()
    }
}

/** Firestore fields for a voucher with these terms, issued at [nowMillis]. */
internal fun Vouchers.Terms.toDocument(nowMillis: Long) = mapOf(
    "title" to title,
    "source" to source,
    "type" to type,
    "value" to value,
    "maxDiscount" to maxDiscount,
    "minSpend" to minSpend,
    "expiresAt" to Timestamp(Date(Vouchers.expiryMillis(this, nowMillis))),
    "usedAt" to null,
    "usedOrderId" to null,
    "createdAt" to FieldValue.serverTimestamp(),
)
