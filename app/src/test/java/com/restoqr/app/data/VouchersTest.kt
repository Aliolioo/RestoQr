package com.restoqr.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class VouchersTest {

    private fun discount(t: Vouchers.Terms, amount: Long) =
        Vouchers.discount(t.type, t.value, t.maxDiscount, t.minSpend, amount)

    @Test fun `welcome voucher needs the minimum spend`() {
        assertEquals(0, discount(Vouchers.WELCOME, 29_999))
        assertEquals(10_000, discount(Vouchers.WELCOME, 30_000))
    }

    @Test fun `birthday percent is capped`() {
        assertEquals(20_000, discount(Vouchers.birthday(2026), 100_000))
        assertEquals(50_000, discount(Vouchers.birthday(2026), 400_000))
    }

    @Test fun `discount never exceeds the bill`() =
        assertEquals(6_000, discount(Vouchers.gift("o1"), 6_000))

    @Test fun `birthday voucher lasts until the end of the UTC month`() {
        val now = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { set(2026, Calendar.FEBRUARY, 10, 8, 0) }
        val end = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = Vouchers.expiryMillis(Vouchers.birthday(2026), now.timeInMillis)
        }
        assertEquals(Calendar.FEBRUARY, end.get(Calendar.MONTH))
        assertEquals(28, end.get(Calendar.DAY_OF_MONTH))
    }

    @Test fun `describe mentions cap and minimum spend`() {
        val birthday = Vouchers.describe("percent", 20, 50_000, 0)
        assertEquals(true, birthday.startsWith("20% off (up to "))
        assertEquals(false, birthday.contains("min."))
        assertEquals(true, Vouchers.describe("amount", 10_000, 0, 30_000).contains(" · min. "))
    }
}
