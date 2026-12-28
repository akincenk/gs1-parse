package io.github.akincenk.gs1

import java.util.Currency
import java.util.Locale

/**
 * Content checks named in the dictionary ("linters"). Each returns null when the
 * component passes, or a short message. Linters not listed in [checks] are reported
 * back to the caller as not checked instead of being silently treated as passed.
 */
internal object Linters {

    private val iso4217Numeric: Set<String> by lazy {
        // XFU and XFO have no ISO numeric code; the JDK reports them as 000.
        Currency.getAvailableCurrencies().filter { it.numericCode > 0 }.map { it.numericCodeAsString }.toSet()
    }

    private val iso3166Alpha2: Set<String> by lazy { Locale.getISOCountries().toSet() }

    /**
     * ISO 3166-1 numeric country codes (249), as accepted by the GS1 Syntax Engine's iso3166 linter
     * (gs1/gs1-syntax-engine src/c-lib/syntax/lint_iso3166.c at commit 3d1ed1d). The JDK has no
     * numeric country codes, so the list is kept here.
     */
    internal val iso3166Numeric: Set<String> = (
        "004 008 010 012 016 020 024 028 031 032 036 040 044 048 050 051 052 056 060 064 068 070 072 074 " +
        "076 084 086 090 092 096 100 104 108 112 116 120 124 132 136 140 144 148 152 156 158 162 166 170 " +
        "174 175 178 180 184 188 191 192 196 203 204 208 212 214 218 222 226 231 232 233 234 238 239 242 " +
        "246 248 250 254 258 260 262 266 268 270 275 276 288 292 296 300 304 308 312 316 320 324 328 332 " +
        "334 336 340 344 348 352 356 360 364 368 372 376 380 384 388 392 398 400 404 408 410 414 417 418 " +
        "422 426 428 430 434 438 440 442 446 450 454 458 462 466 470 474 478 480 484 492 496 498 499 500 " +
        "504 508 512 516 520 524 528 531 533 534 535 540 548 554 558 562 566 570 574 578 580 581 583 584 " +
        "585 586 591 598 600 604 608 612 616 620 624 626 630 634 638 642 643 646 652 654 659 660 662 663 " +
        "666 670 674 678 682 686 688 690 694 702 703 704 705 706 710 716 724 728 729 732 740 744 748 752 " +
        "756 760 762 764 768 772 776 780 784 788 792 795 796 798 800 804 807 818 826 831 832 833 834 840 " +
        "850 854 858 860 862 876 882 887 894"
        ).split(' ').toSet()

    /**
     * Package type codes for AI (7041), as accepted by the GS1 Syntax Engine's packagetype linter
     * (lint_packagetype.c at commit 3d1ed1d): UN/ECE Recommendation 21 extended with GS1 codes.
     */
    private val packageTypes: Set<String> = (
        "1A 1B 1D 1F 1G 1W 200 201 202 203 204 205 206 210 211 212 2C 3A 3H 43 44 4A 4B 4C 4D 4F 4G 4H " +
        "5H 5L 5M 6H 6P 7A 7B 8 8A 8B 8C 9 AA AB AC AD AF AG AH AI AJ AL AM AP APE AT AV B4 BB BC BD BE " +
        "BF BG BGE BH BI BJ BK BL BM BME BN BO BP BQ BR BRI BS BT BU BV BW BX BY BZ CA CB CBL CC CCE CD " +
        "CE CF CG CH CI CJ CK CL CM CN CO CP CQ CR CS CT CU CV CW CX CY CZ DA DB DC DG DH DI DJ DK DL DM " +
        "DN DP DPE DR DS DT DU DV DW DX DY E1 E2 E3 EC ED EE EF EG EH EI EN FB FC FD FE FI FL FO FOB FP " +
        "FPE FR FT FW FX GB GI GL GR GU GY GZ HA HB HC HG HN HR IA IB IC ID IE IF IG IH IK IL IN IZ JB " +
        "JC JG JR JT JY KG KI LAB LE LG LT LU LV LZ MA MB MC ME MPE MR MS MT MW MX NA NE NF NG NS NT NU " +
        "NV OA OB OC OD OE OF OK OPE OT OU P2 PA PAE PB PC PD PE PF PG PH PI PJ PK PL PLP PN PO POP PP " +
        "PPE PR PT PU PUE PV PX PY PZ QA QB QC QD QF QG QH QJ QK QL QM QN QP QQ QR QS RB1 RB2 RB3 RCB RD " +
        "RG RJ RK RL RO RT RZ S1 SA SB SC SD SE SEC SH SI SK SL SM SO SP SS ST STL SU SV SW SX SY SZ T1 " +
        "TB TC TD TE TEV TG THE TI TK TL TN TO TR TRE TS TT TTE TU TV TW TWE TY TZ UC UN UUE VA VG VI VK " +
        "VL VN VO VP VQ VR VS VY WA WB WC WD WF WG WH WJ WK WL WM WN WP WQ WR WRP WS WT WU WV WW WX WY " +
        "WZ X11 X12 X15 X16 X17 X18 X19 X20 X3 XA XB XC XD XF XG XH XJ XK YA YB YC YD YF YG YH YJ YK YL " +
        "YM YN YP YQ YR YS YT YV YW YX YY YZ ZA ZB ZC ZD ZF ZG ZH ZJ ZK ZL ZM ZN ZP ZQ ZR ZS ZT ZU ZV ZW " +
        "ZX ZY ZZ"
        ).split(' ').toSet()

    /** Character set 82 in GS1 order; the index of a character is its weight in the check pair. */
    private const val CSET82 = "!\"%&'()*+,-./0123456789:;<=>?ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz"
    private const val CSET32 = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val primes: List<Int> =
        generateSequence(2) { it + 1 }.filter { n -> (2 until n).none { n % it == 0 } }.take(99).toList()

    val checks: Map<String, (String) -> String?> = mapOf(
        "csum" to ::checkDigit,
        "yymmd0" to { v -> date(v, allowZeroDay = true) },
        "yymmdd" to { v -> date(v, allowZeroDay = false) },
        "yyyymmdd" to ::fullDate,
        "hhmi" to ::hourMinute,
        "nonzero" to { v -> if (v.all { it == '0' }) "must not be zero" else null },
        "zero" to { v -> if (v != "0") "must be 0" else null },
        "yesno" to { v -> if (v != "0" && v != "1") "must be 0 or 1" else null },
        "iso4217" to { v -> if (v !in iso4217Numeric) "$v is not an ISO 4217 currency code" else null },
        "iso3166" to { v -> if (v !in iso3166Numeric) "$v is not an ISO 3166 numeric country code" else null },
        "iso3166999" to { v ->
            if (v != "999" && v !in iso3166Numeric) "$v is not an ISO 3166 numeric country code or 999" else null
        },
        "iso3166alpha2" to { v -> if (v !in iso3166Alpha2) "$v is not an ISO 3166 alpha-2 country code" else null },
        // Company prefix position checks need the GS1 prefix allocation table; not a format error.
        "gcppos1" to { _ -> null },
        "gcppos2" to { _ -> null },
        "hh" to { v -> twoDigits(v, "hour", 23) },
        "mi" to { v -> twoDigits(v, "minute", 59) },
        "ss" to { v -> twoDigits(v, "second", 59) },
        "hyphen" to { v -> if (v.isEmpty() || v.any { it != '-' }) "sign must be '-' (below zero) or left out" else null },
        "winding" to { v -> if (v !in setOf("0", "1", "9")) "winding direction must be 0, 1 or 9" else null },
        "iso5218" to { v -> if (v !in setOf("0", "1", "2", "9")) "sex code must be 0, 1, 2 or 9 (ISO/IEC 5218)" else null },
        "nozeroprefix" to { v ->
            when {
                v.startsWith('0') -> "must not start with 0"
                v.any { it !in '0'..'9' } -> "must be digits only"
                else -> null
            }
        },
        "hasnondigit" to { v -> if (v.all { it in '0'..'9' }) "must contain at least one character that is not a digit" else null },
        "importeridx" to { v ->
            if (v.length != 1 || !(v[0] in '0'..'9' || v[0] in 'A'..'Z' || v[0] in 'a'..'z' || v[0] == '-' || v[0] == '_')) {
                "importer index '$v' must be one letter, digit, '-' or '_'"
            } else {
                null
            }
        },
        "mediatype" to { v ->
            val n = v.takeIf { it.length == 2 && it.all { c -> c in '0'..'9' } }?.toInt()
            if (n == null || (n !in 1..10 && n !in 80..99)) "media type $v is not assigned (01-10 or 80-99)" else null
        },
        "packagetype" to { v -> if (v !in packageTypes) "$v is not a package type code (UN/ECE Recommendation 21 plus GS1 codes)" else null },
        "latitude" to { v -> coordinate(v, "latitude", 1_800_000_000L) },
        "longitude" to { v -> coordinate(v, "longitude", 3_600_000_000L) },
        "pcenc" to ::percentEncoding,
        "pieceoftotal" to ::pieceOfTotal,
        "posinseqslash" to ::positionInSequence,
        "csumalpha" to ::checkPair,
        "iban" to ::iban,
        "couponcode" to { v -> Coupon.check(v, Coupon::code) },
        "couponposoffer" to { v -> Coupon.check(v, Coupon::positiveOffer) },
    )

    /** GS1 mod-10 check: weights 3,1,3,... from the digit left of the check digit. */
    fun checkDigit(digits: String): String? {
        val expected = computeCheckDigit(digits.dropLast(1))
        val actual = digits.last() - '0'
        return if (expected == actual) null else "check digit is $actual, expected $expected"
    }

    fun computeCheckDigit(body: String): Int {
        var sum = 0
        body.reversed().forEachIndexed { i, c -> sum += (c - '0') * (if (i % 2 == 0) 3 else 1) }
        return (10 - sum % 10) % 10
    }

    private fun date(v: String, allowZeroDay: Boolean): String? {
        val yy = v.substring(0, 2).toInt()
        val mm = v.substring(2, 4).toInt()
        val dd = v.substring(4, 6).toInt()
        if (mm !in 1..12) return "month $mm is not 01-12"
        if (dd == 0) return if (allowZeroDay) null else "day 00 is not allowed here"
        // Century is unknown at this point; like the GS1 reference linter, every year divisible by 4 is a leap year.
        val days = daysInMonth(mm, leap = yy % 4 == 0)
        return if (dd > days) "day $dd is past the end of month $mm" else null
    }

    private fun fullDate(v: String): String? {
        val year = v.substring(0, 4).toInt()
        val mm = v.substring(4, 6).toInt()
        val dd = v.substring(6, 8).toInt()
        if (mm !in 1..12) return "month $mm is not 01-12"
        val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        return if (dd !in 1..daysInMonth(mm, leap)) "day $dd is not valid in month $mm" else null
    }

    private fun hourMinute(v: String): String? {
        val hh = v.substring(0, 2).toInt()
        val mi = v.substring(2, 4).toInt()
        return when {
            hh > 23 -> "hour $hh is not 00-23"
            mi > 59 -> "minute $mi is not 00-59"
            else -> null
        }
    }

    private fun twoDigits(v: String, name: String, max: Int): String? = when {
        v.length != 2 || v.any { it !in '0'..'9' } -> "$name must be two digits"
        v.toInt() > max -> "$name ${v.toInt()} is not 00-$max"
        else -> null
    }

    /** GS1 GEO values are offset so they never go below zero: latitude + 90, longitude + 180, times 10^7. */
    private fun coordinate(v: String, name: String, max: Long): String? = when {
        v.length != 10 || v.any { it !in '0'..'9' } -> "$name must be 10 digits"
        v.toLong() > max -> "$name $v is above $max"
        else -> null
    }

    private fun percentEncoding(v: String): String? {
        val i = v.indices.firstOrNull { v[it] == '%' && !isHexPair(v, it + 1) } ?: return null
        return "'%' at character ${i + 1} must be followed by two hex digits, such as %20 for a space"
    }

    private fun isHexPair(v: String, from: Int) =
        from + 2 <= v.length && v.substring(from, from + 2).all { it in '0'..'9' || it in 'A'..'F' || it in 'a'..'f' }

    private fun pieceOfTotal(v: String): String? {
        if (v.any { it !in '0'..'9' }) return "must be digits only"
        if (v.isEmpty() || v.length % 2 != 0) return "must be piece and total with the same number of digits"
        val piece = v.substring(0, v.length / 2)
        val total = v.substring(v.length / 2)
        return when {
            piece.all { it == '0' } -> "piece number must not be 0"
            total.all { it == '0' } -> "total number of pieces must not be 0"
            piece > total -> "piece $piece is more than the total $total"
            else -> null
        }
    }

    private fun positionInSequence(v: String): String? {
        val (pos, end) = Regex("([0-9]+)/([0-9]+)").matchEntire(v)?.destructured
            ?: return "must be position/total, such as 1/2"
        return when {
            pos.startsWith('0') || end.startsWith('0') -> "numbers must not start with 0"
            pos.length > end.length || (pos.length == end.length && pos > end) -> "position $pos is after the last one, $end"
            else -> null
        }
    }

    /** GS1 alphanumeric check pair (GMN, MUDI): weighted sum with prime weights, mod 1021, two characters from set 32. */
    fun checkPair(v: String): String? {
        if (v.length < 2) return "too short for a check pair"
        if (v.length > primes.size + 2) return "too long for a check pair, at most ${primes.size + 2} characters"
        var sum = 0
        for ((i, c) in v.dropLast(2).withIndex()) {
            val weight = CSET82.indexOf(c)
            if (weight < 0) return "character '$c' is not allowed before a check pair"
            sum += weight * primes[v.length - 3 - i]
        }
        sum %= 1021
        val expected = "${CSET32[sum shr 5]}${CSET32[sum and 31]}"
        val actual = v.takeLast(2)
        return if (actual == expected) null else "check pair is $actual, expected $expected"
    }

    /** ISO 13616 IBAN: country, length 11-34, then mod 97 over the rearranged characters. */
    private fun iban(v: String): String? {
        if (v.length < 4) return "is too short for an IBAN"
        if (v.substring(0, 2) !in iso3166Alpha2) return "IBAN country ${v.substring(0, 2)} is not an ISO 3166 alpha-2 code"
        if (v.length > 34) return "IBAN is ${v.length} characters, at most 34 allowed"
        if (v.length <= 10) return "IBAN is ${v.length} characters, too short"
        var rest = 0
        for (c in v.substring(4) + v.substring(0, 4)) {
            val n = when (c) {
                in '0'..'9' -> c - '0'
                in 'A'..'Z' -> c - 'A' + 10
                else -> return "character '$c' is not allowed in an IBAN (0-9 and A-Z only)"
            }
            rest = ((if (n < 10) rest * 10 else rest * 100) + n) % 97
        }
        return if (rest == 1) null else "IBAN check digits ${v.substring(2, 4)} do not match the rest of the IBAN"
    }

    private fun daysInMonth(mm: Int, leap: Boolean) = when (mm) {
        2 -> if (leap) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
}

/**
 * North American coupon data in (8110) and positive offer files in (8112), field by field as the
 * GS1 Syntax Engine's couponcode and couponposoffer linters read them. Field lengths are given
 * by a length digit (VLI) in front of the field.
 */
internal object Coupon {
    private class Bad(message: String) : Exception(message, null, false, false)

    class Fields(private val s: String) {
        private var p = 0
        fun more() = p < s.length

        /** Skips the optional field marker [c] if it comes next. */
        fun marker(c: Char) = (more() && s[p] == c).also { if (it) p++ }

        /** One digit that must be one of [allowed]. */
        fun code(name: String, allowed: String): Char {
            if (!more()) throw Bad("$name is missing")
            val c = s[p++]
            if (c !in allowed) throw Bad("$name $c is not one of ${allowed.toList().joinToString(", ")}")
            return c
        }

        fun take(name: String, n: Int): String {
            if (s.length - p < n) throw Bad("$name is cut short, needs $n digits")
            return s.substring(p, p + n).also { p += n }
        }

        /** A length digit, then that many digits plus [add]. */
        fun vli(name: String, allowed: String, add: Int): String = take(name, code("$name length", allowed) - '0' + add)

        /** Optional company prefix: length digit 0-6 means 6-12 digits, 9 means no prefix. */
        fun optionalPrefix(name: String) {
            val c = code("$name length", "01234569")
            if (c != '9') take(name, c - '0' + 6)
        }

        fun date(name: String): String {
            val d = take(name, 6)
            Linters.checks.getValue("yymmdd")(d)?.let { throw Bad("$name $d: $it") }
            return d
        }

        fun rest() = s.substring(p)
    }

    fun check(v: String, read: (Fields) -> Unit): String? {
        if (v.any { it !in '0'..'9' }) return "must be digits only"
        val f = Fields(v)
        return try {
            read(f)
            if (f.more()) "unexpected data after the last field: ${f.rest()}" else null
        } catch (e: Bad) {
            "coupon ${e.message}"
        }
    }

    private const val PURCHASE_CODES = "012349"

    fun code(f: Fields) {
        f.vli("company prefix", "0123456", 6)
        f.take("offer code", 6)
        f.vli("save value", "12345", 0)
        f.vli("1st purchase requirement", "12345", 0)
        f.code("1st purchase requirement code", PURCHASE_CODES)
        f.take("1st purchase family code", 3)
        if (f.marker('1')) {
            f.code("additional purchase rules code", "0123")
            f.vli("2nd purchase requirement", "12345", 0)
            f.code("2nd purchase requirement code", PURCHASE_CODES)
            f.take("2nd purchase family code", 3)
            f.optionalPrefix("2nd purchase company prefix")
        }
        if (f.marker('2')) {
            f.vli("3rd purchase requirement", "12345", 0)
            f.code("3rd purchase requirement code", PURCHASE_CODES)
            f.take("3rd purchase family code", 3)
            f.optionalPrefix("3rd purchase company prefix")
        }
        val expiry = if (f.marker('3')) f.date("expiration date") else null
        if (f.marker('4')) {
            val start = f.date("start date")
            if (expiry != null && start > expiry) throw Bad("start date $start is after the expiration date $expiry")
        }
        if (f.marker('5')) f.vli("serial number", "0123456789", 6)
        if (f.marker('6')) f.vli("retailer company prefix or GLN", "1234567", 6)
        if (f.marker('9')) {
            f.code("save value code", "01256")
            f.code("save value applies to item", "012")
            f.code("store coupon flag", "0123456789")
            f.code("don't multiply flag", "01")
        }
    }

    fun positiveOffer(f: Fields) {
        f.code("format code", "01")
        f.vli("funder ID", "0123456", 6)
        f.take("offer code", 6)
        f.vli("serial number", "0123456789", 6)
    }
}
