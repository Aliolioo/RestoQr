package com.restoqr.app.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.restoqr.app.data.model.MemberTier
import com.restoqr.app.data.model.PointsEntry
import com.restoqr.app.data.model.UserProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.concurrent.TimeUnit

class MemberRepository(private val db: FirebaseFirestore) {

    private fun userRef(uid: String) = db.collection("users").document(uid)

    fun observeProfile(uid: String): Flow<UserProfile?> =
        userRef(uid).observe { it.toObject(UserProfile::class.java) }

    /** Latest points activity first. */
    fun observePointsHistory(uid: String, limit: Long = 50): Flow<List<PointsEntry>> =
        userRef(uid).collection("points")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
            .observe { it.toObjects(PointsEntry::class.java) }

    /**
     * MVP only: the client writes its own membership after a (fake) purchase.
     * For production, a Cloud Function should verify the Google Play purchase
     * token and write these fields, and the security rules should stop clients
     * writing them (see firestore.rules).
     */
    suspend fun activate(uid: String, tier: MemberTier, days: Long = 30) {
        val until = Timestamp(Date(System.currentTimeMillis() + TimeUnit.DAYS.toMillis(days)))
        userRef(uid).update(mapOf("memberTier" to tier.name, "memberUntil" to until)).await()
    }

    suspend fun cancel(uid: String) {
        userRef(uid).update(mapOf("memberTier" to MemberTier.NONE.name, "memberUntil" to null)).await()
    }
}

/** Swap in a Google Play Billing implementation for production. */
interface BillingGateway {
    /** Returns true if the user completed payment for [tier]. */
    suspend fun purchase(tier: MemberTier): Boolean
}

class FakeBillingGateway : BillingGateway {
    override suspend fun purchase(tier: MemberTier): Boolean {
        delay(800) // pretend to talk to the store
        return true
    }
}
