package io.github.akincenk.gs1

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserTest {
    private val gs = Gs1.GS
    private val opts = ParseOptions(today = LocalDate.of(2026, 11, 21))
    private fun parse(s: String) = Gs1.parse(s, opts)

    @Test
    fun `GS1-128 scan with symbology identifier and separator`() {
        val r = parse("]C10109506000134352" + "17261231" + "10AB-12" + gs + "21S0042")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals(listOf("01", "17", "10", "21"), r.elements.map { it.ai })
        assertEquals(Gs1Value.Text("09506000134352"), r["01"]?.value)
        assertEquals(Gs1Value.Date(LocalDate.of(2026, 12, 31)), r["17"]?.value)
        assertEquals("AB-12", r["10"]?.raw)
        assertEquals("S0042", r["21"]?.raw)
        assertTrue(r.warnings.isEmpty())
    }

    @Test
    fun `bracketed form gives the same elements`() {
        val raw = parse("0109506000134352" + "17261231" + "10AB-12" + gs + "21S0042")
        val bracketed = parse("(01)09506000134352(17)261231(10)AB-12(21)S0042")
        assertEquals(raw.elements, bracketed.elements)
    }

    @Test
    fun `escaped bracket in bracketed form is data`() {
        val r = parse("(01)09506000134352(10)A\\(1)")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals("A(1)", r["10"]?.raw)
    }

    @Test
    fun `wrong check digit is an error and leaves the value empty`() {
        val r = parse("0109506000134353")
        assertFalse(r.isValid)
        assertEquals("(01) check digit is 3, expected 2", r.errors.single().message)
        assertNull(r["01"]?.value)
    }

    @Test
    fun `positions count the symbology identifier`() {
        val r = parse("]C10109506000134353")
        assertEquals(5, r.errors.single().position)
        assertEquals(2, parse("0109506000134353").errors.single().position)
    }

    @Test
    fun `SSCC on a pallet label`() {
        val r = parse("]C100106141411234567897")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals("SSCC", r["00"]?.title)
    }

    @Test
    fun `weight with implied decimal point`() {
        val r = parse("0109506000134352" + "3103001250")
        assertEquals(Gs1Value.Decimal(BigDecimal("1.250"), "kg"), r["3103"]?.value)
    }

    @Test
    fun `amount with currency`() {
        val r = parse("(8020)INV7(415)5412345000013(3912)124" + "1999")
        assertTrue(r.isValid, r.errors.toString())
        val money = r["3912"]?.value as Gs1Value.Money
        assertEquals(BigDecimal("19.99"), money.amount)
        assertEquals("124", money.currencyCode)
        assertEquals("CAD", money.currency?.currencyCode)
    }

    @Test
    fun `unknown currency code fails the iso4217 check`() {
        val r = parse("(3912)0001999")
        assertEquals("(3912) 000 is not an ISO 4217 currency code", r.errors.single().message)
    }

    @Test
    fun `day 00 means end of month`() {
        val r = parse("0109506000134352" + "17280200")
        assertEquals(Gs1Value.Date(LocalDate.of(2028, 2, 29), dayOmitted = true), r["17"]?.value)
    }

    @Test
    fun `day 00 is not allowed for yymmdd AIs`() {
        val r = parse("(01)09506000134352(7003)2612000930")
        assertEquals("(7003) day 00 is not allowed here", r.errors.single().message)
    }

    @Test
    fun `date and time`() {
        val r = parse("(01)09506000134352(7003)2612311830")
        assertEquals(Gs1Value.DateTime(LocalDateTime.of(2026, 12, 31, 18, 30)), r["7003"]?.value)
    }

    @Test
    fun `impossible dates are errors`() {
        assertEquals("(17) month 13 is not 01-12", parse("0109506000134352" + "17261301").errors.single().message)
        assertEquals("(17) day 30 is past the end of month 2", parse("0109506000134352" + "17270230").errors.single().message)
        assertTrue(parse("0109506000134352" + "17280229").isValid)
    }

    @Test
    fun `century follows the GS1 sliding window`() {
        val today = LocalDate.of(2026, 11, 21)
        assertEquals(2076, Values.resolveYear(76, today))
        assertEquals(1977, Values.resolveYear(77, today))
        assertEquals(2000, Values.resolveYear(0, today))
        assertEquals(2101, Values.resolveYear(1, LocalDate.of(2099, 6, 1)))
        assertEquals(1999, Values.resolveYear(99, LocalDate.of(2001, 6, 1)))
    }

    @Test
    fun `counts are numbers`() {
        val r = parse("(00)106141411234567897(02)00614141999996(37)48")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals(Gs1Value.Count(48), r["37"]?.value)
    }

    @Test
    fun `missing separator after a fixed length AI outside the predefined table is a warning`() {
        val r = parse("0109506000134352" + "422124" + "10LOT1")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals("(422) should be followed by a separator (FNC1)", r.warnings.single().message)
        assertEquals(emptyList(), r["422"]?.notChecked)
        assertEquals("LOT1", r["10"]?.raw)
    }

    @Test
    fun `ISO 3166 numeric country codes`() {
        assertTrue(parse("(01)09506000134352(422)124").isValid) // Canada
        assertTrue(parse("(01)09506000134352(423)124840276").isValid) // Canada, USA, Germany
        val bad = parse("(01)09506000134352(422)999")
        assertEquals("(422) 999 is not an ISO 3166 numeric country code", bad.errors.single().message)
        val second = parse("(01)09506000134352(423)124000")
        assertEquals("(423) 000 is not an ISO 3166 numeric country code", second.errors.single().message)
        assertTrue(parse("(01)09506000134352(7030)999ABC").isValid) // 999 allowed for processors
        assertTrue(parse("(01)09506000134352(7030)826ABC").isValid)
        assertEquals(
            "(7030) 998 is not an ISO 3166 numeric country code or 999",
            parse("(01)09506000134352(7030)998ABC").errors.single().message,
        )
    }

    @Test
    fun `numeric country list has one code per JDK alpha-2 country`() {
        // A different count means ISO 3166 changed and the bundled list needs an update.
        assertEquals(java.util.Locale.getISOCountries().size, Linters.iso3166Numeric.size)
        assertTrue(Linters.iso3166Numeric.all { it.length == 3 && it.all(Char::isDigit) })
    }

    @Test
    fun `missing separator after variable length data swallows the next AI`() {
        // Without a separator, "17261231" becomes part of the batch number. The data is still a valid
        // batch and is kept as scanned, but the tail reads as a date, so the parser warns.
        val r = parse("0109506000134352" + "10AB12" + "17261231")
        assertEquals("AB1217261231", r["10"]?.raw)
        assertNull(r["17"])
        assertEquals("(10) may contain (17) 261231; was a separator lost?", r.warnings.single().message)
    }

    @Test
    fun `too long variable data is an error`() {
        val r = parse("10" + "A".repeat(21))
        assertEquals("(10) is 21 characters, at most 20 allowed", r.errors.single().message)
    }

    @Test
    fun `character outside set 82 is an error`() {
        val r = parse("10AB#1")
        assertEquals("(10) character '#' is not allowed (GS1 character set 82)", r.errors.single().message)
    }

    @Test
    fun `truncated fixed data is an error`() {
        val r = parse("01095060001343")
        assertEquals("(01) needs 14 characters, got 12", r.errors.single().message)
    }

    @Test
    fun `separator inside fixed data is an error`() {
        val r = parse("0109506000$gs" + "134352")
        assertEquals("(01) needs 14 characters, got 8", r.errors.single().message)
    }

    @Test
    fun `unknown AI stops parsing`() {
        val r = parse("0109506000134352" + "23123")
        assertEquals("no known AI at \"2312\"", r.errors.single().message)
        assertEquals(16, r.errors.single().position)
        assertEquals(1, r.elements.size)
    }

    @Test
    fun `same AI twice with different values`() {
        val r = parse("(01)09506000134352(10)A(10)B")
        assertEquals("(10) appears more than once with different values", r.errors.single().message)
        assertTrue(parse("(01)09506000134352(10)A(10)A").isValid)
    }

    @Test
    fun `non GS1 symbology identifier`() {
        val r = parse("]C0ABC")
        assertEquals("symbology identifier ]C0 does not mark GS1 data", r.errors.single().message)
    }

    @Test
    fun `scanner that sends another separator character`() {
        val r = Gs1.parse("010950600013435210AB12|17261231", opts.copy(separator = "|"))
        assertTrue(r.isValid, r.errors.toString())
        assertEquals("AB12", r["10"]?.raw)
    }

    @Test
    fun `text marker as separator, positions refer to the input`() {
        val r = Gs1.parse("]C1010950600013435210AB12{GS}17261299", opts.copy(separator = "{GS}"))
        assertEquals("AB12", r["10"]?.raw)
        val e = r.errors.single()
        assertEquals("17", e.ai)
        // "]C1" + 16 + "10AB12" + "{GS}" + "17" puts the date at input index 31 (28 without the mapping)
        assertEquals(31, e.position, e.message)
    }

    @Test
    fun `positions count the backslash of an escaped bracket`() {
        fun position(input: String) = parse(input).errors.single().position
        assertEquals(26, position("""(01)09506000134352(10)A\(B^C"""))
        assertEquals(31, position("""]C1(01)09506000134352(10)\(A\(B^"""))
        // The length error points just past the 20 characters that fit.
        assertEquals(43, position("""(01)09506000134352(10)\(2345678901234567890X"""))
        assertEquals(24, position("(01)09506000134352(10)AB^"))
    }

    @Test
    fun `unit with a bracket inside`() {
        for ((ai, unit) in mapOf("3600" to "qt (US)", "3620" to "qt (US)", "3630" to "gal (US)", "3103" to "kg")) {
            val r = Gs1.parse("($ai)001234", opts.copy(checkAssociations = false))
            assertEquals(unit, (r[ai]?.value as Gs1Value.Decimal).unit)
        }
    }

    @Test
    fun `substitute separator character gets a hint`() {
        for (c in listOf('^', '~', '|', '{')) {
            val r = parse("010950600013435210AB12${c}17261231")
            val msg = r.errors.single().message
            assertTrue("if the scanner sends '$c' for FNC1, set it as the separator" in msg, msg)
        }
        val other = parse("010950600013435210AB12\u00A717261231").errors.single().message
        assertTrue("separator" !in other, other)
    }

    @Test
    fun `empty separator is refused`() {
        assertFailsWith<IllegalArgumentException> { Gs1.parse("0109506000134352", opts.copy(separator = "")) }
    }

    @Test
    fun `optional component may be left out`() {
        assertTrue(parse("(253)5412345000013").isValid)
        assertTrue(parse("(253)5412345000013ABC").isValid)
    }

    @Test
    fun `empty input`() {
        assertEquals("no data", parse("").errors.single().message)
        assertEquals("no data", parse("]d2").errors.single().message)
    }

    @Test
    fun `lost separator after a batch is a warning, the data stays as scanned`() {
        val r = parse("]C10109506000134352" + "10AB12" + "15270115")
        assertTrue(r.isValid, r.errors.toString())
        assertEquals("AB1215270115", r["10"]?.raw)
        val w = r.warnings.single()
        assertEquals("(10) may contain (15) 270115; was a separator lost?", w.message)
        assertEquals("10", w.ai)
        assertEquals(25, w.position)
    }

    @Test
    fun `lost separator before several fixed-length elements lists all of them`() {
        val r = parse("]d201095060001340172" + "1SN000183" + "17280531" + "15280430")
        assertEquals(
            "(21) may contain (17) 280531 (15) 280430; was a separator lost?",
            r.warnings.single().message,
        )
    }

    @Test
    fun `no swallowed-AI warning for ordinary values`() {
        // Too short to hold an AI plus data.
        assertTrue(parse("0109506000134352" + "101234").warnings.isEmpty())
        // Tail would be (15) with month 99, which is not a date.
        assertTrue(parse("0109506000134352" + "10AB1215279915").warnings.isEmpty())
        // Tail starts with a variable-length AI (21); too ambiguous to report.
        assertTrue(parse("0109506000134352" + "10AB21XYZ").warnings.isEmpty())
        // Tails that start with an AI without a date or check digit test, here (20) and (3103).
        assertTrue(parse("0109506000134352" + "10AB2057").warnings.isEmpty())
        assertTrue(parse("0109506000134352" + "10AB3103001250").warnings.isEmpty())
        // Separator present: nothing swallowed.
        assertTrue(parse("0109506000134352" + "10AB12" + gs + "15270115").warnings.isEmpty())
        // Bracketed form has explicit boundaries.
        assertTrue(parse("(01)09506000134352(10)AB1215270115").warnings.isEmpty())
    }

    @Test
    fun `required pairing is an error when missing`() {
        val r = parse("(02)10614141000453(15)270115")
        assertEquals("(02) needs (37) in the same data", r.errors.single().message)
        assertEquals("02", r.errors.single().ai)
        assertTrue(parse("(00)106141410000000019(02)10614141000453(37)24").isValid)
    }

    @Test
    fun `required pairing with alternatives and combined groups`() {
        // (37) req=00+02,00+8026: (02) alone is not enough, it needs (00) as well.
        val r = parse("(02)10614141000453(37)24")
        assertEquals("(37) needs one of (00)+(02), (00)+(8026) in the same data", r.errors.single().message)
        // (250) req=01+21,03+21,8006+21
        assertEquals(
            "(250) needs one of (01)+(21), (03)+(21), (8006)+(21) in the same data",
            parse("(01)09506000134352(250)ABC").errors.single().message,
        )
        assertTrue(parse("(01)09506000134352(21)X1(250)ABC").isValid)
    }

    @Test
    fun `wildcard patterns match any digit`() {
        // (3922) price: req=01+30,01+31nn,01+32nn,01+35nn,01+36nn.
        val price = "(01)09506000134352(3922)1999"
        assertEquals(
            "(3922) needs one of (01)+(30), (01)+(31nn), (01)+(32nn), (01)+(35nn), (01)+(36nn) in the same data",
            parse(price).errors.single().message,
        )
        assertTrue(parse("$price(3103)001250").isValid)
        assertTrue(parse("$price(3650)001250").isValid)
    }

    @Test
    fun `invalid pairing is reported once per pair`() {
        // (01) ex=255,37 and (02) ex=01,03.
        val r = parse("(01)09506000134352(02)10614141000453(37)24(00)106141410000000019")
        assertEquals(
            listOf("(01) must not appear together with (37)", "(02) must not appear together with (01)"),
            r.errors.map { it.message },
        )
    }

    @Test
    fun `an AI does not exclude itself through its own pattern`() {
        // (3940) req=255 ex=394n,8111: the same AI twice is fine, another (394n) is not.
        assertTrue(parse("(255)5412345000150(3940)1234(3940)1234").isValid)
        assertEquals(
            "(3940) must not appear together with (3941)",
            parse("(255)5412345000150(3940)1234(3941)1234").errors.single().message,
        )
    }

    @Test
    fun `pairings can be turned off`() {
        val noPairs = opts.copy(checkAssociations = false)
        assertTrue(Gs1.parse("(02)10614141000453", noPairs).isValid)
        assertTrue(Gs1.parse("(01)09506000134352(02)10614141000453", noPairs).isValid)
    }

    @Test
    fun `pairings are not checked when the scan already has an error`() {
        assertEquals("(17) month 13 is not 01-12", parse("17261301").errors.single().message)
    }

    @Test
    fun `pairings are checked over all barcodes of an item`() {
        val sscc = "]C100106141410000000019"
        val content = "]C1" + "0210614141000453" + "3748" + gs + "15270115" + "10Y2611A"
        // On its own (37) needs the SSCC (00), which is in the other barcode of the pallet label.
        assertFalse(parse(content).isValid)
        val item = Gs1.parseItem(listOf(sscc, content), opts)
        assertTrue(item.all { it.isValid }, item.toString())
        assertEquals(listOf(listOf("00"), listOf("02", "37", "15", "10")), item.map { r -> r.elements.map { it.ai } })
        // The order of the scans does not matter.
        assertTrue(Gs1.parseItem(listOf(content, sscc), opts).all { it.isValid })
    }

    @Test
    fun `item errors are listed in the scan that holds the AI`() {
        val o = opts.copy(separator = "{GS}")
        val missing = Gs1.parseItem(listOf("(00)106141410000000019", "]C110Y2611A{GS}0210614141000453"), o)
        assertTrue(missing[0].isValid)
        // "]C1" + "10Y2611A" + "{GS}" + "02" puts the content GTIN at input index 17.
        assertEquals(listOf(Gs1Issue(17, "02", "(02) needs (37) in the same data")), missing[1].errors)

        val excluded = Gs1.parseItem(listOf("(01)09506000134352", "(255)5412345000150"), opts)
        assertEquals("(01) must not appear together with (255)", excluded[0].errors.single().message)
        assertTrue(excluded[1].isValid)
    }

    @Test
    fun `an AI has one value on the whole item`() {
        val gtin = "(01)09506000134352"
        val r = Gs1.parseItem(listOf("$gtin(10)A", "$gtin(10)A", "$gtin(10)B"), opts)
        assertEquals(listOf(0, 0, 1), r.map { it.errors.size })
        assertEquals(Gs1Issue(22, "10", "(10) appears more than once with different values"), r[2].errors.single())
        assertTrue(Gs1.parseItem(listOf(gtin, gtin), opts).all { it.isValid })
    }

    @Test
    fun `item pairings wait until every scan is readable`() {
        val r = Gs1.parseItem(listOf("(02)10614141000453", "]C0PALLET-7"), opts)
        assertTrue(r[0].isValid)
        assertEquals("symbology identifier ]C0 does not mark GS1 data", r[1].errors.single().message)
        assertTrue(Gs1.parseItem(emptyList(), opts).isEmpty())
        assertTrue(Gs1.parseItem(listOf("(02)10614141000453"), opts.copy(checkAssociations = false)).single().isValid)
    }

    /** Value of the last element, parsed without pairing rules. */
    private fun value(s: String): Gs1Value? {
        val r = Gs1.parse(s, opts.copy(checkAssociations = false))
        assertTrue(r.isValid, r.errors.toString())
        return r.elements.last().value
    }

    private fun error(s: String): String {
        val r = Gs1.parse(s, opts.copy(checkAssociations = false))
        assertNull(r.elements.last().value)
        return r.errors.single().message
    }

    @Test
    fun `harvest date or date range`() {
        assertEquals(Gs1Value.Date(LocalDate.of(2026, 9, 1)), value("(7007)260901"))
        assertEquals(Gs1Value.DateRange(LocalDate.of(2026, 12, 30), LocalDate.of(2027, 1, 2)), value("(7007)261230270102"))
        assertEquals("(7007) end date 2026-08-31 must be after the start date 2026-09-01", error("(7007)260901260831"))
        assertEquals("(7007) end date 2026-09-01 must be after the start date 2026-09-01", error("(7007)260901260901"))
    }

    @Test
    fun `temperatures in hundredths of a degree`() {
        // Both examples are from GS1 General Specifications 3.7.48.
        assertEquals(Gs1Value.Decimal(BigDecimal("230.20"), "°F"), value("(4330)023020"))
        assertEquals(Gs1Value.Decimal(BigDecimal("-2.50"), "°F"), value("(4332)000250-"))
        assertEquals(Gs1Value.Decimal(BigDecimal("8.00"), "°C"), value("(4331)000800"))
        assertEquals(Gs1Value.Decimal(BigDecimal("-18.00"), "°C"), value("(4333)001800-"))
    }

    @Test
    fun `production time with optional minutes and seconds`() {
        assertEquals(Gs1Value.DateTime(LocalDateTime.of(2026, 12, 18, 14, 0)), value("(8008)26121814"))
        assertEquals(Gs1Value.DateTime(LocalDateTime.of(2026, 12, 18, 14, 30)), value("(8008)2612181430"))
        assertEquals(Gs1Value.DateTime(LocalDateTime.of(2026, 12, 18, 14, 30, 5)), value("(8008)261218143005"))
    }

    @Test
    fun `postal code and piece of total`() {
        assertEquals(Gs1Value.PostalCode("124", "V6B1A1"), value("(421)124V6B1A1"))
        assertEquals(Gs1Value.PieceOfTotal("19506000134359", 1, 2), value("(8026)195060001343590102"))
        assertEquals(Gs1Value.PieceOfTotal("19506000134359", 2, 12), value("(8006)195060001343590212"))
        // (422) and (423) also start with a country but carry no postal code.
        assertEquals(Gs1Value.Text("124"), value("(422)124"))
        assertEquals(Gs1Value.Text("124840"), value("(423)124840"))
    }

    @Test
    fun `GEO position in degrees`() {
        fun geo(lat: String, lon: String) = Gs1Value.GeoPoint(BigDecimal(lat), BigDecimal(lon))
        // Example from GS1 General Specifications 7.13, both south and west.
        assertEquals(geo("-62.0914152", "-58.4702029"), value("(4309)02790858483015297971"))
        assertEquals(geo("49.2827000", "-123.1207000"), value("(4309)13928270002368793000"))
        assertEquals(geo("0.0000000", "179.9999999"), value("(4309)09000000001799999999"))
        assertEquals(geo("90.0000000", "-180.0000000"), value("(4309)18000000001800000000"))
        assertEquals(geo("-90.0000000", "0.0000000"), value("(4309)00000000003600000000"))
    }

    @Test
    fun `percent-encoded text is decoded, raw stays as scanned`() {
        assertEquals(Gs1Value.Text("HARBOUR FOODS"), value("(4300)HARBOUR%20FOODS"))
        // General Specifications 2.6.15: + stands for a space, so a real plus sign is %2B.
        assertEquals(Gs1Value.Text("120 DOCK ST"), value("(4302)120+DOCK+ST"))
        assertEquals(Gs1Value.Text("A+B 100%"), value("(4300)A%2BB+100%25"))
        assertEquals(Gs1Value.Text("ŞİŞLİ 東京"), value("(4305)%C5%9E%C4%B0%c5%9eL%C4%B0+%E6%9D%B1%E4%BA%AC"))
        assertEquals(Gs1Value.Text("MÜLLER"), value("(7253)M%C3%9CLLER"))
        assertEquals("HARBOUR%20FOODS", parse("(00)106141410000000019(4300)HARBOUR%20FOODS")["4300"]?.raw)
        // Latin-1 byte, cut-off character, overlong form.
        for (bad in listOf("M%DCLLER", "TOKYO%E6%9D", "%C0%AF")) {
            assertEquals("(4300) percent-encoded text is not valid UTF-8", error("(4300)$bad"))
        }
        // Percent signs and plus signs in other AIs are plain data.
        assertEquals(Gs1Value.Text("A%20+B"), value("(10)A%20+B"))
    }

    @Test
    fun `repeated values are compared decoded and only when readable`() {
        val sscc = "(00)106141410000000019"
        assertTrue(Gs1.parseItem(listOf("$sscc(4300)A%20B%c3%a9", "$sscc(4300)A+B%C3%A9"), opts).all { it.isValid })
        assertFalse(Gs1.parseItem(listOf("$sscc(4300)A%20B", "$sscc(4300)A%2BB"), opts).all { it.isValid })
        // The first scan has a wrong check digit; the good second one is not blamed for it.
        val r = Gs1.parseItem(listOf("(01)09506000134353", "(01)09506000134352(10)A"), opts)
        assertEquals(listOf("(01) check digit is 3, expected 2"), r.flatMap { it.errors }.map { it.message })
    }
}
