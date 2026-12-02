package com.restoqr.app.data

import com.restoqr.app.data.model.MemberTier
import org.junit.Assert.assertEquals
import org.junit.Test

class PointsTest {

    @Test fun `earn one point per full Rp10000`() {
        assertEquals(0, Points.earned(9_999, MemberTier.NONE))
        assertEquals(4, Points.earned(45_000, MemberTier.NONE))
    }

    @Test fun `member tiers multiply points`() {
        assertEquals(8, Points.earned(45_000, MemberTier.SILVER))
        assertEquals(12, Points.earned(45_000, MemberTier.GOLD))
    }

    @Test fun `points are worth Rp5000 per block of 10`() {
        assertEquals(0, Points.value(9))
        assertEquals(15_000, Points.value(35))
    }

    @Test fun `redeem is limited by balance`() =
        assertEquals(30, Points.maxRedeemable(balance = 37, amountDue = 100_000))

    @Test fun `redeem never exceeds the bill`() {
        assertEquals(20, Points.maxRedeemable(balance = 500, amountDue = 12_000))
        assertEquals(0, Points.maxRedeemable(balance = 500, amountDue = 4_000))
    }
}
