package io.github.akincenk.gs1

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CliTest {
    private class Run(val code: Int, val out: String, val err: String)

    private fun run(vararg args: String, stdin: List<String> = emptyList()): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = runCli(listOf("--today", "2026-11-21") + args, stdin.asSequence(), PrintStream(out, true), PrintStream(err, true))
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    @Test
    fun `text output for a valid scan`() {
        val r = run("]C10109506000134352" + "17280200" + "3103001250" + "10AB12" + Gs1.GS + "21X1")
        assertEquals(0, r.code)
        assertEquals(
            """
            scan: ]C1010950600013435217280200310300125010AB12<GS>21X1
              (01) GTIN: 09506000134352
              (17) USE BY or EXPIRY: 2028-02-29 (no day given, end of month)
              (3103) NET WEIGHT (kg): 1.250 kg
              (10) BATCH/LOT: AB12
              (21) SERIAL: X1
              valid
            """.trimIndent() + "\n",
            r.out,
        )
    }

    @Test
    fun `control characters decoded from a URI do not reach the terminal`() {
        val r = run("https://id.gs1.org/01/09506000134352/10/A%1B%5B31mX%0A%9B?99=%1B%07&4300=%251B")
        assertTrue("(10) BATCH/LOT: A<0x1B>[31mX<0x0A><0x9B>" in r.out, r.out)
        assertTrue(r.out.none { it.isISOControl() && it != '\n' }, r.out)
    }

    @Test
    fun `digital link example finds each planted error`() {
        val r = run(stdin = java.io.File("examples/digital-link-scans.txt").readLines())
        assertEquals(1, r.code)
        val verdicts = r.out.lines().filter { it == "  valid" || it == "  INVALID" }.map { it.trim() }
        assertEquals(List(7) { "valid" } + List(8) { "INVALID" }, verdicts)
        assertEquals(8, r.out.lines().count { it.startsWith("  error at ") })
    }

    @Test
    fun `shop shelf example finds each planted error`() {
        val r = run(stdin = java.io.File("examples/shop-shelf-scans.txt").readLines())
        assertEquals(1, r.code)
        val verdicts = r.out.lines().filter { it == "  valid" || it == "  INVALID" }.map { it.trim() }
        assertEquals(List(5) { "valid" } + List(4) { "INVALID" }, verdicts)
        assertTrue("  (01) GTIN: 00000095200019" in r.out, r.out)
    }

    @Test
    fun `outbound label example finds each planted error`() {
        val scans = java.io.File("examples/outbound-labels.txt").readLines()
        val r = run(stdin = scans)
        assertEquals(1, r.code)
        assertEquals(18, Regex("(?m)^scan: ").findAll(r.out).count())
        assertEquals(9, Regex("(?m)^  valid$").findAll(r.out).count())
        val errors = Regex("(?m)^  error at \\d+: (.*)$").findAll(r.out).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf(
                "(4331) sign must be '-' (below zero) or left out",
                "(8026) piece 03 is more than the total 02",
                "(8008) hour 25 is not 00-23",
                "(7041) PLT is not a package type code (UN/ECE Recommendation 21 plus GS1 codes)",
                "(8007) IBAN check digits 89 do not match the rest of the IBAN",
                "(8013) check pair is ZZ, expected Y6",
                "(8001) winding direction must be 0, 1 or 9",
                "(7040) importer index '!' must be one letter, digit, '-' or '_'",
                "(4300) '%' at character 8 must be followed by two hex digits, such as %20 for a space",
            ),
            errors,
        )
        assertTrue("not checked" !in r.out)
    }

    @Test
    fun `invalid scan exits 1 and says why`() {
        val r = run("(01)09506000134353")
        assertEquals(1, r.code)
        assertTrue("error at 4: (01) check digit is 3, expected 2" in r.out, r.out)
        assertTrue(r.out.trimEnd().endsWith("INVALID"))
    }

    @Test
    fun `json output`() {
        val r = run("--json", "--no-associations", "(01)09506000134352(3912)1241999(422)124")
        assertEquals(0, r.code)
        assertEquals(
            """{"valid":true,"elements":[""" +
                """{"ai":"01","title":"GTIN","raw":"09506000134352","type":"text"},""" +
                """{"ai":"3912","title":"AMOUNT","raw":"1241999","type":"money","value":"19.99","currencyNumeric":"124","currency":"CAD"},""" +
                """{"ai":"422","title":"ORIGIN","raw":"124","type":"text"}""" +
                """],"errors":[],"warnings":[]}""" + "\n",
            r.out,
        )
    }

    @Test
    fun `csv output`() {
        val scan = "(01)09506000134352(3103)001250(3922)1999(17)280200"
        val r = run("--csv", "--no-associations", scan, "(4333)001800-", "]C0X")
        assertEquals(1, r.code)
        assertEquals(
            listOf(
                "\uFEFFscan,type,ai,title,raw,value,unit,position,message,input",
                "1,element,01,GTIN,09506000134352,09506000134352,,,,$scan",
                "1,element,3103,NET WEIGHT (kg),001250,1.250,kg,,,$scan",
                "1,element,3922,PRICE,1999,19.99,,,,$scan",
                "1,element,17,USE BY or EXPIRY,280200,2028-02-29,,,,$scan",
                "2,element,4333,MIN TEMP C.,001800-,-18.00,°C,,,(4333)001800-",
                "3,error,,,,,,0,symbology identifier ]C0 does not mark GS1 data,]C0X",
                "",
            ),
            r.out.split("\r\n"),
        )
    }

    @Test
    fun `csv quotes fields and stops formulas and control characters`() {
        val r = run("--csv", "--no-associations", "(10)=1+1,\"A\"(21)+A(240)-5(241)-5+1(4300)%40A%0A%1B")
        val rows = r.out.split("\r\n").drop(1).map { it.substringBefore(",,,,") }
        assertEquals("1,element,10,BATCH/LOT,\"'=1+1,\"\"A\"\"\",\"'=1+1,\"\"A\"\"\"", rows[0])
        assertEquals("1,element,21,SERIAL,'+A,'+A", rows[1])
        assertEquals("1,element,240,ADDITIONAL ID,-5,-5", rows[2])
        assertEquals("1,element,241,CUST. PART No.,'-5+1,'-5+1", rows[3])
        assertEquals("1,element,4300,SHIP TO COMP,%40A%0A%1B,'@A<0x0A><0x1B>", rows[4])
    }

    @Test
    fun `csv stops formulas after a semicolon, where some spreadsheets start a new cell`() {
        fun raw(value: String) = run("--csv", "--no-associations", "(10)$value").out.split("\r\n")[1].substringAfter("BATCH/LOT,").substringBefore(",")
        assertEquals("A;'=1+1", raw("A;=1+1"))
        assertEquals("A;;'-1;'+2", raw("A;;-1;+2"))
        assertEquals("\"A;\"\"'=1+1\"", raw("A;\"=1+1"))
        assertEquals("A;B=1", raw("A;B=1"))
        val decoded = run("--csv", "--no-associations", "(4300)%EF%BC%9D1+1%3B+%401").out
        assertTrue(",'\uFF1D1 1; '@1," in decoded, decoded)
    }

    @Test
    fun `csv with items numbers the scans through the whole run`() {
        val r = run("--item", "--csv", stdin = listOf("(00)106141410000000019", "(02)10614141000453(37)48", "", "(10)AB"))
        val rows = r.out.removePrefix("\uFEFF").split("\r\n").filter { it.isNotEmpty() }
        assertTrue(rows[0].startsWith("item,scan,type,"))
        assertEquals(listOf("1,1,element", "1,2,element", "1,2,element", "2,3,element", "2,3,error"), rows.drop(1).map { it.split(",").take(3).joinToString(",") })
    }

    @Test
    fun `csv and json together are refused`() {
        assertEquals(2, run("--csv", "--json", "(10)A").code)
    }

    @Test
    fun `reads stdin line by line and skips blank lines`() {
        val r = run("--json", stdin = listOf("(10)A", "", "(01)1"))
        assertEquals(1, r.code)
        assertEquals(2, r.out.lines().count { it.isNotEmpty() })
    }

    @Test
    fun `custom separator`() {
        val r = run("--sep", "|", "010950600013435210AB|21X")
        assertEquals(0, r.code)
        assertTrue("(21) SERIAL: X" in r.out)
    }

    @Test
    fun `text marker separator and the hint when it is not set`() {
        val scan = "010950600013435210AB{GS}21X"
        val r = run("--sep", "{GS}", scan)
        assertEquals(0, r.code, r.out)
        assertTrue("(21) SERIAL: X" in r.out)
        val plain = run(scan)
        assertEquals(1, plain.code)
        assertTrue("if the scanner sends '{' for FNC1" in plain.out, plain.out)
        assertEquals(2, run("--sep", "GS", scan).code)
    }

    @Test
    fun `pairing errors and the option to skip them`() {
        val scan = "]C1" + "0210614141000453" + "15270115"
        assertEquals(1, run(scan).code)
        assertTrue("error at 5: (02) needs (37) in the same data" in run(scan).out)
        assertEquals(0, run("--no-associations", scan).code)
    }

    @Test
    fun `usage errors exit 2`() {
        assertEquals(2, run("--bogus").code)
        assertEquals(2, run("--sep").code)
        assertEquals(2, run("--sep", "ab", "x").code)
        assertEquals(2, run("--sep", "", "x").code)
        assertEquals(2, run("--today", "21/11/2026", "x").code)
        assertEquals(0, run("--help").code)
    }

    @Test
    fun `control characters are escaped in json`() {
        val r = run("--json", "10A" + Gs1.GS + "\u0001")
        assertTrue("\\u0001" in r.out, r.out)
    }

    @Test
    fun `item mode reads barcodes up to a blank line as one item`() {
        val sscc = "(00)106141410000000019"
        val content = "(02)10614141000453(37)48"
        val r = run("--item", stdin = listOf("", sscc, content, "", "", content))
        assertEquals(1, r.code)
        assertEquals(
            """
            item 1 (scans: 2): valid
            scan: (00)106141410000000019
              (00) SSCC: 106141410000000019
              valid
            scan: (02)10614141000453(37)48
              (02) CONTENT: 10614141000453
              (37) COUNT: 48
              valid

            item 2 (scans: 1): INVALID
            scan: (02)10614141000453(37)48
              (02) CONTENT: 10614141000453
              (37) COUNT: 48
              error at 22: (37) needs one of (00)+(02), (00)+(8026) in the same data
              INVALID
            """.trimIndent() + "\n",
            r.out,
        )
        // Scans given as arguments are one item; without --item each stands alone.
        assertEquals(0, run("--item", sscc, content).code)
        assertEquals(1, run(sscc, content).code)
    }

    @Test
    fun `item mode prints one json object per item`() {
        val r = run("--item", "--json", "(01)09506000134352", "(10)A")
        assertEquals(0, r.code)
        assertEquals(
            """{"valid":true,"scans":[""" +
                """{"valid":true,"elements":[{"ai":"01","title":"GTIN","raw":"09506000134352","type":"text"}],"errors":[],"warnings":[]},""" +
                """{"valid":true,"elements":[{"ai":"10","title":"BATCH/LOT","raw":"A","type":"text"}],"errors":[],"warnings":[]}""" +
                "]}\n",
            r.out,
        )
    }

    @Test
    fun `pallet label example has two good and two bad pallets`() {
        val r = run("--item", stdin = java.io.File("examples/pallet-labels.txt").readLines())
        assertEquals(1, r.code)
        assertEquals(
            listOf("item 1 (scans: 2): valid", "item 2 (scans: 3): valid", "item 3 (scans: 1): INVALID", "item 4 (scans: 3): INVALID"),
            r.out.lines().filter { it.startsWith("item ") },
        )
        assertEquals(
            listOf(
                "(37) needs one of (00)+(02), (00)+(8026) in the same data",
                "(10) appears more than once with different values",
            ),
            Regex("(?m)^  error at \\d+: (.*)$").findAll(r.out).map { it.groupValues[1] }.toList(),
        )
    }

    @Test
    fun `typed values of multi-part AIs in text and json`() {
        val scan = "(421)124V6B1A1(4300)CAF%C3%89+7(4309)13928270002368793000(4333)001800-(7007)260901260903(8026)195060001343590102"
        val text = run("--no-associations", scan)
        assertEquals(0, text.code, text.out)
        assertEquals(
            listOf(
                "(421) SHIP TO POST: V6B1A1 (country 124)",
                "(4300) SHIP TO COMP: CAFÉ 7",
                "(4309) SHIP TO GEO: 49.2827000, -123.1207000",
                "(4333) MIN TEMP C.: -18.00 °C",
                "(7007) HARVEST DATE: 2026-09-01 to 2026-09-03",
                "(8026) ITIP CONTENT: 19506000134359, piece 1 of 2",
            ),
            text.out.lines().filter { it.startsWith("  (") }.map { it.trim() },
        )
        val json = run("--json", "--no-associations", scan).out
        for (part in listOf(
            """"raw":"124V6B1A1","type":"postal","countryNumeric":"124","postalCode":"V6B1A1"}""",
            """"raw":"CAF%C3%89+7","type":"text","value":"CAF\u00c9 7"}""",
            """"type":"geo","latitude":"49.2827000","longitude":"-123.1207000"}""",
            """"type":"decimal","value":"-18.00","unit":"\u00b0C"}""",
            """"type":"daterange","start":"2026-09-01","end":"2026-09-03"}""",
            """"type":"piece","gtin":"19506000134359","piece":1,"total":2}""",
        )) assertTrue(part in json, "$part\nnot in\n$json")
    }

    @Test
    fun `decoded control characters do not reach the terminal`() {
        // ESC, line feed and the one-character CSI (U+009B).
        val r = run("--no-associations", "(4300)A%1B[31mB%0AC%C2%9BD".replace("[", "%5B"))
        assertEquals(0, r.code, r.out)
        assertTrue("(4300) SHIP TO COMP: A<0x1B>[31mB<0x0A>C<0x9B>D\n" in r.out, r.out)
    }
}
