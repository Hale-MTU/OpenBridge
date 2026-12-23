package tech.mmarca.openvitals.bridge.satellites.predicted

/** huac's assist_data.cpp: HW_PGNSS_EXTRA, the seed's UTC, ionosphere, satellite status and almanacs in fixed sections. */

private const val UTC_BYTES = 0x10
private const val ION_BYTES = 8
private const val GLONASS_AUX_BYTES = 0x108
private const val GPS_RTI_BYTES = 0x118
private const val SYSTEM_RTI_BYTES = 0x108
private const val GPS_ALMANAC_BYTES = 0x404
private const val GLONASS_ALMANAC_BYTES = 0x304
private const val GALILEO_ALMANAC_BYTES = 0x320
private const val BEIDOU_ALMANAC_BYTES = 0x8e0
private const val SEED_INFO_BYTES = 0x10

internal const val EXTRA_FILE_BYTES = UTC_BYTES + ION_BYTES + GLONASS_AUX_BYTES + GPS_RTI_BYTES + 3 * SYSTEM_RTI_BYTES +
    GPS_ALMANAC_BYTES + GLONASS_ALMANAC_BYTES + GALILEO_ALMANAC_BYTES + BEIDOU_ALMANAC_BYTES + SEED_INFO_BYTES

private const val UTC_SOURCE_BYTES = 20
private const val ION_SOURCE_BYTES = 8
private const val COUNT_BITS = 8

/** One field: read masked (unsigned) or shifted (signed), [width] bytes written at [at]; width 0 reads and skips. */
private class Field(val masked: Boolean, val bits: Int, val width: Int, val at: Int)

private fun m(bits: Int, width: Int, at: Int) = Field(true, bits, width, at)
private fun s(bits: Int, width: Int, at: Int) = Field(false, bits, width, at)

private val UTC_FIELDS = listOf(s(32, 4, 0), s(32, 4, 4), m(16, 1, 8), m(16, 1, 9), s(16, 1, 10), m(16, 1, 11), s(16, 1, 12), m(16, 1, 13))

private const val AUX_PRESENT_AT = 0
private const val AUX_COUNT_AT = 4
private const val AUX_FIRST_ENTRY = 5
private const val AUX_ENTRY_BYTES = 4
private const val AUX_ENTRY_FLAG_AT = 2
private const val AUX_ENTRY_SOURCE_BYTES = 3
private const val AUX_HEADER_SOURCE_BYTES = 1
private const val AUX_MAX_SATELLITES = 0x40
private val AUX_ENTRY = listOf(m(8, 1, 0), s(8, 1, 3), m(8, 1, 1))

private val GPS_RTI_PRELUDE = listOf(m(16, 0, 0), s(64, 0, 0))
private const val GPS_RTI_COUNT_AT = 16
private const val GPS_RTI_FIRST_ENTRY = 18
private const val GPS_RTI_ENTRY_BYTES = 8
private const val GPS_RTI_ENTRY_SOURCE_BYTES = 7
private const val GPS_RTI_HEADER_SOURCE_BYTES = 11
private const val GPS_RTI_MAX_SATELLITES = 32
private val GPS_RTI_ENTRY = listOf(m(8, 1, 0), m(8, 1, 1), m(16, 2, 2), m(16, 2, 4), m(8, 1, 6))

private const val SYSTEM_RTI_COUNT_AT = 4
private const val SYSTEM_RTI_FIRST_ENTRY = 6
private const val SYSTEM_RTI_ENTRY_BYTES = 4
private const val SYSTEM_RTI_ENTRY_SOURCE_BYTES = 3
private const val SYSTEM_RTI_HEADER_SOURCE_BYTES = 1
private const val SYSTEM_RTI_MAX_SATELLITES = 64
private val SYSTEM_RTI_ENTRY = listOf(m(8, 1, 0), m(16, 2, 2))

private const val ALMANAC_FIRST_ENTRY = 4
private val ALMANAC_HEADER_BYTES = listOf(m(8, 1, 0), m(8, 1, 1), m(8, 1, 2), m(8, 1, 3))

private val GPS_ALMANAC_WEEK = m(16, 1, 0)
private const val GPS_ALMANAC_COUNT_AT = 1
private const val GPS_ALMANAC_ENTRY_BYTES = 32
private const val GPS_ALMANAC_ENTRY_SOURCE_BYTES = 0x1f
private const val GPS_ALMANAC_HEADER_SOURCE_BYTES = 3
private const val GPS_ALMANAC_MAX_SATELLITES = 32
private val GPS_ALMANAC_ENTRY = listOf(
    m(8, 1, 0), m(16, 2, 2), m(16, 1, 4), s(16, 2, 6), s(16, 2, 8), m(16, 1, 10),
    m(32, 4, 12), s(32, 4, 16), s(32, 4, 20), s(32, 4, 24), s(16, 2, 28), s(16, 2, 30),
)

private const val GLONASS_ALMANAC_COUNT_AT = 0
private const val GLONASS_ALMANAC_ENTRY_BYTES = 32
private const val GLONASS_ALMANAC_ENTRY_SOURCE_BYTES = 0x1d
private const val GLONASS_ALMANAC_HEADER_SOURCE_BYTES = 4
private const val GLONASS_ALMANAC_MAX_SATELLITES = 0x18
private val GLONASS_ALMANAC_ENTRY = listOf(
    m(16, 2, 0), m(8, 1, 2), m(8, 1, 3), s(32, 4, 4), m(32, 4, 8), s(32, 4, 12), s(32, 4, 16),
    s(8, 1, 20), m(16, 2, 22), s(16, 2, 26), s(16, 2, 26), m(8, 1, 28), m(8, 1, 29),
)

private const val GALILEO_COUNT_AT = 0
private const val GALILEO_WEEK_AT = 1
private const val GALILEO_LATE_FLAG_AT = 2
private const val GALILEO_LATE_TIME_AT = 4
private const val GALILEO_EARLY_TIME_AT = 6
private const val GALILEO_TRAILER_AT = 7
private const val GALILEO_SECONDS_BITS = 32
private const val GALILEO_TOW_SPLIT_SECONDS = 153_600L
private const val GALILEO_TIME_UNIT_SECONDS = 600L
private const val GALILEO_FIRST_ENTRY = 8
private const val GALILEO_ENTRY_BYTES = 0x16
private const val GALILEO_ALMANAC_ENTRY_SOURCE_BYTES = 0x15
private const val GALILEO_ALMANAC_HEADER_SOURCE_BYTES = 6
private const val GALILEO_ALMANAC_MAX_SATELLITES = 36
private val GALILEO_ALMANAC_ENTRY = listOf(
    m(8, 1, 0), m(16, 2, 2), s(16, 2, 4), s(16, 2, 6), m(8, 1, 8), m(8, 1, 9),
    s(16, 2, 10), s(16, 2, 12), s(16, 2, 14), s(16, 2, 16), s(16, 2, 18), s(16, 2, 20),
)

private const val BEIDOU_ALMANAC_COUNT_AT = 0
private const val BEIDOU_ALMANAC_ENTRY_BYTES = 36
private const val BEIDOU_ALMANAC_ENTRY_SOURCE_BYTES = 0x22
private const val BEIDOU_ALMANAC_HEADER_SOURCE_BYTES = 4
private const val BEIDOU_ALMANAC_MAX_SATELLITES = 63
private val BEIDOU_ALMANAC_ENTRY = listOf(
    m(8, 1, 0), m(8, 1, 1), m(32, 4, 4), m(32, 4, 8), s(32, 4, 12), s(32, 4, 16),
    s(32, 4, 20), s(32, 4, 24), s(16, 2, 28), s(16, 2, 30), s(16, 2, 32), m(16, 2, 34),
)

private const val SEED_INFO_TEXT_LIMIT = 0x1f
private const val SEED_INFO_SOURCE_BYTES = 9
private const val SEED_LEAP_AT = 12

private fun readField(r: BitReader, f: Field): Long = if (f.masked) r.readMasked(f.bits) else r.readShifted(f.bits)

private fun putField(r: BitReader, f: Field, out: ByteArray, base: Int) {
    val v = readField(r, f)
    when (f.width) {
        1 -> out[base + f.at] = v.toByte()
        2 -> putI16(out, base + f.at, v)
        4 -> putI32(out, base + f.at, v)
    }
}

private fun putFields(r: BitReader, fields: List<Field>, out: ByteArray, base: Int) = fields.forEach { putField(r, it, out, base) }

private fun u8(out: ByteArray, at: Int): Int = out[at].toInt() and 0xFF

private fun gpsUtc(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gpsUtc\":\"") ?: return
    if (raw.size != UTC_SOURCE_BYTES) return
    putFields(BitReader(raw), UTC_FIELDS, out, base)
}

private fun gpsIon(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gpsIon\":\"") ?: return
    if (raw.size != ION_SOURCE_BYTES) return
    val r = BitReader(raw)
    for (i in 0 until ION_BYTES) out[base + i] = r.readShifted(8).toByte()
}

private fun glonassAux(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gloAux\":\"") ?: return
    val r = BitReader(raw)
    out[base + AUX_PRESENT_AT] = 1
    val count = r.readMasked(COUNT_BITS)
    out[base + AUX_COUNT_AT] = count.toByte()
    if ((count and 0xFF) * AUX_ENTRY_SOURCE_BYTES + AUX_HEADER_SOURCE_BYTES != raw.size.toLong()) return
    out[base + AUX_COUNT_AT] = (if ((count and 0xFF) <= AUX_MAX_SATELLITES) count else AUX_MAX_SATELLITES.toLong()).toByte()
    for (i in 0 until u8(out, base + AUX_COUNT_AT)) {
        val e = base + AUX_FIRST_ENTRY + i * AUX_ENTRY_BYTES
        putFields(r, AUX_ENTRY, out, e)
        out[e + AUX_ENTRY_FLAG_AT] = 1
    }
}

private fun gpsRti(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gpsRti\":\"") ?: return
    val r = BitReader(raw)
    putFields(r, GPS_RTI_PRELUDE, out, base)
    val count = r.readMasked(COUNT_BITS)
    out[base + GPS_RTI_COUNT_AT] = count.toByte()
    if ((count and 0xFF) * GPS_RTI_ENTRY_SOURCE_BYTES + GPS_RTI_HEADER_SOURCE_BYTES != raw.size.toLong()) return
    out[base + GPS_RTI_COUNT_AT] = minOf((count and 0xFF).toInt(), GPS_RTI_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + GPS_RTI_COUNT_AT)) putFields(r, GPS_RTI_ENTRY, out, base + GPS_RTI_FIRST_ENTRY + i * GPS_RTI_ENTRY_BYTES)
}

private fun systemRti(text: String, tag: String, constellation: Constellation, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, tag) ?: return
    putU32(out, base, constellation.index.toLong())
    val r = BitReader(raw)
    val count = (r.readMasked(COUNT_BITS) and 0xFF).toInt()
    out[base + SYSTEM_RTI_COUNT_AT] = count.toByte()
    if (count * SYSTEM_RTI_ENTRY_SOURCE_BYTES + SYSTEM_RTI_HEADER_SOURCE_BYTES != raw.size) return
    out[base + SYSTEM_RTI_COUNT_AT] = minOf(count, SYSTEM_RTI_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + SYSTEM_RTI_COUNT_AT)) putFields(r, SYSTEM_RTI_ENTRY, out, base + SYSTEM_RTI_FIRST_ENTRY + i * SYSTEM_RTI_ENTRY_BYTES)
}

private fun gpsAlmanac(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gpsAlm\":\"") ?: return
    val r = BitReader(raw)
    putField(r, GPS_ALMANAC_WEEK, out, base)
    val count = r.readMasked(COUNT_BITS)
    out[base + GPS_ALMANAC_COUNT_AT] = count.toByte()
    if ((count and 0xFF) * GPS_ALMANAC_ENTRY_SOURCE_BYTES + GPS_ALMANAC_HEADER_SOURCE_BYTES != raw.size.toLong()) return
    out[base + GPS_ALMANAC_COUNT_AT] = minOf((count and 0xFF).toInt(), GPS_ALMANAC_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + GPS_ALMANAC_COUNT_AT)) putFields(r, GPS_ALMANAC_ENTRY, out, base + ALMANAC_FIRST_ENTRY + i * GPS_ALMANAC_ENTRY_BYTES)
}

private fun glonassAlmanac(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"gloAlm\":\"") ?: return
    val r = BitReader(raw)
    putFields(r, ALMANAC_HEADER_BYTES, out, base)
    val count = u8(out, base + GLONASS_ALMANAC_COUNT_AT)
    if (count * GLONASS_ALMANAC_ENTRY_SOURCE_BYTES + GLONASS_ALMANAC_HEADER_SOURCE_BYTES != raw.size) return
    out[base + GLONASS_ALMANAC_COUNT_AT] = minOf(count, GLONASS_ALMANAC_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + GLONASS_ALMANAC_COUNT_AT)) putFields(r, GLONASS_ALMANAC_ENTRY, out, base + ALMANAC_FIRST_ENTRY + i * GLONASS_ALMANAC_ENTRY_BYTES)
}

private fun galileoAlmanac(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"galAlm\":\"") ?: return
    val r = BitReader(raw)
    out[base + GALILEO_COUNT_AT] = r.readMasked(COUNT_BITS).toByte()
    val seconds = u32(r.readMasked(GALILEO_SECONDS_BITS))
    val tow = seconds % SECONDS_PER_WEEK
    out[base + GALILEO_WEEK_AT] = (seconds / SECONDS_PER_WEEK).toByte()
    val late = tow >= GALILEO_TOW_SPLIT_SECONDS
    out[base + GALILEO_LATE_FLAG_AT] = if (late) 1 else 0
    putU16(out, base + GALILEO_LATE_TIME_AT, if (late) (tow / GALILEO_TIME_UNIT_SECONDS) and 0xFFFF else 0)
    out[base + GALILEO_EARLY_TIME_AT] = if (late) 0 else (tow / GALILEO_TIME_UNIT_SECONDS).toByte()
    out[base + GALILEO_TRAILER_AT] = r.readMasked(COUNT_BITS).toByte()
    val count = u8(out, base + GALILEO_COUNT_AT)
    if (count * GALILEO_ALMANAC_ENTRY_SOURCE_BYTES + GALILEO_ALMANAC_HEADER_SOURCE_BYTES != raw.size) return
    out[base + GALILEO_COUNT_AT] = minOf(count, GALILEO_ALMANAC_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + GALILEO_COUNT_AT)) putFields(r, GALILEO_ALMANAC_ENTRY, out, base + GALILEO_FIRST_ENTRY + i * GALILEO_ENTRY_BYTES)
}

private fun beidouAlmanac(text: String, out: ByteArray, base: Int) {
    val raw = decodeSeedField(text, "\"bdsAlm\":\"") ?: return
    val r = BitReader(raw)
    putFields(r, ALMANAC_HEADER_BYTES, out, base)
    val count = u8(out, base + BEIDOU_ALMANAC_COUNT_AT)
    if (count * BEIDOU_ALMANAC_ENTRY_SOURCE_BYTES + BEIDOU_ALMANAC_HEADER_SOURCE_BYTES != raw.size) return
    out[base + BEIDOU_ALMANAC_COUNT_AT] = minOf(count, BEIDOU_ALMANAC_MAX_SATELLITES).toByte()
    for (i in 0 until u8(out, base + BEIDOU_ALMANAC_COUNT_AT)) putFields(r, BEIDOU_ALMANAC_ENTRY, out, base + ALMANAC_FIRST_ENTRY + i * BEIDOU_ALMANAC_ENTRY_BYTES)
}

private fun readBigEndian32(bytes: ByteArray, at: Int): Long {
    var v = 0L
    for (i in 0 until 4) v = (v shl 8) or (bytes[at + i].toLong() and 0xFF)
    return v
}

private fun seedInfo(text: String, out: ByteArray, base: Int) {
    val field = findSeedField(text, "\"seedInfo\":\"") ?: return
    if (field.length >= SEED_INFO_TEXT_LIMIT) return
    val raw = decodeBase64(field) ?: return
    if (raw.size < SEED_INFO_SOURCE_BYTES) return
    val start = readBigEndian32(raw, 0)
    if (start == 0L) return
    putU32(out, base, start)
    putU32(out, base + 4, readBigEndian32(raw, 4))
    out[base + SEED_LEAP_AT] = raw[8]
}

/** HW_PGNSS_EXTRA: each section where the seed gives it, zeros where it does not. */
internal fun buildAssistFile(text: String): ByteArray {
    val out = ByteArray(EXTRA_FILE_BYTES)
    var p = 0
    gpsUtc(text, out, p)
    p += UTC_BYTES
    gpsIon(text, out, p)
    p += ION_BYTES
    glonassAux(text, out, p)
    p += GLONASS_AUX_BYTES
    gpsRti(text, out, p)
    p += GPS_RTI_BYTES
    systemRti(text, "\"gloRti\":\"", Constellation.GLONASS, out, p)
    p += SYSTEM_RTI_BYTES
    systemRti(text, "\"galRti\":\"", Constellation.GALILEO, out, p)
    p += SYSTEM_RTI_BYTES
    systemRti(text, "\"bdsRti\":\"", Constellation.BEIDOU, out, p)
    p += SYSTEM_RTI_BYTES
    gpsAlmanac(text, out, p)
    p += GPS_ALMANAC_BYTES
    glonassAlmanac(text, out, p)
    p += GLONASS_ALMANAC_BYTES
    galileoAlmanac(text, out, p)
    p += GALILEO_ALMANAC_BYTES
    beidouAlmanac(text, out, p)
    p += BEIDOU_ALMANAC_BYTES
    seedInfo(text, out, p)
    return out
}
