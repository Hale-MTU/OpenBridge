package tech.mmarca.openvitals.bridge.satellites.predicted

import java.io.ByteArrayOutputStream

/** huac's glonass.cpp: GLONASS as state vectors every fifteen minutes, eight blocks to an indexed slot. */

private const val ACCELERATION_TAG = "\"gloAcc\":\""

private const val ACCELERATION_SATELLITE_LIMIT = 25L
private const val ACCELERATION_SAMPLE_LIMIT = 1000L
private const val INTERVAL_UNIT_SECONDS = 60L
private const val TOE_UNIT_SECONDS = 16.0
private const val ACCELERATION_SCALE = 9.313225746154785e-10

private const val COUNT_BITS = 8
private const val WEEK_BITS = 13
private const val TOD_BITS = 16
private const val INTERVAL_BITS = 6
private const val SVID_BITS = 8
private const val ACCELERATION_BITS = 5

private const val MAX_RECORDS = 24
private const val STEPS_PER_DAY = (SECONDS_PER_DAY / GLONASS_STEP_SECONDS).toInt()
private const val STEPS_PER_SLOT = (SLOT_SECONDS / GLONASS_STEP_SECONDS).toInt()
internal const val GLONASS_SLOT_BYTES = STEPS_PER_SLOT * GLONASS_BLOCK_BYTES
private const val SLOT_TIME_LEAD_SECONDS = SECONDS_PER_HOUR

private const val NANOSECONDS_PER_SECOND = 1_000_000_000.0
private const val KILOMETRE = 1000.0
private const val P2_11 = 2048.0
private const val P2_20 = 1048576.0
private const val P2_30 = 1073741824.0
private const val P2_40 = 1099511627776.0
private const val RECORD_FLAG_SET: Byte = 1

private class AccelerationSample(val time: Long) {
    val value = DoubleArray(AXES)
}

private class AccelerationTrack(val svid: Int, val samples: List<AccelerationSample>)

private class AccelerationModel(val interval: Long, val start: Long, val end: Long) {
    val tracks = ArrayList<AccelerationTrack>()
}

private fun readEpoch(reader: BitReader, leapSeconds: Long): Long {
    val week = u32(reader.readMasked(WEEK_BITS).toInt().toLong())
    val tod = reader.readMasked(TOD_BITS).toDouble()
    return u32(leapSeconds + week * SECONDS_PER_WEEK + truncToUint32(tod * TOE_UNIT_SECONDS))
}

private fun readTrack(reader: BitReader, model: AccelerationModel): Boolean {
    if (model.interval == 0L) return false
    val steps = u32(model.end - model.start) / model.interval
    if (steps > ACCELERATION_SAMPLE_LIMIT) return false
    val svid = (reader.readMasked(SVID_BITS) and 0xFF).toInt()
    val samples = List(steps.toInt()) { i -> AccelerationSample(u32(model.start + model.interval * i)) }
    for (sample in samples) sample.value[0] = reader.readShifted(ACCELERATION_BITS).toDouble() * ACCELERATION_SCALE
    for (axis in 1 until AXES) {
        for (sample in samples) sample.value[axis] = reader.readShifted(ACCELERATION_BITS).toDouble() * ACCELERATION_SCALE
    }
    model.tracks += AccelerationTrack(svid, samples)
    return true
}

private fun decodeAccelerationModel(text: String, ctx: Context): AccelerationModel? {
    val raw = decodeSeedField(text, ACCELERATION_TAG) ?: return null
    val reader = BitReader(raw)
    val count = reader.readMasked(COUNT_BITS)
    if (count >= ACCELERATION_SATELLITE_LIMIT) return null
    val start = readEpoch(reader, ctx.leapSeconds)
    val interval = u32(reader.readMasked(INTERVAL_BITS) * INTERVAL_UNIT_SECONDS)
    val end = readEpoch(reader, ctx.leapSeconds)
    if (start >= end) return null
    val model = AccelerationModel(interval, start, end)
    for (i in 0 until count) {
        if (!readTrack(reader, model)) return null
    }
    return model
}

private fun findAcceleration(model: AccelerationModel, time: Long, svid: Int): AccelerationSample? {
    for (track in model.tracks) {
        if (track.svid != svid) continue
        for (s in track.samples) if (s.time == time) return s
    }
    return null
}

/** Where each field of a GLONASS record sits: three axes of position, velocity and acceleration from 0x10. */
internal object GlonassLayout {
    const val SVID = 0x00
    const val SLOT_OF_DAY = 0x02
    const val CLOCK_BIAS = 0x04
    const val CLOCK_DRIFT = 0x08
    const val FLAG = 0x0c
    val AXIS = intArrayOf(0x10, 0x1c, 0x28)
    const val POSITION = 0x00
    const val VELOCITY = 0x04
    const val ACCELERATION = 0x08
}

private fun encodeGlonass(acc: AccelerationSample, state: OrbitSample, session: FitSession, svid: Int, r: ByteArray, at: Int) =
    encodeGlonassRecord(svid, state.time, state.clockNs, session.clockDrift, state.position, state.velocity, acc.value, r, at)

/**
 * One GLONASS record: [time] in the converter's Moscow-time seconds, [position] and [velocity]
 * in metres, [acceleration] in km/s^2.
 */
internal fun encodeGlonassRecord(
    svid: Int,
    time: Long,
    clockNs: Double,
    clockDrift: Double,
    position: DoubleArray,
    velocity: DoubleArray,
    acceleration: DoubleArray,
    r: ByteArray,
    at: Int,
) {
    val g = GlonassLayout
    r.fill(0, at, at + GLONASS_RECORD_BYTES)
    r[at + g.SVID] = (svid - 1).toByte()
    putU16(r, at + g.SLOT_OF_DAY, (time % SECONDS_PER_DAY) / GLONASS_STEP_SECONDS)
    putI32(r, at + g.CLOCK_BIAS, truncToInt32((clockNs / -NANOSECONDS_PER_SECOND) * P2_30).toLong())
    putI16(r, at + g.CLOCK_DRIFT, truncToInt32((clockDrift / SECONDS_PER_HOUR.toDouble()) * P2_40).toLong())
    r[at + g.FLAG] = RECORD_FLAG_SET
    for (axis in 0 until AXES) {
        val p = at + g.AXIS[axis]
        putI32(r, p + g.POSITION, truncToInt32((position[axis] / KILOMETRE) * P2_11).toLong())
        putI32(r, p + g.VELOCITY, truncToInt32((velocity[axis] / KILOMETRE) * P2_20).toLong())
        r[p + g.ACCELERATION] = truncToInt32(acceleration[axis] * P2_30).toByte()
    }
}

private fun buildGlonassBlock(fits: FitSet, model: AccelerationModel, requested: Long, ctx: Context, block: ByteArray): Boolean {
    if (fits.satellites.size >= PREDICTION_SATELLITE_LIMIT) return false
    block[0] = 0
    val offset = u32(GLONASS_UTC_OFFSET_SECONDS - ctx.leapSeconds)
    val step = if (model.interval != 0L) u32(offset + requested) / model.interval else 0
    val time = u32(step * model.interval - offset)
    val state = OrbitSample()
    for (satellite in fits.satellites) {
        val written = block[0].toInt() and 0xFF
        if (written >= MAX_RECORDS) break
        val session = findSession(satellite, time)
        if (session < 0) continue
        val s = satellite.sessions[session]
        evaluateSession(s, time, state)
        state.clockNs = sessionClockNs(s, time)
        state.time = u32(step * model.interval)
        val acc = findAcceleration(model, time, satellite.svid) ?: continue
        encodeGlonass(acc, state, s, satellite.svid, block, BLOCK_COUNT_BYTES + written * GLONASS_RECORD_BYTES)
        block[0] = (written + 1).toByte()
    }
    return block[0].toInt() != 0
}

/** The GLONASS file for [days] from the slot holding [gpsTime]; its index blank where the seed cannot be read. */
internal fun buildGlonassFile(text: String, gpsTime: Long, days: Int, ctx: Context, indexBytes: Int): ByteArray? {
    val index = ByteArray(indexBytes)
    val data = ByteArrayOutputStream()
    val firstSlot = gpsTime / SLOT_SECONDS * SLOT_SECONDS
    var slot = 0
    val block = ByteArray(GLONASS_BLOCK_BYTES)
    for (day in 0 until days) {
        val dayStart = u32(ctx.leapSeconds + firstSlot + day * SECONDS_PER_DAY)
        val fits = decodeFitSet(text, dayStart, Constellation.GLONASS, ctx) ?: return unfinishedFile(index, data)
        val model = decodeAccelerationModel(text, ctx) ?: return unfinishedFile(index, data)
        var time = dayStart
        for (step in 0 until STEPS_PER_DAY) {
            block.fill(0)
            if (!buildGlonassBlock(fits, model, time, ctx, block)) break
            if ((step + 1) % STEPS_PER_SLOT == 0) {
                val slotTime = u32(dayStart + SLOT_TIME_LEAD_SECONDS + (step / STEPS_PER_SLOT) * SLOT_SECONDS)
                if (!writeIndexSlot(index, slot, slotTime, u32(slot.toLong() * GLONASS_SLOT_BYTES + indexBytes), GLONASS_SLOT_BYTES.toLong())) return null
                slot++
            }
            data.write(block)
            time = u32(time + GLONASS_STEP_SECONDS)
        }
    }
    return index + data.toByteArray()
}

/** A file whose seed could not be read on some day: its blocks kept, its index blank, as the converter leaves it. */
internal fun unfinishedFile(index: ByteArray, data: ByteArrayOutputStream): ByteArray {
    index.fill(0)
    return index + data.toByteArray()
}
