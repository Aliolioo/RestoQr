package com.restoqr.app.data

import kotlin.random.Random

/** Short share codes like "K7QM2X". No 0/O or 1/I, so they're easy to read out loud. */
object ReferralCodes {
    const val LENGTH = 6
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun generate(random: Random = Random.Default): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")

    /** What the user typed, cleaned up; null if it can't be a code. */
    fun normalize(raw: String): String? {
        val code = raw.trim().uppercase().replace(" ", "").replace("-", "")
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    /** "+6281234567890" -> "+62812 •••• 7890", so referrers see who joined without the full number. */
    fun maskPhone(e164: String?): String {
        if (e164 == null || e164.length < 10) return "A friend"
        return e164.take(6) + " •••• " + e164.takeLast(4)
    }

    fun shareText(code: String): String =
        "Join me on RestoQR! Sign in with your phone, enter my code $code under Invite friends, " +
            "and get ${Money.format(Vouchers.REFERRED.value)} off your first order."
}
