package io.github.akincenk.gs1

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncoderTest {
    private val gs = Gs1.GS
    private val opts = ParseOptions(today = LocalDate.of(2026, 11, 21))
    private val loose = opts.copy(checkAssociations = false)
    private fun encode(vararg e: Pair<String, String>, options: ParseOptions = opts) = Gs1.encode(e.toList(), options)
    private fun error(vararg e: Pair<String, String>) = encode(*e).also { assertNull(it.encoded) }.errors.single()

    @Test
    fun `three forms of the same elements`() {
        val r = encode("01" to "09506000134352", "10" to "AB(1)", "21" to "SN7")
        assertEquals(emptyList(), r.errors)
        assertEquals("010950600013435210AB(1)${gs}21SN7", r.encoded?.raw)
        assertEquals("(01)09506000134352(10)AB\\(1)(21)SN7", r.encoded?.bracketed)
        assertEquals("(01)09506000134352 (10)AB(1) (21)SN7", r.encoded?.humanReadable)
    }

    @Test
    fun `separator only after AIs outside the predefined length table and never at the end`() {
        // (422) has a fixed length but is not in the table.
        assertEquals("422124${gs}0109506000134352", encode("422" to "124", "01" to "09506000134352").encoded?.raw)
        assertEquals("010950600013435217261231422124", encode("01" to "09506000134352", "17" to "261231", "422" to "124").encoded?.raw)
        assertEquals("010950600013435210A", encode("01" to "09506000134352", "10" to "A").encoded?.raw)
    }

    @Test
    fun `refuses what the parser refuses`() {
        assertEquals(Gs1Issue(0, null, "no data"), error())
        assertEquals(Gs1Issue(0, "05", "unknown AI (05)"), error("01" to "09506000134352", "05" to "1"))
        assertEquals("(01) check digit is 3, expected 2", error("01" to "09506000134353").message)
        assertEquals("(01) needs 14 characters, got 13", error("01" to "9506000134352").message)
        assertEquals("(10) has no data", error("01" to "09506000134352", "10" to "").message)
        assertEquals("(02) needs (37) in the same data", error("00" to "106141410000000019", "02" to "10614141000453").message)
        assertEquals("(10) appears more than once with different values", error("01" to "09506000134352", "10" to "A", "10" to "B").message)
        assertEquals("(17) month 13 is not 01-12", error("01" to "09506000134352", "17" to "261331").message)
    }

    @Test
    fun `a separator or another bad character inside a value is refused, without the scanner hint`() {
        assertEquals(Gs1Issue(1, "10", "(10) character '\\u001d' is not allowed (GS1 character set 82)"), error("01" to "09506000134352", "10" to "A${gs}21X"))
        assertEquals(Gs1Issue(2, "10", "(10) character '^' is not allowed (GS1 character set 82)"), error("01" to "09506000134352", "10" to "AB^C"))
    }

    @Test
    fun `pairings can be turned off`() {
        assertEquals("0210614141000453", encode("02" to "10614141000453", options = loose).encoded?.raw)
    }

    @Test
    fun `what the encoder writes the parser reads back`() {
        val samples = javaClass.getResourceAsStream("reference-uris.txt")!!.bufferedReader().readLines()
            .filter { !it.startsWith("#") }
            .flatMap { line -> Regex("https?://\\S+").findAll(line).map { Gs1.parse(it.value, loose) } }
            .filter { it.isValid }.flatMap { it.elements }.distinct()
        assertTrue(samples.map { it.ai }.distinct().size > 100, "only ${samples.map { it.ai }.distinct().size} AIs")
        val random = Random(1)
        repeat(5_000) {
            val elements = List(random.nextInt(1, 7)) { samples.random(random) }.distinctBy { it.ai }
            val e = Gs1.encode(elements.map { it.ai to it.raw }, loose).encoded!!
            assertEquals(elements, Gs1.parse(e.raw, loose).also { assertTrue(it.isValid, e.raw) }.elements)
            assertEquals(elements, Gs1.parse(e.bracketed, loose).also { assertTrue(it.isValid, e.bracketed) }.elements)
        }
    }
}
