package com.timeorganizer.usagetracker.receipt

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

/** **Pure.** The words of the scan screen's line (decision 05-4) that don't come from string resources. */
object ScanText {

    /** The chains the server knows by IČO; anything else is shown by its company name. */
    private val CHAINS = setOf("Tesco", "Lidl", "Kaufland", "Billa")

    /** The shop to name: its chain when the server knows it, else the company's name; `null` when neither came. */
    fun shop(receipt: StoredReceipt): String? =
        receipt.chain?.takeIf { it in CHAINS } ?: receipt.storeName?.trim()?.takeIf { it.isNotEmpty() }

    /** `90,19 €` in [locale]'s way; `null` without a total. An unknown currency code shows the bare number with it. */
    fun money(total: BigDecimal?, currency: String?, locale: Locale): String? {
        total ?: return null
        val code = currency?.takeIf { it.isNotBlank() } ?: "EUR"
        return try {
            NumberFormat.getCurrencyInstance(locale).apply { this.currency = Currency.getInstance(code) }.format(total)
        } catch (_: IllegalArgumentException) {
            "${total.toPlainString()} $code"
        }
    }

    /** `Tesco · 90,19 €`; whichever half is known, or `null`. */
    fun line(receipt: StoredReceipt, locale: Locale): String? =
        listOfNotNull(shop(receipt), money(receipt.total, receipt.currency, locale)).joinToString(" · ").ifEmpty { null }

    /** The day it's worth scanning again from: today plus eKasa's wait. */
    fun againFrom(today: LocalDate, window: NotRegisteredWindow): LocalDate = today.plusDays(window.days.toLong())
}
