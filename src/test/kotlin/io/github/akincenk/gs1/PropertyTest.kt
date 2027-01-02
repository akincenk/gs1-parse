package io.github.akincenk.gs1

import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Random data, with fixed seeds so that a failure can be repeated. */
class PropertyTest {
    private val loose = ParseOptions(today = LocalDate.of(2026, 11, 21), checkAssociations = false)
    private val dictionary = Gs1Dictionary.bundled

    /** Values the GS1 Syntax Engine accepts, per linter: random text would almost never pass an IBAN or coupon check. */
    private val accepted: Map<String, List<String>> = javaClass.getResource("reference-linters.txt")!!.readText().lines()
        .filter { it.isNotEmpty() && !it.startsWith('#') }.map { it.split('\t') }
        .filter { it[2] == "OK" }.groupBy({ it[0] }, { it[1] })

    private fun Random.text(set: CharSet, length: Int): String {
        val chars = (' '..'~').filter(set::accepts)
        return String(CharArray(length) { chars.random(this) })
    }

    private fun Random.digits(length: Int) = text(CharSet.N, length)
    private fun Random.two(range: IntRange) = range.random(this).toString().padStart(2, '0')

    private fun Random.component(c: Component): String {
        val length = nextInt(c.minLength, c.maxLength + 1)
        val value = when {
            "csum" in c.linters -> digits(length - 1).let { it + Gtin.checkDigit(it) }
            "yymmd0" in c.linters || "yymmdd" in c.linters -> digits(2) + two(1..12) + two(1..28)
            "yyyymmdd" in c.linters -> "19" + digits(2) + two(1..12) + two(1..28)
            "hhmi" in c.linters -> two(0..23) + two(0..59)
            "iso4217" in c.linters -> listOf("124", "840", "949", "978").random(this)
            "yesno" in c.linters -> digits(1).let { if (it < "5") "0" else "1" }
            "zero" in c.linters -> "0"
            else -> c.linters.firstNotNullOfOrNull { accepted[it] }?.filter { it.length in c.minLength..c.maxLength }?.random(this)
                ?: text(c.charSet, length)
        }
        return value
    }

    /** A valid value of [def]. A draw that breaks a rule between components, such as a period that ends before it starts, is redrawn. */
    private fun Random.value(def: AiDefinition): String {
        repeat(1000) {
            val parts = def.components.takeWhile { c -> !c.optional || nextBoolean() }.map { c -> component(c) }
            val value = parts.joinToString("")
            if (Gs1.encode(listOf(def.ai to value), loose).encoded != null) return value
        }
        error("no valid value found for (${def.ai})")
    }

    @Test
    fun `every AI survives encode and parse`() {
        val random = Random(20270101)
        for (def in dictionary.all) repeat(20) {
            val value = random.value(def)
            val encoded = Gs1.encode(listOf(def.ai to value), loose).encoded!!
            for (text in listOf(encoded.raw, encoded.bracketed)) {
                val r = Gs1.parse(text, loose)
                assertTrue(r.isValid, "$text ${r.errors}")
                assertEquals(listOf(def.ai to value), r.elements.map { it.ai to it.raw })
            }
        }
    }

    @Test
    fun `random element strings survive encode and parse`() {
        val random = Random(20270102)
        val defs = dictionary.all.toList()
        repeat(5_000) {
            val pairs = List(random.nextInt(1, 9)) { defs.random(random) }.distinct().map { it.ai to random.value(it) }
            val encoded = Gs1.encode(pairs, loose).encoded!!
            val raw = Gs1.parse(encoded.raw, loose)
            assertTrue(raw.isValid, "${encoded.raw} ${raw.errors}")
            assertTrue(raw.warnings.none { "should be followed by a separator" in it.message }, encoded.raw)
            assertEquals(pairs, raw.elements.map { it.ai to it.raw })
            assertEquals(raw.elements, Gs1.parse(encoded.bracketed, loose).elements)
        }
    }

    @Test
    fun `bad input never throws and every position is inside the scan`() {
        val random = Random(20270103)
        val defs = dictionary.all.toList()
        val prefixes = listOf("", "", "]C1", "]d2", "]E0", "]E4", "]I1", "]Q1", "https://id.gs1.org/", "]Q1https://a.b/01/", "(", "]")
        val alphabet = (0..255).map { it.toChar() } + listOf(Gs1.GS, '(', ')', '\\', '%', '/', '?', '٣', '€', '\uD83D')
        repeat(40_000) { i ->
            val scan = if (i % 2 == 0) {
                prefixes.random(random) + String(CharArray(random.nextInt(0, 40)) { alphabet.random(random) })
            } else {
                // A valid scan with a few characters replaced, removed or repeated gets further into the code.
                val e = Gs1.encode(List(3) { defs.random(random) }.distinct().map { it.ai to random.value(it) }, loose).encoded!!
                val text = StringBuilder(prefixes.random(random) + if (random.nextBoolean()) e.raw else e.bracketed)
                repeat(random.nextInt(1, 4)) {
                    val at = random.nextInt(text.length)
                    when (random.nextInt(3)) {
                        0 -> text[at] = alphabet.random(random)
                        1 -> if (text.length > 1) text.deleteCharAt(at)
                        else -> text.insert(at, text[at])
                    }
                }
                text.toString()
            }
            val r = Gs1.parse(scan, loose.copy(checkAssociations = i % 3 == 0, separator = if (i % 5 == 0) "{GS}" else Gs1.GS.toString()))
            for (issue in r.errors + r.warnings) assertTrue(issue.position in 0..scan.length, "$issue in $scan")
            Gs1.encode(r.elements.map { it.ai to it.raw }, loose)
            toJson(r)
        }
    }
}
