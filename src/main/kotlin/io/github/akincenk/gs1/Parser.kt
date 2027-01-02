package io.github.akincenk.gs1

import java.time.LocalDate

/** One AI and its data, for example (17) 261231. */
data class Gs1Element(
    val ai: String,
    val title: String,
    /** Data exactly as scanned, without the AI. A GTIN from an EAN/UPC barcode is padded to 14 digits. */
    val raw: String,
    /** Typed value, or null when the data failed a check. */
    val value: Gs1Value?,
    /** Dictionary checks this library does not implement yet, e.g. "pieceoftotal". */
    val notChecked: List<String> = emptyList(),
)

/** A problem found in the input. [position] is a 0-based index into the input as given, symbology identifier included. */
data class Gs1Issue(val position: Int, val ai: String?, val message: String)

data class Gs1Result(
    val elements: List<Gs1Element>,
    val errors: List<Gs1Issue>,
    val warnings: List<Gs1Issue>,
) {
    val isValid: Boolean get() = errors.isEmpty()

    /** First element with this AI, or null. */
    operator fun get(ai: String): Gs1Element? = elements.firstOrNull { it.ai == ai }
}

/** The same elements written in three ways by [Gs1.encode]. */
data class Gs1Encoded(
    /** Data for the barcode, with [Gs1.GS] where FNC1 is needed. The FNC1 that starts the symbol is not included. */
    val raw: String,
    /** The form `(01)09506000134352(10)AB12`, with a `(` inside a value written `\(`. */
    val bracketed: String,
    /** The line to print under the barcode: a space between elements and no escapes. */
    val humanReadable: String,
)

/** [encoded] is null when there are [errors]. */
data class Gs1EncodeResult(val encoded: Gs1Encoded?, val errors: List<Gs1Issue>)

data class ParseOptions(
    /** Reference date for two-digit years. */
    val today: LocalDate = LocalDate.now(),
    /**
     * What the scanner sends for FNC1: most send ASCII 29 (GS); some keyboard-wedge setups send a
     * character such as `^` or a text marker such as `{GS}`. Error positions still refer to the input.
     */
    val separator: String = Gs1.GS.toString(),
    val dictionary: Gs1Dictionary = Gs1Dictionary.bundled,
    /**
     * Check the dictionary's AI pairings (`req=`, `ex=`), e.g. (02) needs (37). GS1 applies them to all
     * barcodes on an item together: use [Gs1.parseItem] when you have all of them, and turn this off
     * when a scan is only one of several on the item.
     */
    val checkAssociations: Boolean = true,
)

object Gs1 {
    const val GS: Char = '\u001D'

    /** Characters keyboard-wedge scanners are often set to send for FNC1; none is in a GS1 character set. */
    private val SUBSTITUTE_SEPARATORS = setOf('^', '~', '|', '{')

    /** Symbology identifiers (ISO/IEC 15424) that announce GS1 data. */
    private val GS1_SYMBOLOGY_IDS = setOf("]C1", "]e0", "]d2", "]Q3", "]J1")

    /** EAN-13, UPC-A and UPC-E, EAN-8, and ITF-14: barcodes that hold a GTIN of this many digits and no AI. */
    private val GTIN_SYMBOLOGY_IDS = mapOf("]E0" to 13, "]E4" to 8, "]I1" to 14)

    /** Plain QR Code, Data Matrix and DotCode, the 2D symbols that carry a GS1 Digital Link URI. */
    private val URI_SYMBOLOGY_IDS = setOf("]Q1", "]d1", "]J0")

    /**
     * Parses scanner output such as `]C1` + `0109506000134352` + `17261231` + GS + `10AB12`,
     * the bracketed form `(01)09506000134352(17)261231(10)AB12`,
     * or a GS1 Digital Link URI such as `https://id.gs1.org/01/09506000134352/10/AB12?17=261231`.
     * EAN/UPC and ITF-14 scans with their symbology identifier, such as `]E09506000134352`, give a (01).
     * Never throws for bad input; problems are returned in [Gs1Result.errors].
     */
    fun parse(input: String, options: ParseOptions = ParseOptions()): Gs1Result = parseItem(listOf(input), options).single()

    /**
     * Parses all barcodes of one physical item, for example the SSCC (00) and the content (02) + (37)
     * barcodes of a pallet label, and returns one result per scan, in order. Pairing rules and the rule
     * that an AI has one value apply to the item as a whole (GS1 General Specifications, section 4.13);
     * such an error is listed in the scan that holds the AI it names. The item is valid when every result is.
     */
    fun parseItem(scans: List<String>, options: ParseOptions = ParseOptions()): List<Gs1Result> {
        require(options.separator.isNotEmpty()) { "separator must not be empty" }
        return finish(scans.map { readScan(it, options) }, options)
    }

    /**
     * Writes AI and value pairs, such as `"01" to "09506000134352"`, as an element string, in the order given.
     * The checks are those of [parse]; [ParseOptions.separator] is not used. Never throws for bad input.
     * [Gs1Issue.position] counts from the start of the value of [Gs1Issue.ai].
     */
    fun encode(elements: List<Pair<String, String>>, options: ParseOptions = ParseOptions()): Gs1EncodeResult {
        val errors = mutableListOf<Gs1Issue>()
        if (elements.isEmpty()) errors += Gs1Issue(0, null, "no data")
        val pieces = elements.mapNotNull { (ai, value) ->
            val def = options.dictionary[ai]
            if (def == null) errors += Gs1Issue(0, ai, "unknown AI ($ai)")
            def?.let { Piece(0, it, value, separatorHint = false) }
        }
        val checked = pieces.map { validate(it, options.today, errors) }
        val result = finish(listOf(Scan(pieces, checked, errors, emptyList())), options).single()
        if (!result.isValid) return Gs1EncodeResult(null, result.errors)
        val raw = pieces.withIndex().joinToString("") { (i, p) ->
            p.def.ai + p.raw + if (p.def.predefinedLength || i == pieces.lastIndex) "" else GS
        }
        val encoded = Gs1Encoded(
            raw = raw,
            bracketed = pieces.joinToString("") { "(${it.def.ai})" + it.raw.replace("(", "\\(") },
            humanReadable = pieces.joinToString(" ") { "(${it.def.ai})${it.raw}" },
        )
        return Gs1EncodeResult(encoded, emptyList())
    }

    /** Checks that need all elements of the item, after each scan was read on its own. */
    private fun finish(read: List<Scan>, options: ParseOptions): List<Gs1Result> {
        val pieces = read.flatMap { it.pieces }
        fun report(piece: Piece, message: String) {
            read.first { piece in it.pieces }.errors += Gs1Issue(piece.position, piece.def.ai, message)
        }
        checkDuplicates(pieces, ::report)
        // Pairings only make sense when every element was read; a broken scan already has its error.
        if (options.checkAssociations && read.all { it.errors.isEmpty() }) checkAssociations(pieces, ::report)
        return read.map { it.toResult() }
    }

    /** One scan after splitting and checking each element. Positions refer to the data without prefix and markers. */
    private class Scan(
        val pieces: List<Piece>,
        val elements: List<Gs1Element>,
        val errors: MutableList<Gs1Issue>,
        val warnings: List<Gs1Issue>,
        val prefix: Int = 0,
        /** origin[i] is where character i of the data came from in the input, after a marker is replaced. */
        val origin: IntArray? = null,
    ) {
        fun toResult() = Gs1Result(elements, errors.map { it.toInput() }, warnings.map { it.toInput() })

        private fun Gs1Issue.toInput() = copy(position = prefix + (origin?.getOrNull(position) ?: position))
    }

    private fun readScan(input: String, options: ParseOptions): Scan {
        val errors = mutableListOf<Gs1Issue>()
        val warnings = mutableListOf<Gs1Issue>()

        var data = input.trimEnd('\r', '\n')
        var prefix = 0
        var isUri = DigitalLink.isUri(data)
        var gtinLength: Int? = null
        if (data.startsWith("]")) {
            val id = data.take(3)
            isUri = id in URI_SYMBOLOGY_IDS && DigitalLink.isUri(data.substring(3))
            gtinLength = GTIN_SYMBOLOGY_IDS[id]
            if (id !in GS1_SYMBOLOGY_IDS && gtinLength == null && !isUri) {
                errors += Gs1Issue(0, null, "symbology identifier $id does not mark GS1 data")
                return Scan(emptyList(), emptyList(), errors, warnings)
            }
            data = data.substring(3)
            prefix = 3
        }
        if (data.isEmpty()) {
            errors += Gs1Issue(0, null, "no data")
            return Scan(emptyList(), emptyList(), errors, warnings)
        }

        var origin: IntArray? = null
        val pieces = if (gtinLength != null) {
            listOfNotNull(readGtin(data, gtinLength, options.dictionary, errors))
        } else if (isUri) {
            DigitalLink.split(data, options.dictionary, errors)
        } else if (data.startsWith("(")) {
            splitBracketed(data, options.dictionary, errors)
        } else {
            if (options.separator != GS.toString()) {
                val (replaced, map) = replaceSeparator(data, options.separator)
                data = replaced
                origin = map
            }
            splitRaw(data, options.dictionary, errors, warnings).also { warnSwallowed(it, options, warnings) }
        }

        val elements = pieces.map { validate(it, options.today, errors) }
        return Scan(pieces, elements, errors, warnings, prefix, origin)
    }

    /** The data of an EAN/UPC or ITF-14 barcode as a (01); [validate] tests the check digit. */
    private fun readGtin(data: String, length: Int, dict: Gs1Dictionary, errors: MutableList<Gs1Issue>): Piece? {
        val bad = data.indexOfFirst { it !in '0'..'9' }
        val gtin = data.padStart(14, '0')
        val def = dict["01"]
        val problem = when {
            bad >= 0 -> "character '${printable(data[bad])}' is not allowed in this barcode (digits only)"
            data.length != length -> "this barcode needs $length digits, got ${data.length}"
            else -> Gtin.notATradeItem(gtin)?.let { "$data $it" }
        }
        if (def == null || problem != null) {
            errors += Gs1Issue(maxOf(bad, 0), null, problem ?: "unknown AI (01)")
            return null
        }
        return Piece(0, def, gtin)
    }

    /** Replaces every [marker] with GS; the array maps each output index (and the end) to its input index. */
    private fun replaceSeparator(data: String, marker: String): Pair<String, IntArray> {
        val out = StringBuilder()
        val origin = mutableListOf<Int>()
        var i = 0
        while (i < data.length) {
            if (data.startsWith(marker, i)) {
                out.append(GS)
                origin += i
                i += marker.length
            } else {
                out.append(data[i])
                origin += i
                i++
            }
        }
        origin += data.length
        return out.toString() to origin.toIntArray()
    }

    internal class Piece(
        val position: Int,
        val def: AiDefinition,
        val raw: String,
        /** Position of each character of [raw] (and the end) where escapes make it differ from [position] + index. */
        private val origin: List<Int>? = null,
        /** False when the data did not come from a scanner, so a wrong separator setting cannot explain a bad character. */
        val separatorHint: Boolean = true,
    ) {
        fun positionOf(offset: Int) = origin?.get(offset) ?: (position + offset)

        /** Set by [validate]; stays null when the data failed a check. */
        var value: Gs1Value? = null
    }

    private fun splitRaw(
        data: String,
        dict: Gs1Dictionary,
        errors: MutableList<Gs1Issue>,
        warnings: MutableList<Gs1Issue>,
    ): List<Piece> {
        val pieces = mutableListOf<Piece>()
        var pos = 0
        while (pos < data.length) {
            if (data[pos] == GS) {
                // A separator at the start or after a predefined-length AI is redundant but harmless.
                pos++
                continue
            }
            val def = dict.matchAt(data, pos)
            if (def == null) {
                errors += Gs1Issue(pos, null, "no known AI at \"${data.substring(pos).take(4)}\"")
                return pieces
            }
            val start = pos + def.ai.length
            val fixed = def.fixedLength
            if (fixed != null) {
                val end = minOf(start + fixed, data.length)
                val raw = data.substring(start, end)
                val gs = raw.indexOf(GS)
                if (gs >= 0 || raw.length < fixed) {
                    val got = if (gs >= 0) gs else raw.length
                    errors += Gs1Issue(start, def.ai, "(${def.ai}) needs $fixed characters, got $got")
                    return pieces
                }
                pieces += Piece(start, def, raw)
                pos = end
                if (!def.predefinedLength && pos < data.length && data[pos] != GS) {
                    warnings += Gs1Issue(pos, def.ai, "(${def.ai}) should be followed by a separator (FNC1)")
                }
            } else {
                val gs = data.indexOf(GS, start)
                val end = if (gs < 0) data.length else gs
                pieces += Piece(start, def, data.substring(start, end))
                pos = end
            }
        }
        return pieces
    }

    /**
     * A scanner that drops the separator after a variable-length value glues the next element onto it,
     * e.g. batch "AB12" + best-before "15270115" becomes batch "AB1215270115". The data is still valid,
     * so this only warns when some tail of the value parses on its own as complete, valid elements and
     * the first of them passed a date or check digit test.
     * shortcut: tails that start with a variable-length AI (e.g. "21...") or an unchecked fixed one
     * (e.g. "20", "3103") are skipped, because random batch text matches them too often (about 1 in 40
     * in a test with random batches); a lost separator before such an AI is not reported.
     */
    private fun warnSwallowed(pieces: List<Piece>, options: ParseOptions, warnings: MutableList<Gs1Issue>) {
        for (piece in pieces) {
            if (piece.def.fixedLength != null) continue
            for (k in 1 until piece.raw.length) {
                val tail = piece.raw.substring(k)
                val next = options.dictionary.matchAt(tail, 0) ?: continue
                if (next.fixedLength == null || next.components.none { c -> c.linters.any { it in STRONG_CHECKS } }) continue
                val errors = mutableListOf<Gs1Issue>()
                val found = splitRaw(tail, options.dictionary, errors, mutableListOf())
                val elements = found.map { validate(it, options.today, errors) }
                if (errors.isNotEmpty()) continue
                val shown = elements.joinToString(" ") { "(${it.ai}) ${it.raw}" }
                warnings += Gs1Issue(piece.position + k, piece.def.ai, "(${piece.def.ai}) may contain $shown; was a separator lost?")
                break
            }
        }
    }

    private val STRONG_CHECKS = setOf("csum", "yymmd0", "yymmdd", "yyyymmdd")

    private fun splitBracketed(data: String, dict: Gs1Dictionary, errors: MutableList<Gs1Issue>): List<Piece> {
        val pieces = mutableListOf<Piece>()
        var pos = 0
        while (pos < data.length) {
            val close = data.indexOf(')', pos)
            if (data[pos] != '(' || close < 0) {
                errors += Gs1Issue(pos, null, "expected \"(AI)\" at position $pos")
                return pieces
            }
            val ai = data.substring(pos + 1, close)
            val def = dict[ai]
            if (def == null) {
                errors += Gs1Issue(pos, null, "unknown AI ($ai)")
                return pieces
            }
            // Value runs to the next unescaped "("; "\(" stands for a literal "(".
            val value = StringBuilder()
            val origin = mutableListOf<Int>()
            var i = close + 1
            while (i < data.length && data[i] != '(') {
                origin += i
                if (data[i] == '\\' && i + 1 < data.length && data[i + 1] == '(') i++
                value.append(data[i])
                i++
            }
            origin += i
            pieces += Piece(close + 1, def, value.toString(), origin)
            pos = i
        }
        return pieces
    }

    private fun validate(piece: Piece, today: LocalDate, errors: MutableList<Gs1Issue>): Gs1Element {
        val def = piece.def
        val raw = piece.raw
        val notChecked = mutableListOf<String>()
        val before = errors.size
        fun fail(offset: Int, message: String) {
            errors += Gs1Issue(piece.positionOf(offset), def.ai, "(${def.ai}) $message")
        }

        if (raw.isEmpty()) fail(0, "has no data")
        if (raw.length > def.maxLength) fail(def.maxLength, "is ${raw.length} characters, at most ${def.maxLength} allowed")

        if (raw.isNotEmpty() && def.fixedLength != null && raw.length < def.fixedLength) {
            fail(0, "needs ${def.fixedLength} characters, got ${raw.length}")
        }

        var offset = 0
        for (comp in def.components) {
            if (errors.size > before) break
            if (offset >= raw.length) {
                if (!comp.optional) fail(offset, "is too short")
                break
            }
            val len = if (comp.isFixed) comp.maxLength else minOf(comp.maxLength, raw.length - offset)
            if (offset + len > raw.length) {
                fail(offset, "is too short, characters ${offset + 1}-${offset + len} are incomplete")
                break
            }
            val part = raw.substring(offset, offset + len)
            val bad = part.indexOfFirst { !comp.charSet.accepts(it) }
            if (bad >= 0) {
                val hint = if (piece.separatorHint && part[bad] in SUBSTITUTE_SEPARATORS) {
                    "; if the scanner sends '${part[bad]}' for FNC1, set it as the separator (--sep in the CLI)"
                } else {
                    ""
                }
                fail(offset + bad, "character '${printable(part[bad])}' is not allowed (${describe(comp.charSet)})$hint")
                break
            }
            for (linter in comp.linters) {
                val check = Linters.checks[linter]
                if (check == null) {
                    notChecked += linter
                    continue
                }
                check(part)?.let { fail(offset, it) }
            }
            offset += len
        }

        val value = if (errors.size == before) {
            Values.convert(def, raw, today) { fail(0, it) }.takeIf { errors.size == before }
        } else {
            null
        }
        piece.value = value
        return Gs1Element(def.ai, def.title, raw, value, notChecked)
    }

    private fun checkDuplicates(pieces: List<Piece>, report: (Piece, String) -> Unit) {
        // Data that failed its own check already has an error and says nothing about the other occurrences.
        // Text is compared decoded: "A+B" and "A%20B" are the same address.
        fun Piece.data() = (value as? Gs1Value.Text)?.text ?: raw
        pieces.filter { it.value != null }.groupBy { it.def.ai }.forEach { (ai, same) ->
            same.firstOrNull { it.data() != same[0].data() }
                ?.let { report(it, "($ai) appears more than once with different values") }
        }
    }

    /**
     * Evaluates `req=` and `ex=` attributes as the GS1 Syntax Dictionary defines them: `req=01+21,02` is
     * satisfied by (01) together with (21), or by (02); `ex=01,394n` forbids (01) and any (394n).
     * Each `req=` attribute must hold on its own. `n` in a pattern matches one digit, and an AI never
     * matches itself, so (3940) with ex=394n only conflicts with another (394n).
     */
    private fun checkAssociations(pieces: List<Piece>, report: (Piece, String) -> Unit) {
        val present = pieces.map { it.def.ai }.distinct()
        fun found(pattern: String, self: String) = present.firstOrNull { ai ->
            ai != self && ai.length == pattern.length &&
                pattern.indices.all { pattern[it] == ai[it] || (pattern[it] == 'n' && ai[it].isDigit()) }
        }
        val reportedPairs = mutableSetOf<Set<String>>()
        for (piece in pieces.distinctBy { it.def.ai }) {
            val ai = piece.def.ai
            for (attr in piece.def.attributes) {
                val list = attr.substringAfter('=').split(',')
                if (attr.startsWith("req=")) {
                    val groups = list.map { it.split('+') }
                    if (groups.none { g -> g.all { found(it, ai) != null } }) {
                        val shown = groups.map { g -> g.joinToString("+") { "($it)" } }
                        val needs = if (shown.size == 1) shown[0] else "one of " + shown.joinToString(", ")
                        report(piece, "($ai) needs $needs in the same data")
                    }
                } else if (attr.startsWith("ex=")) {
                    for (pattern in list) {
                        val other = found(pattern, ai) ?: continue
                        if (reportedPairs.add(setOf(ai, other))) {
                            report(piece, "($ai) must not appear together with ($other)")
                        }
                    }
                }
            }
        }
    }

    private fun describe(cs: CharSet) = when (cs) {
        CharSet.N -> "digits only"
        CharSet.X -> "GS1 character set 82"
        CharSet.Y -> "GS1 character set 39"
        CharSet.Z -> "base64url"
    }

    internal fun printable(c: Char) = if (c.isISOControl()) "\\u%04x".format(c.code) else c.toString()
}
