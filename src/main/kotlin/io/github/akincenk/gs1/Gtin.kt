package io.github.akincenk.gs1

/** Helpers for trade item numbers, the values of (01) and (02). */
object Gtin {
    /** Mod-10 check digit for [body], the digits without the check digit. The same rule covers GTIN, SSCC and GLN. */
    fun checkDigit(body: String): Int {
        require(body.isNotEmpty() && isDigits(body)) { "check digit needs digits only" }
        return Linters.computeCheckDigit(body)
    }

    /**
     * Pads a GTIN-8, GTIN-12, GTIN-13 or GTIN-14 to the 14 digits that (01) and (02) hold. Null when [gtin] has another
     * length or a character that is not a digit, when its check digit is wrong, and for numbers that look
     * like a GTIN but are not one: restricted circulation numbers, coupons and refund receipts.
     */
    fun normalize(gtin: String): String? {
        if (gtin.length !in setOf(8, 12, 13, 14) || !isDigits(gtin)) return null
        return gtin.padStart(14, '0').takeIf { Linters.checkDigit(it) == null && notATradeItem(it) == null }
    }

    /**
     * First digit of the 14-digit form: 0 for a GTIN-8, GTIN-12 or GTIN-13, 1 to 8 for a grouping of that item,
     * 9 for a variable measure item. Null when [normalize] refuses [gtin].
     */
    fun indicator(gtin: String): Int? = normalize(gtin)?.first()?.digitToInt()

    /** True for indicator digit 9: the item varies in weight or size, and a measure such as (3103) gives the amount. */
    fun isVariableMeasure(gtin: String): Boolean = indicator(gtin) == 9

    internal fun isDigits(s: String) = s.all { it in '0'..'9' }

    /**
     * Why the 14 digits [gtin] cannot be a GTIN, or null. Number ranges: General Specifications 26.0, tables 1-4
     * and 1-5. Section 1.2.2.2.1 forbids restricted circulation numbers after any AI.
     */
    internal fun notATradeItem(gtin: String): String? {
        val number = gtin.drop(1)
        // Five zeros mark a padded GTIN-8, which has its own prefixes.
        val short = number.drop(5).takeIf { number.startsWith("00000") }
        val restricted = if (short != null) short[0] in "02" else number[0] == '2' || number.take(2) in setOf("02", "04")
        return when {
            restricted -> "is a restricted circulation number, whose meaning the store or country sets, not a GTIN"
            short != null -> null
            number.startsWith("980") -> "is a refund receipt, not a GTIN"
            number.startsWith("99") || number.take(3) in setOf("981", "982", "983") -> "is a coupon, not a GTIN"
            else -> null
        }
    }
}
