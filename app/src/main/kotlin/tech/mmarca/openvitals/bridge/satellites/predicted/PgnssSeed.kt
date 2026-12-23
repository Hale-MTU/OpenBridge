package tech.mmarca.openvitals.bridge.satellites.predicted

/** huac's seed.cpp, base64.cpp and bit_reader.cpp: HiEE.dat read as text, its fields as base64, their values as bits. */

private const val FIELD_END_NEXT = "\"},{"
private const val FIELD_END_LAST = "\"}]"
private const val LIST_END = "]}"

/** The seed as text, up to a NUL if one is there. Latin-1 keeps one character per byte. */
internal fun seedText(raw: ByteArray): String {
    val nul = raw.indexOf(0.toByte())
    return String(raw, 0, if (nul >= 0) nul else raw.size, Charsets.ISO_8859_1)
}

internal fun hasSeedList(text: String, startTag: String): Boolean {
    val start = text.indexOf(startTag)
    if (start < 0) return false
    return text.indexOf(LIST_END, start) >= 0
}

internal fun findSeedField(text: String, tag: String): String? {
    val start = text.indexOf(tag)
    if (start < 0) return null
    var end = text.indexOf(FIELD_END_NEXT, start)
    if (end < 0) end = text.indexOf(FIELD_END_LAST, start)
    if (end < 0) return null
    val valueStart = start + tag.length
    if (end < valueStart || end - valueStart >= FIELD_TEXT_LIMIT) return null
    return text.substring(valueStart, end)
}

internal fun decodeSeedField(text: String, tag: String): ByteArray? = findSeedField(text, tag)?.let(::decodeBase64)

private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
private const val INVALID_SEXTET = 0xFF
private const val PADDING = '='

private val SEXTETS = IntArray(256) { INVALID_SEXTET }.also { table -> ALPHABET.forEachIndexed { i, c -> table[c.code] = i } }

private fun sextetOf(c: Char): Int = if (c == PADDING) 0 else SEXTETS[c.code and 0xFF]

/** Base64 as the converter reads it: a character outside the alphabet is not refused. */
internal fun decodeBase64(text: String): ByteArray? {
    if (text.isEmpty() || text.length % 4 != 0) return null
    var length = text.length / 4 * 3
    if (text[text.length - 1] == PADDING) length--
    if (text[text.length - 2] == PADDING) length--
    val out = ByteArray(length)
    var j = 0
    var i = 0
    while (i < text.length) {
        val group = (sextetOf(text[i]) shl 18) + (sextetOf(text[i + 1]) shl 12) + (sextetOf(text[i + 2]) shl 6) + sextetOf(text[i + 3])
        var shift = 16
        while (shift >= 0) {
            if (j < length) out[j++] = (group ushr shift).toByte()
            shift -= 8
        }
        i += 4
    }
    return out
}

/** The seed's bit reader, quirks included: fields are read most significant bit first. */
internal class BitReader(private val data: ByteArray) {
    private var position = 0
    private var available = 0
    private var accumulator = 0L
    var overran = false
        private set

    private fun load(bits: Int) {
        while (available < bits) {
            if (position >= data.size) {
                overran = true
                break
            }
            available = (available + 8) and 0xFF
            accumulator = (accumulator shl 8) or (data[position++].toLong() and 0xFF)
        }
    }

    /** The next [bits] as a signed value. */
    fun readShifted(bits: Int): Long {
        if (bits > 64) return 0
        load(bits)
        val raised = accumulator shl ((64 - available) and 63)
        val value = raised shr ((64 - bits) and 63)
        available = (available - bits) and 0xFF
        return value
    }

    /** The next [bits] as an unsigned value. */
    fun readMasked(bits: Int): Long {
        if (bits > 64) return 0
        load(bits)
        val mask = (1L shl (available and 63)) - 1
        val value = (accumulator and mask) shr ((available - bits) and 63)
        available = (available - bits) and 0xFF
        return value
    }
}
