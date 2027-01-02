package io.github.akincenk.gs1

import java.io.PrintStream
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.system.exitProcess

private const val USAGE = """Usage: gs1-parse [options] [DATA ...]

Parses GS1 element strings from GS1-128, GS1 DataMatrix, GS1 QR and DataBar scans,
GS1 Digital Link URIs, and EAN/UPC and ITF-14 scans that start with ]E0, ]E4 or ]I1.
DATA is raw scanner output (GS character as separator, optional ]C1 / ]d2 / ]Q3 / ]e0 prefix)
or the bracketed form "(01)09506000134352(17)261231(10)AB12",
or a URI such as "https://id.gs1.org/01/09506000134352/10/AB12?17=261231".
With no DATA, reads one scan per line from standard input.

Options:
  --json         print one JSON object per scan, or per item with --item
  --csv          print a table for a spreadsheet: one row per element, error and warning
  --item         the scans are the barcodes of one item: check AI pairings over all
                 of them together. In standard input a blank line ends an item.
  --sep S        treat S as the separator, for scanners that do not send GS:
                 a character such as ^ or a marker such as {GS}
  --today DATE   reference date (YYYY-MM-DD) for two-digit years, default today
  --no-associations
                 skip AI pairing rules such as "(02) needs (37)"; use when a scan
                 is only one of several barcodes on the same item
  -h, --help     show this help

Exit status: 0 all scans valid, 1 at least one scan invalid, 2 usage error.
"""

fun main(args: Array<String>) {
    exitProcess(runCli(args.toList(), generateSequence(::readLine), System.out, System.err))
}

/** Runs the command line tool and returns the exit status. Separated from [main] for tests. */
fun runCli(args: List<String>, stdin: Sequence<String>, out: PrintStream, err: PrintStream): Int {
    var json = false
    var csv = false
    var byItem = false
    var options = ParseOptions()
    val inputs = mutableListOf<String>()

    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "-h", "--help" -> {
                out.print(USAGE)
                return 0
            }
            "--json" -> json = true
            "--csv" -> csv = true
            "--item" -> byItem = true
            "--no-associations" -> options = options.copy(checkAssociations = false)
            "--sep", "--today" -> {
                val v = args.getOrNull(++i) ?: return usage(err, "$a needs a value")
                if (a == "--sep") {
                    if (v.isEmpty()) return usage(err, "--sep needs a character or a marker such as {GS}")
                    if (v.all { it.isLetterOrDigit() }) {
                        return usage(err, "--sep \"$v\" would match GS1 data; use a symbol such as ^ or a marker such as {GS}")
                    }
                    options = options.copy(separator = v)
                } else {
                    val d = try {
                        LocalDate.parse(v)
                    } catch (e: DateTimeParseException) {
                        return usage(err, "--today must be YYYY-MM-DD")
                    }
                    options = options.copy(today = d)
                }
            }
            "--" -> {
                inputs += args.drop(i + 1)
                i = args.size
            }
            else -> if (a.startsWith("-") && a.length > 1) return usage(err, "unknown option $a") else inputs += a
        }
        i++
    }

    if (json && csv) return usage(err, "use --json or --csv, not both")
    // A spreadsheet needs UTF-8 whatever the terminal's encoding is, and Excel only expects it after a byte order mark.
    val table = PrintStream(out, true, Charsets.UTF_8)
    if (csv) table.print("\uFEFF" + csvRow(listOfNotNull("item".takeIf { byItem }) + CSV_COLUMNS))
    var scanNumber = 0

    val items = when {
        !byItem -> (if (inputs.isEmpty()) stdin.filter { it.isNotBlank() } else inputs.asSequence()).map { listOf(it) }
        inputs.isEmpty() -> splitItems(stdin)
        else -> sequenceOf(inputs)
    }
    var allValid = true
    items.forEachIndexed { index, scans ->
        val results = Gs1.parseItem(scans, options)
        val valid = results.all { it.isValid }
        allValid = allValid && valid
        if (csv) {
            scans.zip(results).forEach { (scan, result) ->
                scanNumber++
                for (row in csvRows(scan, result)) {
                    table.print(csvRow(listOfNotNull("${index + 1}".takeIf { byItem }, "$scanNumber") + row))
                }
            }
        } else if (json) {
            out.println(if (byItem) results.joinToString(",", "{\"valid\":$valid,\"scans\":[", "]}") { toJson(it) } else toJson(results.single()))
        } else {
            if (index > 0) out.println()
            if (byItem) out.println("item ${index + 1} (scans: ${scans.size}): ${if (valid) "valid" else "INVALID"}")
            scans.zip(results).forEach { (scan, result) -> printText(scan, result, out) }
        }
    }
    return if (allValid) 0 else 1
}

/** Groups lines into items; one or more blank lines end an item. */
private fun splitItems(lines: Sequence<String>): Sequence<List<String>> = sequence {
    var item = mutableListOf<String>()
    for (line in lines) {
        if (line.isNotBlank()) {
            item += line
        } else if (item.isNotEmpty()) {
            yield(item)
            item = mutableListOf()
        }
    }
    if (item.isNotEmpty()) yield(item)
}

private fun usage(err: PrintStream, message: String): Int {
    err.println("gs1-parse: $message")
    err.println("Try gs1-parse --help")
    return 2
}

private fun printText(scan: String, r: Gs1Result, out: PrintStream) {
    out.println("scan: ${visible(scan)}")
    for (e in r.elements) {
        val shown = e.value?.let(::describe) ?: visible(e.raw)
        out.println("  (${e.ai}) ${e.title}: $shown")
        if (e.notChecked.isNotEmpty()) out.println("      not checked: ${e.notChecked.joinToString()}")
    }
    for (w in r.warnings) out.println("  warning at ${w.position}: ${w.message}")
    for (e in r.errors) out.println("  error at ${e.position}: ${e.message}")
    out.println(if (r.isValid) "  valid" else "  INVALID")
}

private fun describe(v: Gs1Value): String = when (v) {
    // Percent-decoded text can hold control characters, which must not reach the terminal.
    is Gs1Value.Text -> visible(v.text)
    is Gs1Value.Date -> if (v.dayOmitted) "${v.date} (no day given, end of month)" else v.date.toString()
    is Gs1Value.DateTime -> v.dateTime.toString()
    is Gs1Value.DateRange -> "${v.start} to ${v.end}"
    is Gs1Value.Count -> v.count.toString()
    is Gs1Value.Decimal -> listOfNotNull(v.value.toPlainString(), v.unit).joinToString(" ")
    is Gs1Value.Money -> "${v.amount.toPlainString()} ${v.currency?.currencyCode ?: v.currencyCode}"
    is Gs1Value.PostalCode -> "${v.postalCode} (country ${v.countryCode})"
    is Gs1Value.PieceOfTotal -> "${v.gtin}, piece ${v.piece} of ${v.total}"
    is Gs1Value.GeoPoint -> "${v.latitude.toPlainString()}, ${v.longitude.toPlainString()}"
}

private val CSV_COLUMNS = listOf("scan", "type", "ai", "title", "raw", "value", "unit", "position", "message", "input")

/** One row per element, error and warning, without the scan number. */
private fun csvRows(scan: String, r: Gs1Result): List<List<String>> {
    val elements = r.elements.map { e ->
        val (value, unit) = when (val v = e.value) {
            null -> "" to ""
            is Gs1Value.Date -> v.date.toString() to ""
            is Gs1Value.Decimal -> v.value.toPlainString() to v.unit.orEmpty()
            is Gs1Value.Money -> v.amount.toPlainString() to (v.currency?.currencyCode ?: v.currencyCode)
            else -> describe(v) to ""
        }
        listOf("element", e.ai, e.title, e.raw, value, unit, "", "", scan)
    }
    fun issue(type: String, i: Gs1Issue) =
        listOf(type, i.ai.orEmpty(), "", "", "", "", i.position.toString(), i.message, scan)
    return elements + r.errors.map { issue("error", it) } + r.warnings.map { issue("warning", it) }
}

private val PLAIN_NUMBER = Regex("-?[0-9]+(\\.[0-9]+)?")

/**
 * Where a cell could start with a formula sign (ASCII or full width): at the start of the field, and after a ";",
 * because Excel splits at ";" instead of "," in countries with a decimal comma.
 */
private val FORMULA_START = Regex("(^|;[\\s\\u00a0\"]*)(?=[=+\\-@\uFF1D\uFF0B\uFF0D\uFF20])")

/** One line as RFC 4180 defines it. A field a spreadsheet would run as a formula gets a leading apostrophe. */
private fun csvRow(fields: List<String>) = fields.joinToString(",", postfix = "\r\n") { field ->
    val text = visible(field)
    val safe = if (PLAIN_NUMBER.matches(text)) text else text.replace(FORMULA_START, "$1'")
    if (safe.any { it in ",\"" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
}

/** Shows control characters, so a GS in the input is visible as <GS>. */
private fun visible(s: String) = buildString {
    for (c in s) when {
        c == Gs1.GS -> append("<GS>")
        c.isISOControl() -> append("<0x%02X>".format(c.code))
        else -> append(c)
    }
}

internal fun toJson(r: Gs1Result): String = buildString {
    append("{\"valid\":").append(r.isValid)
    append(",\"elements\":[")
    r.elements.forEachIndexed { i, e ->
        if (i > 0) append(',')
        append("{\"ai\":").append(str(e.ai))
        append(",\"title\":").append(str(e.title))
        append(",\"raw\":").append(str(e.raw))
        e.value?.let { appendValue(it, e.raw) }
        if (e.notChecked.isNotEmpty()) append(",\"notChecked\":[").append(e.notChecked.joinToString(",") { str(it) }).append(']')
        append('}')
    }
    append("],\"errors\":").append(issues(r.errors))
    append(",\"warnings\":").append(issues(r.warnings))
    append('}')
}

private fun StringBuilder.appendValue(v: Gs1Value, raw: String) {
    when (v) {
        is Gs1Value.Text -> {
            append(",\"type\":\"text\"")
            if (v.text != raw) append(",\"value\":").append(str(v.text))
        }
        is Gs1Value.Date -> append(",\"type\":\"date\",\"value\":").append(str(v.date.toString()))
            .append(",\"dayOmitted\":").append(v.dayOmitted)
        is Gs1Value.DateTime -> append(",\"type\":\"datetime\",\"value\":").append(str(v.dateTime.toString()))
        is Gs1Value.DateRange -> append(",\"type\":\"daterange\",\"start\":").append(str(v.start.toString()))
            .append(",\"end\":").append(str(v.end.toString()))
        is Gs1Value.Count -> append(",\"type\":\"count\",\"value\":").append(v.count)
        // Decimals as strings so trailing zeros and precision survive any JSON reader.
        is Gs1Value.Decimal -> {
            append(",\"type\":\"decimal\",\"value\":").append(str(v.value.toPlainString()))
            v.unit?.let { append(",\"unit\":").append(str(it)) }
        }
        is Gs1Value.Money -> {
            append(",\"type\":\"money\",\"value\":").append(str(v.amount.toPlainString()))
            append(",\"currencyNumeric\":").append(str(v.currencyCode))
            v.currency?.let { append(",\"currency\":").append(str(it.currencyCode)) }
        }
        is Gs1Value.PostalCode -> append(",\"type\":\"postal\",\"countryNumeric\":").append(str(v.countryCode))
            .append(",\"postalCode\":").append(str(v.postalCode))
        is Gs1Value.PieceOfTotal -> append(",\"type\":\"piece\",\"gtin\":").append(str(v.gtin))
            .append(",\"piece\":").append(v.piece).append(",\"total\":").append(v.total)
        is Gs1Value.GeoPoint -> append(",\"type\":\"geo\",\"latitude\":").append(str(v.latitude.toPlainString()))
            .append(",\"longitude\":").append(str(v.longitude.toPlainString()))
    }
}

private fun issues(list: List<Gs1Issue>) = list.joinToString(",", "[", "]") {
    "{\"position\":${it.position},\"ai\":${it.ai?.let(::str) ?: "null"},\"message\":${str(it.message)}}"
}

private fun str(s: String) = buildString {
    append('"')
    for (c in s) when (c) {
        '"' -> append("\\\"")
        '\\' -> append("\\\\")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        // ASCII only, so the output does not depend on the terminal's encoding.
        else -> if (c < ' ' || c > '~') append("\\u%04x".format(c.code)) else append(c)
    }
    append('"')
}
