package io.github.akincenk.gs1

/**
 * Splits uncompressed GS1 Digital Link URIs such as `https://id.gs1.org/01/09506000134352/10/AB12?17=280531`
 * into the same pieces as an element string. Follows the GS1 Digital Link Standard: URI Syntax, release 1.7.0;
 * the allowed keys, qualifier orders and query attributes come from the dictionary (`dlpkey`, flag `?`).
 */
internal object DigitalLink {
    private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)
    private const val URI_SYMBOLS = "-._~:/?#[]@!$&'()*+,;=%"
    private const val NOT_IN_HOST = "_~@!$&'()*+,;=%"

    fun isUri(data: String) = SCHEME.containsMatchIn(data)

    /** Part of the URI, from [start] up to [end]. */
    private class Span(val start: Int, val end: Int)

    fun split(uri: String, dict: Gs1Dictionary, errors: MutableList<Gs1Issue>): List<Gs1.Piece> {
        val bad = uri.indexOfFirst { !(it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it in URI_SYMBOLS) }
        if (bad >= 0) {
            errors += Gs1Issue(bad, null, "character '${Gs1.printable(uri[bad])}' must be percent-encoded in a URI")
            return emptyList()
        }
        val hostStart = SCHEME.find(uri)!!.value.length
        val hostEnd = uri.indexOfAny(charArrayOf('/', '?', '#'), hostStart).orEnd(uri.length)
        if (hostStart == hostEnd || uri.substring(hostStart, hostEnd).any { it in NOT_IN_HOST }) {
            errors += Gs1Issue(hostStart, null, "the URI has no valid host name")
            return emptyList()
        }
        val end = uri.indexOf('#', hostEnd).orEnd(uri.length)
        val pathEnd = uri.indexOf('?', hostEnd).orEnd(end).coerceAtMost(end)

        val segments = spans(uri, hostEnd + 1, pathEnd, "/")
        val first = findKey(uri, segments, dict)
        if (first == null) {
            val slash = segments.lastOrNull()?.let { it.start == it.end } == true &&
                findKey(uri, segments.dropLast(1), dict) != null
            errors += if (slash) {
                Gs1Issue(pathEnd - 1, null, "a GS1 Digital Link path must not end with \"/\"")
            } else {
                Gs1Issue(hostEnd, null, "no GS1 Digital Link key such as /01/ in the path (compressed links are not read)")
            }
            return emptyList()
        }

        val pieces = mutableListOf<Gs1.Piece>()
        fun add(def: AiDefinition, value: Span, query: Boolean) {
            if (pieces.any { it.def.ai == def.ai }) {
                errors += Gs1Issue(value.start, def.ai, "(${def.ai}) appears more than once in the URI")
            } else {
                pieces += decode(uri, def, value, query)
            }
        }
        for (i in first until segments.size step 2) add(dict[uri.text(segments[i])]!!, segments[i + 1], query = false)
        val path = pieces.toList()
        // The standard allows both "&" and ";" between parameters.
        for (param in spans(uri, pathEnd + 1, end, "&;")) {
            val eq = uri.indexOf('=', param.start).orEnd(param.end).coerceAtMost(param.end)
            val name = uri.substring(param.start, eq)
            // Other parameters, such as linkType, are not GS1 data.
            if (eq == param.end || !name.all { it in '0'..'9' }) continue
            val def = dict[name]
            if (name.isEmpty()) {
                errors += Gs1Issue(param.start, null, "parameter without a name")
            } else if (def == null) {
                errors += Gs1Issue(param.start, null, "unknown AI ($name); parameter names made of digits are reserved for AIs")
            } else {
                add(def, Span(eq + 1, param.end), query = true)
            }
        }
        checkPlaces(path, pieces.drop(path.size), errors)
        return pieces
    }

    /** Index of the last primary key that is followed only by AI and value pairs; anything before it is a custom path. */
    private fun findKey(uri: String, segments: List<Span>, dict: Gs1Dictionary): Int? {
        var i = segments.size - 2
        while (i >= 0) {
            val def = dict[uri.text(segments[i])] ?: return null
            if (qualifierOrders(def).isNotEmpty()) return i
            i -= 2
        }
        return null
    }

    /** `dlpkey=22,10,21|235` gives [[22, 10, 21], [235]], a bare `dlpkey` gives [[]], any other AI gives []. */
    private fun qualifierOrders(def: AiDefinition): List<List<String>> = def.attributes.flatMap { attr ->
        when {
            attr == "dlpkey" -> listOf(emptyList())
            attr.startsWith("dlpkey=") -> attr.substringAfter('=').split('|').map { it.split(',') }
            else -> emptyList()
        }
    }

    private fun checkPlaces(path: List<Gs1.Piece>, query: List<Gs1.Piece>, errors: MutableList<Gs1Issue>) {
        val key = path.first().def.ai
        val orders = qualifierOrders(path.first().def)
        fun fits(ais: List<String>) = orders.any { order -> order.filter { it in ais } == ais }

        val qualifiers = path.drop(1).map { it.def.ai }
        val wrong = qualifiers.indices.firstOrNull { !fits(qualifiers.take(it + 1)) }
        if (wrong != null) {
            val piece = path[wrong + 1]
            val allowed = orders.filter { it.isNotEmpty() }.joinToString(", or by ") { order -> order.joinToString(", ") { "($it)" } }
            val rule = if (allowed.isEmpty()) "takes no other AI after it" else "can only be followed, in this order, by $allowed"
            errors += Gs1Issue(piece.position, piece.def.ai, "(${piece.def.ai}) is out of place in the path: ($key) $rule")
        }
        for (piece in query) {
            val ai = piece.def.ai
            val inPath = (0..qualifiers.size).any { fits(qualifiers.take(it) + ai + qualifiers.drop(it)) }
            if (inPath) {
                errors += Gs1Issue(piece.position, ai, "($ai) belongs in the path of the URI, not after \"?\"")
            } else if (!piece.def.digitalLinkAttribute) {
                errors += Gs1Issue(piece.position, ai, "($ai) is not allowed after \"?\" in a GS1 Digital Link URI")
            }
        }
    }

    /** Undoes percent encoding. "+" is a space in the query and itself in the path; a "%" without two hex digits stays. */
    private fun decode(uri: String, def: AiDefinition, span: Span, query: Boolean): Gs1.Piece {
        val value = StringBuilder()
        val origin = mutableListOf<Int>()
        var i = span.start
        while (i < span.end) {
            origin += i
            val hex = uri[i] == '%' && i + 2 < span.end && Character.digit(uri[i + 1], 16) >= 0 && Character.digit(uri[i + 2], 16) >= 0
            value.append(
                when {
                    hex -> uri.substring(i + 1, i + 3).toInt(16).toChar()
                    query && uri[i] == '+' -> ' '
                    else -> uri[i]
                },
            )
            i += if (hex) 3 else 1
        }
        origin += i
        return Gs1.Piece(span.start, def, value.toString(), origin, separatorHint = false)
    }

    private fun spans(text: String, start: Int, end: Int, separators: String): List<Span> {
        if (start > end) return emptyList()
        val cuts = (start until end).filter { text[it] in separators }
        return (listOf(start - 1) + cuts).zip(cuts + end) { a, b -> Span(a + 1, b) }
    }

    private fun String.text(span: Span) = substring(span.start, span.end)

    private fun Int.orEnd(end: Int) = if (this < 0) end else this
}
