package io.github.akincenk.gs1

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GtinTest {
    private val opts = ParseOptions(today = LocalDate.of(2026, 11, 21))
    private fun parse(s: String) = Gs1.parse(s, opts)
    private fun error(s: String) = parse(s).also { assertTrue(it.elements.all { e -> e.value == null }) }.errors.single()

    @Test
    fun `check digit`() {
        assertEquals(2, Gtin.checkDigit("950600013435"))
        assertEquals(9, Gtin.checkDigit("10614141000000001")) // an SSCC
        assertEquals(0, Gtin.checkDigit("000000000000"))
        for (bad in listOf("", "12a", "٣")) assertFailsWith<IllegalArgumentException> { Gtin.checkDigit(bad) }
    }

    @Test
    fun `every GTIN length is padded to 14 digits`() {
        assertEquals("00000095200019", Gtin.normalize("95200019"))
        assertEquals("00614141000456", Gtin.normalize("614141000456"))
        assertEquals("09506000134352", Gtin.normalize("9506000134352"))
        assertEquals("10614141000453", Gtin.normalize("10614141000453"))
    }

    @Test
    fun `normalize refuses what is not a GTIN`() {
        val refused = listOf(
            "", "123", "06141410004", "9506000134353", "950600013435X", " 9506000134352", "٩506000134352",
            "2012345012509", "212345012505", "0212345012505", "0400123000015", "00001236", "20001230", // restricted circulation
            "9812345000505", "9912345000502", "9801234000504", // coupons and a refund receipt
        )
        for (s in refused) assertNull(Gtin.normalize(s), s)
    }

    @Test
    fun `indicator digit and variable measure items`() {
        assertEquals(0, Gtin.indicator("9506000134352"))
        assertEquals(1, Gtin.indicator("10614141000453"))
        assertEquals(9, Gtin.indicator("90614141000459"))
        assertNull(Gtin.indicator("90614141000450"))
        assertTrue(Gtin.isVariableMeasure("90614141000459"))
        assertFalse(Gtin.isVariableMeasure("9506000134352"))
        assertFalse(Gtin.isVariableMeasure("90614141000450"))
    }

    @Test
    fun `EAN, UPC and ITF-14 scans give a GTIN`() {
        for ((scan, gtin) in listOf(
            "]E09506000134352" to "09506000134352",
            "]E00614141000456\r\n" to "00614141000456",
            "]E495200019" to "00000095200019",
            "]I110614141000453" to "10614141000453",
        )) {
            val r = parse(scan)
            assertTrue(r.isValid, "$scan ${r.errors}")
            assertEquals(listOf(Gs1Element("01", "GTIN", gtin, Gs1Value.Text(gtin))), r.elements)
        }
    }

    @Test
    fun `problems in EAN, UPC and ITF-14 scans`() {
        assertEquals(Gs1Issue(3, "01", "(01) check digit is 3, expected 2"), error("]E09506000134353"))
        assertEquals(Gs1Issue(3, null, "this barcode needs 13 digits, got 12"), error("]E0614141000456"))
        assertEquals(Gs1Issue(3, null, "this barcode needs 8 digits, got 13"), error("]E49506000134352"))
        assertEquals(Gs1Issue(3, null, "this barcode needs 14 digits, got 20"), error("]I1" + "1".repeat(20)))
        assertEquals(Gs1Issue(5, null, "character 'X' is not allowed in this barcode (digits only)"), error("]E095X6000134352"))
        assertEquals("no data", error("]E0").message)
        assertEquals("symbology identifier ]E3 does not mark GS1 data", error("]E3950600013435212").message)
        // Without the identifier the same digits are an element string.
        assertEquals(listOf("95"), parse("9506000134352").elements.map { it.ai })
    }

    @Test
    fun `numbers for use inside a store are not reported as a GTIN`() {
        assertEquals(
            Gs1Issue(3, null, "2012345012509 is a restricted circulation number, whose meaning the store or country sets, not a GTIN"),
            error("]E02012345012509"),
        )
        assertTrue("restricted circulation" in error("]E420001230").message)
        assertEquals("9912345000502 is a coupon, not a GTIN", error("]E09912345000502").message)
        assertEquals("9801234000504 is a refund receipt, not a GTIN", error("]E09801234000504").message)
    }

    @Test
    fun `an EAN-13 pairs with the other barcode of the item`() {
        assertTrue(Gs1.parseItem(listOf("]E09506000134352", "]C110AB12"), opts).all { it.isValid })
        val other = Gs1.parseItem(listOf("]E09506000134352", "]C10110614141000453"), opts)
        assertEquals("(01) appears more than once with different values", other[1].errors.single().message)
    }
}
