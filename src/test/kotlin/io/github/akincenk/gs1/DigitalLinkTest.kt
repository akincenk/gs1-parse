package io.github.akincenk.gs1

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DigitalLinkTest {
    private val opts = ParseOptions(today = LocalDate.of(2027, 1, 1))
    private val host = "https://id.gs1.org"
    private val gtin = "$host/01/09506000134352"

    private fun parse(uri: String) = Gs1.parse(uri, opts)

    private fun Gs1Result.data() = elements.map { it.ai to it.raw }

    private fun assertError(position: Int, message: String, uri: String) =
        assertEquals(listOf(position to message), parse(uri).errors.map { it.position to it.message }, uri)

    @Test
    fun `same result as the element string`() {
        val uri = parse("$gtin/10/AB12/21/X1?17=280531&3103=001250")
        assertTrue(uri.isValid, uri.errors.toString())
        assertEquals(parse("(01)09506000134352(10)AB12(21)X1(17)280531(3103)001250"), uri)
        assertEquals(LocalDate.of(2028, 5, 31), (uri["17"]?.value as Gs1Value.Date).date)
    }

    @Test
    fun `plain 2D symbology identifiers announce a URI, GS1 ones do not`() {
        for (id in listOf("]Q1", "]d1", "]J0")) assertTrue(parse("$id$gtin").isValid, id)
        assertEquals("no known AI at \"http\"", parse("]Q3$gtin").errors.single().message)
        assertEquals("symbology identifier ]Q1 does not mark GS1 data", parse("]Q10109506000134352").errors.single().message)
    }

    @Test
    fun `custom path, port, upper case scheme, other parameters and fragment`() {
        val expected = listOf("01" to "09506000134352", "17" to "280531")
        for (uri in listOf(
            "HTTPS://EXAMPLE.COM:8080/01/09506000134352?17=280531",
            "http://example.com/shop/01/cheese/01/09506000134352?17=280531",
            "$gtin?linkType=gs1:pip&17=280531&lang&&x=#17=1",
            "$gtin?lang=en;17=280531",
        )) {
            val r = parse(uri)
            assertTrue(r.isValid, "$uri ${r.errors}")
            assertEquals(expected, r.data(), uri)
        }
    }

    @Test
    fun `percent encoding, and plus only in the query`() {
        assertEquals("A/B+C", parse("$gtin/10/A%2fB+C")["10"]?.raw)
        assertEquals("A%4gB", parse("$gtin/10/A%4gB")["10"]?.raw)
        assertEquals("A%2", parse("$gtin/10/A%2")["10"]?.raw)
        assertEquals("A%2", parse("$gtin/10/A%2/21/X")["10"]?.raw)
        assertEquals("A+B", parse("$gtin?99=A%2BB")["99"]?.raw)
        assertError(gtin.length + 5, "(99) character ' ' is not allowed (GS1 character set 82)", "$gtin?99=A+B")
        // Position of the escape in the URI, after an earlier escape; no FNC1 hint, a URI has none.
        assertError(gtin.length + 8, "(10) character '^' is not allowed (GS1 character set 82)", "$gtin/10/A%2F%5EC")
        assertError(gtin.length + 4, "(10) character '\\u009b' is not allowed (GS1 character set 82)", "$gtin/10/%9B")
    }

    @Test
    fun `address text is encoded twice`() {
        val r = parse("$host/00/106141411234567897?4300=A%2520B&4307=CA&4303=C")
        assertEquals("A%20B", r["4300"]?.raw)
        assertEquals("A B", (r["4300"]?.value as Gs1Value.Text).text)
    }

    @Test
    fun `AIs in the wrong place`() {
        val n = gtin.length
        val order = "(01) can only be followed, in this order, by (22), (10), (21), or by (235)"
        assertError(n + 10, "(10) is out of place in the path: $order", "$gtin/21/X1/10/AB12")
        assertError(n + 10, "(235) is out of place in the path: $order", "$gtin/10/A/235/B")
        assertError(n + 4, "(21) belongs in the path of the URI, not after \"?\"", "$gtin?21=X1")
        assertError(n + 9, "(10) belongs in the path of the URI, not after \"?\"", "$gtin/21/X?10=A")
        assertError(n + 4, "(99) is out of place in the path: $order", "$gtin/99/A")
        assertError(
            44,
            "(10) is out of place in the path: (00) takes no other AI after it",
            "$host/00/106141411234567897/10/A?02=10614141000453&37=48",
        )
        // With (235) in the path, (10) cannot go there any more and is allowed in the query.
        assertTrue(parse("$gtin/235/XYZ?10=A").isValid)
        assertEquals(
            listOf("(254) is not allowed after \"?\" in a GS1 Digital Link URI"),
            parse("$host/8004/9506000A?414=9506000000015&254=A").errors.map { it.message },
        )
    }

    @Test
    fun `not a Digital Link URI`() {
        val noKey = "no GS1 Digital Link key such as /01/ in the path (compressed links are not read)"
        assertError(19, noKey, "https://example.com")
        assertError(19, noKey, "https://example.com/recipes/toast")
        assertError(18, noKey, "$host/01/09506000134352/89/A")
        assertError(18, noKey, "$host/gtin/09506000134352")
        assertError(18, noKey, "$host//")
        assertError(gtin.length, "a GS1 Digital Link path must not end with \"/\"", "$gtin/")
        assertError(8, "the URI has no valid host name", "https:///01/09506000134352")
        assertError(8, "the URI has no valid host name", "https://a_b/01/09506000134352")
        assertError(gtin.length, "character '^' must be percent-encoded in a URI", "$gtin^")
    }

    @Test
    fun `bad data in the right place`() {
        val n = gtin.length
        assertError(22, "(01) needs 14 characters, got 13", "$host/01/9506000134352")
        assertError(n + 4, "(10) has no data", "$gtin/10/")
        assertError(n + 4, "(17) has no data", "$gtin?17=")
        assertError(n + 1, "unknown AI (236); parameter names made of digits are reserved for AIs", "$gtin?236=1")
        assertError(n + 1, "parameter without a name", "$gtin?=A")
        assertError(n + 9, "(99) appears more than once in the URI", "$gtin?99=A&99=A")
        assertError(23, "(415) needs (8020) in the same data", "$host/415/9506000000015")
    }

    @Test
    fun `positions count the symbology identifier`() {
        assertError(25, "(01) check digit is 3, expected 2", "]Q1$host/01/09506000134353")
    }

    @Test
    fun `a URI is one of the barcodes of an item`() {
        val r = Gs1.parseItem(listOf("(00)106141410000000019", "$gtin/10/A"), opts)
        assertTrue(r.all { it.isValid }, r.toString())
        val other = Gs1.parseItem(listOf("(01)09506000134352(10)B", "$gtin/10/A"), opts)
        assertEquals("(10) appears more than once with different values", other[1].errors.single().message)
    }

    @Test
    fun `broken URIs never throw and error positions stay inside the input`() {
        val rnd = Random(1)
        val parts = listOf("/", "/", "01", "09506000134352", "10", "415", "?", "&", ";", "=", "=", "#", "%", "%2F", "+", "A", ":", "é", "]Q1", "https://")
        repeat(20_000) {
            val uri = "https://" + (if (it % 2 == 0) "a" else "") + (0..rnd.nextInt(12)).joinToString("") { parts.random(rnd) }
            val r = parse(uri)
            assertTrue((r.errors + r.warnings).all { e -> e.position in 0..uri.length }, "$uri ${r.errors}")
        }
    }

    @Test
    fun `answers match the GS1 Syntax Engine`() {
        val rows = assertNotNull(javaClass.getResource("reference-uris.txt")).readText().lines()
            .filter { it.isNotEmpty() && !it.startsWith("# ") }.map { it.split('\t') }
        // The company prefix checks (gcppos1, gcppos2) are the one rule of the engine this library skips.
        val wrong = rows.filter { "Company Prefix" !in it[1] }.mapNotNull { (uri, answer, elements) ->
            val r = parse(uri)
            val ours = if (r.isValid) r.elements.joinToString("") { "(${it.ai})" + it.raw.replace("(", "\\(") } else ""
            if (r.isValid == (answer == "OK") && ours == elements) null else "$uri\n  engine: $answer $elements\n  ours: $ours ${r.errors}"
        }
        assertTrue(rows.count { it[1] == "OK" } > 500 && rows.count { it[1] != "OK" } > 500, "only ${rows.size} rows")
        assertTrue(wrong.isEmpty(), "${wrong.size} differences, first ones:\n" + wrong.take(20).joinToString("\n"))
    }
}
