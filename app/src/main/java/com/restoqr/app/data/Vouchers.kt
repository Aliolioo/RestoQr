package com.restoqr.app.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Voucher rules. The automatic vouchers (welcome, birthday) have fixed terms that
 * firestore.rules checks too, so keep the two in sync when changing them.
 */
object Vouchers {
    const val TYPE_AMOUNT = "amount"
    const val TYPE_PERCENT = "percent"

    const val SOURCE_WELCOME = "welcome"
    const val SOURCE_BIRTHDAY = "birthday"
    const val SOURCE_GIFT = "gift"
    const val SOURCE_REFERRAL = "referral"

    /** Rp10.000 off a first order of Rp30.000 or more, for phone-verified accounts. */
    val WELCOME = Terms(
        id = "welcome", source = SOURCE_WELCOME, title = "Welcome gift",
        type = TYPE_AMOUNT, value = 10_000, maxDiscount = 0, minSpend = 30_000, validDays = 30,
    )

    /** 20% off (up to Rp50.000) during the guest's birthday month. */
    fun birthday(year: Int) = Terms(
        id = "birthday-$year", source = SOURCE_BIRTHDAY, title = "Birthday treat",
        type = TYPE_PERCENT, value = 20, maxDiscount = 50_000, minSpend = 0, validDays = 0,
    )

    /** For a new user who enters a friend's invite code. */
    val REFERRED = Terms(
        id = "referred", source = SOURCE_REFERRAL, title = "Invited by a friend",
        type = TYPE_AMOUNT, value = 15_000, maxDiscount = 0, minSpend = 40_000, validDays = 30,
    )

    /** For the inviter, once the friend's first order has been served. */
    fun referralReward(friendUid: String) = Terms(
        id = "referral-$friendUid", source = SOURCE_REFERRAL, title = "Thanks for inviting a friend",
        type = TYPE_AMOUNT, value = 15_000, maxDiscount = 0, minSpend = 40_000, validDays = 30,
    )

    /** Staff send this to a guest whose meal didn't go well. */
    fun gift(orderId: String) = Terms(
        id = "gift-$orderId", source = SOURCE_GIFT, title = "A treat from the team",
        type = TYPE_AMOUNT, value = 10_000, maxDiscount = 0, minSpend = 0, validDays = 30,
    )

    data class Terms(
        val id: String,
        val source: String,
        val title: String,
        val type: String,
        val value: Long,
        val maxDiscount: Long,
        val minSpend: Long,
        /** 0 = valid until the end of the current month. */
        val validDays: Int,
    )

    /** Rupiah off [amount], or 0 when the minimum spend isn't met. Never more than [amount]. */
    fun discount(type: String, value: Long, maxDiscount: Long, minSpend: Long, amount: Long): Long {
        if (amount <= 0 || amount < minSpend) return 0
        val raw = when (type) {
            TYPE_PERCENT -> amount * value / 100
            else -> value
        }
        val capped = if (maxDiscount > 0) minOf(raw, maxDiscount) else raw
        return capped.coerceIn(0, amount)
    }

    /** One-line summary, e.g. "Rp10.000 off · min. Rp30.000". */
    fun describe(type: String, value: Long, maxDiscount: Long, minSpend: Long): String = buildString {
        if (type == TYPE_PERCENT) {
            append("$value% off")
            if (maxDiscount > 0) append(" (up to ${Money.format(maxDiscount)})")
        } else {
            append("${Money.format(value)} off")
        }
        if (minSpend > 0) append(" · min. ${Money.format(minSpend)}")
    }

    /** Expiry in epoch millis for vouchers issued at [nowMillis]. Months follow UTC, like firestore.rules. */
    fun expiryMillis(terms: Terms, nowMillis: Long): Long {
        if (terms.validDays > 0) return nowMillis + terms.validDays * DAY_MILLIS
        return utc(nowMillis).apply {
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
        }.timeInMillis
    }

    /** Current (year, month 1-12) in UTC, matching request.time in the security rules. */
    fun utcYearMonth(nowMillis: Long): Pair<Int, Int> =
        utc(nowMillis).let { it.get(Calendar.YEAR) to it.get(Calendar.MONTH) + 1 }

    private fun utc(millis: Long) = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000
}
