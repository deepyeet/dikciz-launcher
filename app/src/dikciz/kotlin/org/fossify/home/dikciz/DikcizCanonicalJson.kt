package org.fossify.home.dikciz

import java.math.BigDecimal
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Canonical JSON + configuration revisions (design §3.2, R5/R7).
 *
 * Canonical form: object keys sorted by Unicode code point, arrays in
 * order, strings exact code points (no Unicode normalisation) with
 * minimal escaping, numbers normalised (integral values in integer
 * form, -0.0 -> 0, non-integral in shortest plain decimal), NaN and
 * Infinity rejected. The strict parser rejects duplicate object keys:
 * org.json last-wins is not acceptable for a revision input.
 *
 * Two revisions are defined once here and used everywhere:
 * [structuralRevision] hashes the expanded configuration document with
 * runtime state stripped (script state, HTML-widget state/itemStates)
 * and `selectedPageId` excluded, because page selection is navigation
 * churn, not structure. [fullRevision] includes both. CAS (undo,
 * config replace) uses the structural revision.
 */
internal object DikcizCanonicalJson {
    const val REVISION_PREFIX = "sha256:"
    private const val MAXIMUM_DEPTH = 128

    class CanonicalException(message: String) : IllegalArgumentException(message)

    fun canonicalize(value: Any?): String {
        val out = StringBuilder()
        write(value, out, 0)
        return out.toString()
    }

    /**
     * Lowercase hex, two digits per byte; the one hex encoder
     * for digests and random IDs. Locale.ROOT: a default locale
     * with localized digits must never change a digest.
     */
    fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }

    fun sha256Hex(bytes: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun revisionOf(value: Any?): String =
        REVISION_PREFIX + sha256Hex(canonicalize(value).toByteArray(Charsets.UTF_8))

    /** Deep copy with runtime state stripped and selected page excluded. */
    fun structuralDocument(document: JSONObject): JSONObject {
        val copy = JSONObject(document.toString())
        copy.optJSONArray("scripts")?.let { scripts ->
            for (index in 0 until scripts.length()) {
                scripts.optJSONObject(index)?.put("state", JSONObject())
            }
        }
        val home = copy.optJSONObject("launcher")?.optJSONObject("home")
        home?.remove("selectedPageId")
        home?.optJSONArray("pages")?.let { pages ->
            for (pageIndex in 0 until pages.length()) {
                val widgets = pages.optJSONObject(pageIndex)?.optJSONArray("widgets") ?: continue
                for (widgetIndex in 0 until widgets.length()) {
                    val widget = widgets.optJSONObject(widgetIndex) ?: continue
                    if (widget.has("state")) widget.put("state", JSONObject())
                    if (widget.has("itemStates")) widget.put("itemStates", JSONObject())
                }
            }
        }
        return copy
    }

    fun structuralRevision(document: JSONObject): String =
        revisionOf(structuralDocument(document))

    fun fullRevision(document: JSONObject): String = revisionOf(document)

    fun isRevision(value: String): Boolean =
        value.startsWith(REVISION_PREFIX) && value.length == REVISION_PREFIX.length + 64 &&
            value.drop(REVISION_PREFIX.length).all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * Strict JSON parse: duplicate object keys, trailing content,
     * non-finite numbers and control characters in strings are
     * rejected. Numbers keep full precision as [BigDecimal] so
     * canonicalisation never loses digits an unknown namespace carried.
     */
    fun parseStrict(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value(0)
        parser.skipWhitespace()
        if (!parser.atEnd()) throw CanonicalException("trailing content after JSON value")
        return value
    }

    /** Parse strict JSON and convert to org.json types for document use. */
    fun parseStrictObject(text: String): JSONObject {
        val value = parseStrict(text)
        if (value !is Map<*, *>) throw CanonicalException("JSON value is not an object")
        return toJsonObject(value)
    }

    private fun toJsonValue(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> toJsonObject(value)
        is List<*> -> JSONArray().apply { value.forEach { put(toJsonValue(it)) } }
        is BigDecimal -> value
        else -> value
    }

    private fun toJsonObject(value: Map<*, *>): JSONObject = JSONObject().apply {
        for ((key, entry) in value) put(key as String, toJsonValue(entry))
    }

    private fun write(value: Any?, out: StringBuilder, depth: Int) {
        if (depth > MAXIMUM_DEPTH) throw CanonicalException("JSON nesting too deep")
        when (value) {
            null, JSONObject.NULL -> out.append("null")
            is Boolean -> out.append(value.toString())
            is String -> writeString(value, out)
            is Number -> out.append(normalizeNumber(value))
            is JSONObject -> {
                val keys = value.keys().asSequence().toList().sortedWith(CODE_POINT_ORDER)
                out.append('{')
                keys.forEachIndexed { index, key ->
                    if (index > 0) out.append(',')
                    writeString(key, out)
                    out.append(':')
                    write(value.opt(key), out, depth + 1)
                }
                out.append('}')
            }
            is JSONArray -> {
                out.append('[')
                for (index in 0 until value.length()) {
                    if (index > 0) out.append(',')
                    write(value.opt(index), out, depth + 1)
                }
                out.append(']')
            }
            is Map<*, *> -> {
                val keys = value.keys.map { it as? String ?: throw CanonicalException("non-string key") }
                    .sortedWith(CODE_POINT_ORDER)
                out.append('{')
                keys.forEachIndexed { index, key ->
                    if (index > 0) out.append(',')
                    writeString(key, out)
                    out.append(':')
                    write(value[key], out, depth + 1)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { index, entry ->
                    if (index > 0) out.append(',')
                    write(entry, out, depth + 1)
                }
                out.append(']')
            }
            else -> throw CanonicalException("unsupported JSON value: ${value.javaClass.simpleName}")
        }
    }

    internal fun normalizeNumber(value: Number): String = when (value) {
        is BigDecimal -> normalizeDecimal(value)
        is BigInteger -> value.toString()
        is Double, is Float -> {
            val double = value.toDouble()
            if (!double.isFinite()) throw CanonicalException("non-finite number")
            if (double == 0.0) "0" else normalizeDecimal(BigDecimal.valueOf(double))
        }
        else -> value.toLong().toString()
    }

    private fun normalizeDecimal(value: BigDecimal): String {
        if (value.signum() == 0) return "0"
        val stripped = value.stripTrailingZeros()
        // Plain form can explode for extreme exponents (1e1000000);
        // bound it and fall back to the stripped scientific form, which
        // is still deterministic and injective over distinct values.
        val plainLength = stripped.precision() + kotlin.math.abs(stripped.scale())
        return if (plainLength <= 512) stripped.toPlainString() else stripped.toString()
    }

    private fun writeString(value: String, out: StringBuilder) {
        out.append('"')
        for (character in value) {
            when (character) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (character < ' ') {
                    out.append("\\u%04x".format(Locale.ROOT, character.code))
                } else {
                    out.append(character)
                }
            }
        }
        out.append('"')
    }

    /** Lexicographic order by Unicode code point, not UTF-16 code unit. */
    private val CODE_POINT_ORDER = Comparator<String> { first, second ->
        var firstIndex = 0
        var secondIndex = 0
        var result = 0
        while (result == 0 && firstIndex < first.length && secondIndex < second.length) {
            val firstPoint = Character.codePointAt(first, firstIndex)
            val secondPoint = Character.codePointAt(second, secondIndex)
            result = firstPoint.compareTo(secondPoint)
            firstIndex += Character.charCount(firstPoint)
            secondIndex += Character.charCount(secondPoint)
        }
        if (result != 0) result else (first.length - firstIndex).compareTo(second.length - secondIndex)
    }

    private class Parser(private val text: String) {
        private var position = 0

        fun atEnd(): Boolean = position >= text.length

        fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\n\r") position++
        }

        fun value(depth: Int): Any? {
            if (depth > MAXIMUM_DEPTH) throw CanonicalException("JSON nesting too deep")
            skipWhitespace()
            if (atEnd()) throw CanonicalException("unexpected end of JSON")
            return when (text[position]) {
                '{' -> objectValue(depth)
                '[' -> arrayValue(depth)
                '"' -> stringValue()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> numberValue()
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!text.startsWith(word, position)) throw CanonicalException("invalid literal")
            position += word.length
            return result
        }

        private fun objectValue(depth: Int): Map<String, Any?> {
            position++
            val result = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (!atEnd() && text[position] == '}') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                if (atEnd() || text[position] != '"') throw CanonicalException("object key must be a string")
                val key = stringValue()
                if (result.containsKey(key)) throw CanonicalException("duplicate object key: $key")
                skipWhitespace()
                if (atEnd() || text[position] != ':') throw CanonicalException("expected ':' in object")
                position++
                result[key] = value(depth + 1)
                skipWhitespace()
                if (atEnd()) throw CanonicalException("unterminated object")
                when (text[position]) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return result
                    }
                    else -> throw CanonicalException("expected ',' or '}' in object")
                }
            }
        }

        private fun arrayValue(depth: Int): List<Any?> {
            position++
            val result = mutableListOf<Any?>()
            skipWhitespace()
            if (!atEnd() && text[position] == ']') {
                position++
                return result
            }
            while (true) {
                result += value(depth + 1)
                skipWhitespace()
                if (atEnd()) throw CanonicalException("unterminated array")
                when (text[position]) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return result
                    }
                    else -> throw CanonicalException("expected ',' or ']' in array")
                }
            }
        }

        private fun stringValue(): String {
            position++
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw CanonicalException("unterminated string")
                val character = text[position++]
                when {
                    character == '"' -> return out.toString()
                    character == '\\' -> {
                        if (atEnd()) throw CanonicalException("unterminated escape")
                        when (val escape = text[position++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                val first = hex4()
                                if (Character.isHighSurrogate(first) &&
                                    position + 1 < text.length &&
                                    text[position] == '\\' && text[position + 1] == 'u'
                                ) {
                                    position += 2
                                    val second = hex4()
                                    if (!Character.isLowSurrogate(second)) {
                                        throw CanonicalException("invalid surrogate pair")
                                    }
                                    out.append(first).append(second)
                                } else if (Character.isSurrogate(first)) {
                                    throw CanonicalException("unpaired surrogate")
                                } else {
                                    out.append(first)
                                }
                            }
                            else -> throw CanonicalException("invalid escape: \\$escape")
                        }
                    }
                    character < ' ' -> throw CanonicalException("control character in string")
                    else -> out.append(character)
                }
            }
        }

        private fun hex4(): Char {
            if (position + 4 > text.length) throw CanonicalException("invalid unicode escape")
            val digits = text.substring(position, position + 4)
            val value = digits.toIntOrNull(16) ?: throw CanonicalException("invalid unicode escape")
            position += 4
            return value.toChar()
        }

        private fun numberValue(): BigDecimal {
            val start = position
            if (!atEnd() && text[position] == '-') position++
            if (atEnd() || !text[position].isDigit()) throw CanonicalException("invalid number")
            if (text[position] == '0') {
                position++
            } else {
                while (!atEnd() && text[position].isDigit()) position++
            }
            if (!atEnd() && text[position] == '.') {
                position++
                if (atEnd() || !text[position].isDigit()) throw CanonicalException("invalid number fraction")
                while (!atEnd() && text[position].isDigit()) position++
            }
            if (!atEnd() && (text[position] == 'e' || text[position] == 'E')) {
                position++
                if (!atEnd() && (text[position] == '+' || text[position] == '-')) position++
                if (atEnd() || !text[position].isDigit()) throw CanonicalException("invalid number exponent")
                while (!atEnd() && text[position].isDigit()) position++
            }
            val raw = text.substring(start, position)
            return try {
                BigDecimal(raw)
            } catch (_: NumberFormatException) {
                throw CanonicalException("invalid number: $raw")
            }
        }
    }
}
