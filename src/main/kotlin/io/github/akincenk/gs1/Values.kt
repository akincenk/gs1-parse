package io.github.akincenk.gs1

import java.math.BigDecimal
import java.math.BigInteger
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.util.Currency

/** Typed value of one element. Anything without a more specific type is [Text]. */
sealed interface Gs1Value {
    /** In the address and name AIs that allow percent encoding (4300, 7253, ...), [text] is the decoded text. */
    data class Text(val text: String) : Gs1Value

    /** A date. When the scan had day 00 ("month only"), [date] is the last day of that month and [dayOmitted] is true. */
    data class Date(val date: LocalDate, val dayOmitted: Boolean = false) : Gs1Value

    /** Minutes and seconds that the scan leaves out, as (8008) allows, are 0. */
    data class DateTime(val dateTime: LocalDateTime) : Gs1Value

    /** A harvest period from AI (7007), both days included. A single harvest date is a [Date]. */
    data class DateRange(val start: LocalDate, val end: LocalDate) : Gs1Value

    /** A count from AI (30) or (37). */
    data class Count(val count: Long) : Gs1Value

    /** A measure, price or percentage with the implied decimal point applied. [unit] comes from the AI title, e.g. "kg" or "°C". */
    data class Decimal(val value: BigDecimal, val unit: String?) : Gs1Value

    /** An amount with an ISO 4217 currency, from AIs 391n and 393n. [currency] is null if the JDK does not know the code. */
    data class Money(val amount: BigDecimal, val currencyCode: String, val currency: Currency?) : Gs1Value

    /** A postal code with its ISO 3166 numeric country code, from AI (421). */
    data class PostalCode(val countryCode: String, val postalCode: String) : Gs1Value

    /** Piece [piece] of [total] of the trade item [gtin], from AIs (8006) and (8026). */
    data class PieceOfTotal(val gtin: String, val piece: Int, val total: Int) : Gs1Value

    /** A WGS84 position in decimal degrees with 7 decimals, from AI (4309). South and west are negative. */
    data class GeoPoint(val latitude: BigDecimal, val longitude: BigDecimal) : Gs1Value
}

internal object Values {

    /** The brackets of a title such as "VOLUME (gal (US)), log", which may hold one inner pair. */
    private val UNIT = Regex("""\(((?:[^()]|\([^()]*\))+)\)""")

    /**
     * Converts a valid raw value. [today] fixes the century of two-digit years.
     * A date that does not exist in the resolved century (29 February 2100), a date range that does not
     * end after its start and percent-encoded text that is not UTF-8 are reported through [onError] and returned as [Gs1Value.Text].
     */
    fun convert(def: AiDefinition, raw: String, today: LocalDate, onError: (String) -> Unit): Gs1Value {
        val ai = def.ai
        val comps = def.components
        val firstLinters = comps.first().linters

        if (ai == "30" || ai == "37") return Gs1Value.Count(raw.toLong())

        if (ai.length == 4 && ai[0] == '3') {
            val scale = ai[3] - '0'
            if ("iso4217" in firstLinters) {
                val code = raw.substring(0, 3)
                val currency = Currency.getAvailableCurrencies().firstOrNull { it.numericCode > 0 && it.numericCodeAsString == code }
                return Gs1Value.Money(BigDecimal(BigInteger(raw.substring(3)), scale), code, currency)
            }
            val unit = UNIT.find(def.title)?.groupValues?.get(1)
            return Gs1Value.Decimal(BigDecimal(BigInteger(raw), scale), unit)
        }

        val isDate = "yymmd0" in firstLinters || "yymmdd" in firstLinters
        // Covers single dates and AIs whose optional parts were left out, e.g. (7011) with no time.
        if (isDate && raw.length == 6) {
            return date(raw, today, onError) ?: Gs1Value.Text(raw)
        }
        val secondLinters = comps.getOrNull(1)?.linters.orEmpty()
        if (isDate && ("hhmi" in secondLinters || "hh" in secondLinters)) {
            val d = date(raw.substring(0, 6), today, onError) ?: return Gs1Value.Text(raw)
            val (hour, minute, second) = raw.substring(6).padEnd(6, '0').chunked(2).map { it.toInt() }
            return Gs1Value.DateTime(d.date.atTime(LocalTime.of(hour, minute, second)))
        }
        if (isDate && "yymmdd" in secondLinters) {
            val start = date(raw.substring(0, 6), today, onError)?.date ?: return Gs1Value.Text(raw)
            val end = date(raw.substring(6), today, onError)?.date ?: return Gs1Value.Text(raw)
            // General Specifications 3.8.8: the end date is greater than the start date, and left out for one day.
            if (end <= start) onError("end date $end must be after the start date $start")
            return Gs1Value.DateRange(start, end)
        }
        if ("hyphen" in secondLinters) {
            val hundredths = BigDecimal(BigInteger(raw.removeSuffix("-")), 2)
            // The titles end in the unit: "MAX TEMP C."
            val unit = "°" + def.title.removeSuffix(".").takeLast(1)
            return Gs1Value.Decimal(if (raw.endsWith('-')) hundredths.negate() else hundredths, unit)
        }
        if ("iso3166" in firstLinters && comps.size == 2 && comps[1].charSet == CharSet.X) {
            return Gs1Value.PostalCode(raw.substring(0, 3), raw.substring(3))
        }
        if ("pieceoftotal" in secondLinters) {
            return Gs1Value.PieceOfTotal(raw.substring(0, 14), raw.substring(14, 16).toInt(), raw.substring(16).toInt())
        }
        if ("latitude" in firstLinters && "longitude" in secondLinters) {
            return Gs1Value.GeoPoint(
                latitude = BigDecimal(BigInteger(raw.substring(0, 10)), 7) - DEG_90,
                longitude = (BigDecimal(BigInteger(raw.substring(10)), 7) + DEG_180).remainder(DEG_360) - DEG_180,
            )
        }
        if ("pcenc" in firstLinters) return Gs1Value.Text(percentDecode(raw, onError))
        return Gs1Value.Text(raw)
    }

    // General Specifications 7.14: latitude = X - 90, longitude = ((Y + 180) mod 360) - 180.
    private val DEG_90 = BigDecimal(90)
    private val DEG_180 = BigDecimal(180)
    private val DEG_360 = BigDecimal(360)

    /**
     * Decodes %hh as UTF-8 and `+` as a space (General Specifications 2.6.15). [URLDecoder] does the same
     * but replaces invalid UTF-8 silently, so it only turns the text into bytes here.
     */
    private fun percentDecode(raw: String, onError: (String) -> Unit): String {
        val bytes = URLDecoder.decode(raw, Charsets.ISO_8859_1).toByteArray(Charsets.ISO_8859_1)
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            onError("percent-encoded text is not valid UTF-8")
            raw
        }
    }

    private fun date(yymmdd: String, today: LocalDate, onError: (String) -> Unit): Gs1Value.Date? {
        val year = resolveYear(yymmdd.substring(0, 2).toInt(), today)
        val month = yymmdd.substring(2, 4).toInt()
        val day = yymmdd.substring(4, 6).toInt()
        return try {
            if (day == 0) Gs1Value.Date(YearMonth.of(year, month).atEndOfMonth(), dayOmitted = true)
            else Gs1Value.Date(LocalDate.of(year, month, day))
        } catch (e: DateTimeException) {
            onError("date $yymmdd does not exist in $year")
            null
        }
    }

    /**
     * GS1 General Specifications, "Determination of century in dates": a two-digit year is
     * placed in the century that keeps it within 49 years before or 50 years after [today].
     */
    fun resolveYear(yy: Int, today: LocalDate): Int {
        val current = today.year % 100
        val century = today.year - current
        return when (yy - current) {
            in 51..99 -> century - 100 + yy
            in -99..-50 -> century + 100 + yy
            else -> century + yy
        }
    }
}
