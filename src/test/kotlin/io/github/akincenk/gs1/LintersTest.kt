package io.github.akincenk.gs1

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LintersTest {
    private fun lint(name: String, value: String) = Linters.checks.getValue(name)(value)

    @Test
    fun `every linter named in the bundled dictionary is implemented`() {
        val named = Gs1Dictionary.bundled.all.flatMap { def -> def.components.flatMap { it.linters } }.toSet()
        assertEquals(emptySet(), named - Linters.checks.keys)
    }

    @Test
    fun `answers match the GS1 Syntax Engine linters`() {
        val text = assertNotNull(javaClass.getResource("reference-linters.txt")).readText()
        val rows = text.lines().filter { it.isNotEmpty() && !it.startsWith('#') }.map { it.split('\t') }
        val wrong = rows.filter { (name, input, answer) -> (lint(name, input) == null) != (answer == "OK") }
            .map { (name, input, answer) -> "$name '$input': engine says '$answer', we say '${lint(name, input) ?: "OK"}'" }
        assertTrue(rows.size > 7000, "only ${rows.size} rows")
        assertTrue(wrong.isEmpty(), "${wrong.size} differences, first ones:\n" + wrong.take(20).joinToString("\n"))
    }

    @Test
    fun `hour minute and second`() {
        assertNull(lint("hh", "23"))
        assertEquals("hour 24 is not 00-23", lint("hh", "24"))
        assertNull(lint("mi", "59"))
        assertEquals("minute 60 is not 00-59", lint("mi", "60"))
        assertEquals("second 75 is not 00-59", lint("ss", "75"))
    }

    @Test
    fun `temperature sign`() {
        assertNull(lint("hyphen", "-"))
        assertEquals("sign must be '-' (below zero) or left out", lint("hyphen", "+"))
    }

    @Test
    fun `single digit codes`() {
        assertNull(lint("winding", "9"))
        assertEquals("winding direction must be 0, 1 or 9", lint("winding", "2"))
        assertNull(lint("iso5218", "2"))
        assertEquals("sex code must be 0, 1, 2 or 9 (ISO/IEC 5218)", lint("iso5218", "3"))
        assertNull(lint("importeridx", "_"))
        assertEquals("importer index '!' must be one letter, digit, '-' or '_'", lint("importeridx", "!"))
    }

    @Test
    fun `digit rules`() {
        assertNull(lint("nozeroprefix", "120"))
        assertEquals("must not start with 0", lint("nozeroprefix", "012"))
        assertNull(lint("hasnondigit", "12A"))
        assertEquals("must contain at least one character that is not a digit", lint("hasnondigit", "123"))
    }

    @Test
    fun `media type and package type`() {
        assertNull(lint("mediatype", "80"))
        assertEquals("media type 50 is not assigned (01-10 or 80-99)", lint("mediatype", "50"))
        assertNull(lint("packagetype", "PX"))
        assertEquals("PLT is not a package type code (UN/ECE Recommendation 21 plus GS1 codes)", lint("packagetype", "PLT"))
    }

    @Test
    fun `GEO coordinates are offset to stay positive`() {
        assertNull(lint("latitude", "1392827000"))
        assertEquals("latitude 1800000001 is above 1800000000", lint("latitude", "1800000001"))
        assertNull(lint("longitude", "3600000000"))
        assertEquals("longitude 3600000001 is above 3600000000", lint("longitude", "3600000001"))
    }

    @Test
    fun `percent encoding`() {
        assertNull(lint("pcenc", "HARBOUR%20FOODS"))
        assertEquals(
            "'%' at character 8 must be followed by two hex digits, such as %20 for a space",
            lint("pcenc", "HARBOUR%ZZFOODS"),
        )
        assertEquals("'%' at character 4 must be followed by two hex digits, such as %20 for a space", lint("pcenc", "100%"))
    }

    @Test
    fun `piece of total and position in sequence`() {
        assertNull(lint("pieceoftotal", "0202"))
        assertEquals("piece 03 is more than the total 02", lint("pieceoftotal", "0302"))
        assertEquals("piece number must not be 0", lint("pieceoftotal", "0002"))
        assertNull(lint("posinseqslash", "2/3"))
        assertEquals("position 4 is after the last one, 3", lint("posinseqslash", "4/3"))
        assertEquals("must be position/total, such as 1/2", lint("posinseqslash", "2-3"))
    }

    @Test
    fun `alphanumeric check pair`() {
        // Example GMN from the GS1 General Specifications.
        assertNull(lint("csumalpha", "1987654Ad4X4bL5ttr2310c2K"))
        assertEquals("check pair is 2L, expected 2K", lint("csumalpha", "1987654Ad4X4bL5ttr2310c2L"))
    }

    @Test
    fun `IBAN country length and check digits`() {
        assertNull(lint("iban", "GB82WEST12345698765432"))
        assertEquals("IBAN check digits 83 do not match the rest of the IBAN", lint("iban", "GB83WEST12345698765432"))
        assertEquals("IBAN country XX is not an ISO 3166 alpha-2 code", lint("iban", "XX82WEST12345698765432"))
        assertEquals("character 'e' is not allowed in an IBAN (0-9 and A-Z only)", lint("iban", "GB82West12345698765432"))
    }

    @Test
    fun `North American coupon`() {
        // prefix length 0 -> 6 digits, offer code, save value 50, 1st purchase 1, code 0, family 000, expires 2026-12-31
        val coupon = "0" + "061414" + "123456" + "2" + "50" + "1" + "1" + "0" + "000" + "3" + "261231"
        assertNull(lint("couponcode", coupon))
        assertNull(lint("couponcode", coupon + "4" + "261201"))
        assertEquals(
            "coupon start date 270101 is after the expiration date 261231",
            lint("couponcode", coupon + "4" + "270101"),
        )
        assertEquals("coupon expiration date 261331: month 13 is not 01-12", lint("couponcode", coupon.dropLast(6) + "261331"))
        assertEquals("coupon offer code is cut short, needs 6 digits", lint("couponcode", "0061414123"))
        assertEquals("coupon company prefix length 7 is not one of 0, 1, 2, 3, 4, 5, 6", lint("couponcode", "7"))
        assertEquals("unexpected data after the last field: 8", lint("couponcode", coupon + "8"))
    }

    @Test
    fun `positive offer file coupon`() {
        assertNull(lint("couponposoffer", "0" + "0" + "061414" + "123456" + "0" + "123456"))
        assertEquals("coupon format code 2 is not one of 0, 1", lint("couponposoffer", "2"))
        assertEquals("must be digits only", lint("couponposoffer", "0A"))
    }

    @Test
    fun `failed linter makes the scan invalid and names the AI`() {
        val r = Gs1.parse("(00)395060000000047141(8026)195060001343590302(37)1")
        assertEquals(listOf("(8026) piece 03 is more than the total 02"), r.errors.map { it.message })
        assertTrue(r.elements.all { it.notChecked.isEmpty() })
    }
}
