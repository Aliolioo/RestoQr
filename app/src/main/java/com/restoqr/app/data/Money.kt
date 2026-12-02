package com.restoqr.app.data

import java.text.NumberFormat
import java.util.Locale

/** Change this one locale to switch the whole app's currency formatting. */
private val CURRENCY_LOCALE: Locale = Locale.forLanguageTag("id-ID")

object Money {
    private val formatter = NumberFormat.getCurrencyInstance(CURRENCY_LOCALE).apply {
        maximumFractionDigits = 0
    }

    fun format(amount: Long): String = formatter.format(amount)
}
