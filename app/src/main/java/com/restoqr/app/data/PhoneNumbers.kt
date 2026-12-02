package com.restoqr.app.data

/** Turns what people type ("0812-3456-7890", "+62 812...") into E.164 ("+6281234567890"). */
object PhoneNumbers {
    /** Indonesia, to match the rupiah prices. Numbers starting with + keep their own country. */
    const val DEFAULT_COUNTRY_CODE = "62"

    private val SEPARATORS = Regex("[\\s().-]")
    private val DIGITS = Regex("^[0-9]+$")

    fun normalize(raw: String, countryCode: String = DEFAULT_COUNTRY_CODE): String? {
        val text = raw.trim().replace(SEPARATORS, "")
        val international = when {
            text.startsWith("+") -> text.substring(1)
            text.startsWith("00") -> text.substring(2)
            text.startsWith("0") -> countryCode + text.substring(1)
            text.startsWith(countryCode) -> text
            else -> countryCode + text
        }
        // E.164 allows at most 15 digits; anything under 8 can't be a mobile number.
        if (!DIGITS.matches(international) || international.length !in 8..15) return null
        return "+$international"
    }
}
