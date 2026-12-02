package com.restoqr.app.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.restoqr.app.data.model.Referral
import com.restoqr.app.data.model.UserProfile
import com.restoqr.app.data.model.isGuest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await

/**
 * Invite-a-friend. The friend gets a voucher when they enter a code; the person who
 * invited them gets theirs when the friend's first order is served (OrderRepository).
 *
 * referralCodes/{code}               -> { uid }  so a typed code can be looked up
 * users/{uid}/referrals/{friendUid}  -> Referral
 */
class ReferralRepository(private val db: FirebaseFirestore) {

    private fun userRef(uid: String) = db.collection("users").document(uid)
    private fun codeRef(code: String) = db.collection("referralCodes").document(code)

    fun observeReferrals(uid: String): Flow<List<Referral>> =
        userRef(uid).collection("referrals")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .observe { it.toObjects(Referral::class.java) }

    /** The user's share code, created the first time it's needed. Phone accounts only. */
    suspend fun ensureCode(profile: UserProfile): String {
        profile.referralCode?.let { return it }
        if (profile.isGuest) throw UserFacingException("Sign in with your phone to get your invite code.")
        repeat(5) {
            val code = ReferralCodes.generate()
            val created = db.runTransaction { tx ->
                if (tx.get(codeRef(code)).exists()) return@runTransaction false // taken, try another
                tx.set(codeRef(code), mapOf("uid" to profile.uid, "createdAt" to FieldValue.serverTimestamp()))
                tx.update(userRef(profile.uid), "referralCode", code)
                true
            }.await()
            if (created) return code
        }
        throw UserFacingException("Could not create your invite code. Please try again.")
    }

    /** Enters a friend's code: links the two accounts and gives this user their voucher. */
    suspend fun redeem(profile: UserProfile, rawCode: String) {
        if (profile.isGuest) throw UserFacingException("Sign in with your phone first.")
        if (profile.referredBy != null) throw UserFacingException("You've already used an invite code.")
        val code = ReferralCodes.normalize(rawCode)
            ?: throw UserFacingException("Codes are ${ReferralCodes.LENGTH} letters and numbers, like K7QM2X.")
        val friendUid = codeRef(code).get().await().getString("uid")
            ?: throw UserFacingException("We couldn't find that code. Check it with your friend.")
        if (friendUid == profile.uid) throw UserFacingException("That's your own code. Share it with friends instead!")

        db.batch()
            .update(userRef(profile.uid), mapOf("referredBy" to friendUid, "referredByCode" to code))
            .set(
                userRef(profile.uid).collection("vouchers").document(Vouchers.REFERRED.id),
                Vouchers.REFERRED.toDocument(System.currentTimeMillis()),
            )
            .set(
                userRef(friendUid).collection("referrals").document(profile.uid),
                mapOf(
                    "maskedPhone" to ReferralCodes.maskPhone(profile.phoneNumber),
                    "rewarded" to false,
                    "rewardedAt" to null,
                    "createdAt" to FieldValue.serverTimestamp(),
                ),
            )
            .commit()
            .await()
    }
}
