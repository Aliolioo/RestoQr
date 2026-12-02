package com.restoqr.app.data

import com.restoqr.app.data.model.MemberTier

/**
 * Loyalty points rules, kept in one place so the cart, the order transaction and
 * the staff "served" action all agree.
 *
 * Earn: 1 point per Rp10.000 paid, times the member tier's multiplier, credited
 * when staff mark the order served. Redeem: blocks of 10 points = Rp5.000 off.
 * So a guest gets 5% back, Silver 10% and Gold 15%.
 */
object Points {
    const val SPEND_PER_POINT = 10_000L
    const val REDEEM_BLOCK = 10L
    const val BLOCK_VALUE = 5_000L

    fun earned(totalPaid: Long, tier: MemberTier): Long =
        (totalPaid.coerceAtLeast(0) / SPEND_PER_POINT) * tier.pointsMultiplier

    /** Rupiah value of [points] when redeemed. */
    fun value(points: Long): Long = points / REDEEM_BLOCK * BLOCK_VALUE

    /** The most points that can be spent on a bill of [amountDue], in whole blocks. */
    fun maxRedeemable(balance: Long, amountDue: Long): Long {
        val blocks = minOf(balance / REDEEM_BLOCK, amountDue.coerceAtLeast(0) / BLOCK_VALUE)
        return blocks.coerceAtLeast(0) * REDEEM_BLOCK
    }
}
