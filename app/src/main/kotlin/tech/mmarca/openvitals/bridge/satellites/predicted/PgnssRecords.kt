package tech.mmarca.openvitals.bridge.satellites.predicted

/** huac's ephemeris_encode.cpp: each fitted orbit as the record a watch reads, a block of them per two-hour slot. */

internal const val GPS_RECORD_BYTES = 0x50
internal const val GALILEO_RECORD_BYTES = 0x4c
internal const val BEIDOU_RECORD_BYTES = 0x5c
internal const val QZSS_RECORD_BYTES = 0x4c
internal const val GLONASS_RECORD_BYTES = 0x34

internal const val GPS_BLOCK_BYTES = BLOCK_COUNT_BYTES + 32 * GPS_RECORD_BYTES
internal const val GALILEO_BLOCK_BYTES = 0xab4
internal const val BEIDOU_BLOCK_BYTES = BLOCK_COUNT_BYTES + 63 * BEIDOU_RECORD_BYTES
internal const val QZSS_BLOCK_BYTES = BLOCK_COUNT_BYTES + 10 * QZSS_RECORD_BYTES
internal const val GLONASS_BLOCK_BYTES = BLOCK_COUNT_BYTES + 24 * GLONASS_RECORD_BYTES

internal const val P2_5 = 32.0
internal const val P2_6 = 64.0
internal const val P2_16 = 65536.0
internal const val P2_19 = 524288.0
internal const val P2_29 = 536870912.0
internal const val P2_31 = 2147483648.0
internal const val P2_32 = 4294967296.0
internal const val P2_33 = 8589934592.0
internal const val P2_34 = 17179869184.0
internal const val P2_42 = 4398046511104.0
internal const val P2_43 = 8796093022208.0
internal const val P2_46 = 70368744177664.0
internal const val P2_50 = 1125899906842624.0
internal const val P2_55 = 3.602879701896397e+16
internal const val P2_59 = 5.764607523034235e+17
internal const val BEIDOU_GROUP_DELAY_SCALE = 10000000000.0

internal const val GPS_TOC_UNIT_SECONDS = 16L
internal const val GALILEO_TOE_UNIT_SECONDS = 60L
internal const val BEIDOU_TOE_UNIT_SECONDS = 8L
private const val QZSS_TOE_SHIFT = 4
private const val BEIDOU_IODE_MASK = 0xffc0L
private const val GPS_URE_UNKNOWN = 0xff
private const val HALF = 0.5

private fun scaled(v: Double, scale: Double): Long = roundToInt64(v * scale).toInt().toLong()

private fun scaledAngle(v: Double, scale: Double): Long = roundToInt64((v * scale) / GNSS_PI).toInt().toLong()

private fun inRange(v: Long, low: Long, high: Long): Boolean = v in low..high

private fun in16(v: Long) = inRange(v, -32768, 32767)
private fun in18(v: Long) = inRange(v, -131072, 131071)
private fun in24(v: Long) = inRange(v, -8388608, 8388607)
private fun in14(v: Long) = inRange(v, -8192, 8191)

private fun fitsStandardRanges(o: BroadcastOrbit): Boolean =
    in16(scaledAngle(o.meanMotionDelta, P2_43)) && in24(scaledAngle(o.ascendingNodeRate, P2_43)) &&
        in14(scaledAngle(o.inclinationRate, P2_43)) && in16(scaled(o.cuc, P2_29)) &&
        in16(scaled(o.cus, P2_29)) && in16(scaled(o.crc, P2_5)) &&
        in16(scaled(o.crs, P2_5)) && in16(scaled(o.cic, P2_29)) &&
        in16(scaled(o.cis, P2_29))

private fun fitsBeidouRanges(o: BroadcastOrbit, rsmc: Boolean): Boolean {
    val deltaScale = if (rsmc) P2_42 else P2_43
    return in16(scaledAngle(o.meanMotionDelta, deltaScale)) && in24(scaledAngle(o.ascendingNodeRate, P2_43)) &&
        in14(scaledAngle(o.inclinationRate, P2_43)) && in18(scaled(o.cuc, P2_31)) &&
        in18(scaled(o.cus, P2_31)) && in18(scaled(o.crc, P2_6)) &&
        in18(scaled(o.crs, P2_6)) && in18(scaled(o.cic, P2_31)) &&
        in18(scaled(o.cis, P2_31))
}

/** Where each field of a GPS record sits. */
internal object GpsLayout {
    const val SVID = 0x00
    const val WEEK = 0x02
    const val MEAN_ANOMALY = 0x08
    const val MEAN_MOTION_DELTA = 0x0c
    const val ECCENTRICITY = 0x10
    const val SQRT_A = 0x14
    const val ASCENDING_NODE = 0x18
    const val INCLINATION = 0x1c
    const val PERIGEE = 0x20
    const val ASCENDING_NODE_RATE = 0x24
    const val INCLINATION_RATE = 0x28
    const val CUC = 0x2a
    const val CUS = 0x2c
    const val CRC = 0x2e
    const val CRS = 0x30
    const val CIC = 0x32
    const val CIS = 0x34
    const val GROUP_DELAY = 0x36
    const val CLOCK_BIAS = 0x38
    const val CLOCK_DRIFT = 0x3c
    const val CLOCK_DRIFT_RATE = 0x40
    const val TOC = 0x48
    const val TOE = 0x4a
    const val URE = 0x4d
}

/** Where each field of a Galileo or QZSS record sits. */
internal object GalileoQzssLayout {
    const val SVID = 0x00
    const val TOC = 0x04
    const val CLOCK_DRIFT_RATE = 0x08
    const val CLOCK_DRIFT = 0x0c
    const val CLOCK_BIAS = 0x10
    const val GROUP_DELAY = 0x14
    const val TOE = 0x18
    const val PERIGEE = 0x1c
    const val MEAN_MOTION_DELTA = 0x20
    const val MEAN_ANOMALY = 0x24
    const val ASCENDING_NODE_RATE = 0x28
    const val ECCENTRICITY = 0x2c
    const val INCLINATION_RATE = 0x30
    const val SQRT_A = 0x34
    const val INCLINATION = 0x38
    const val ASCENDING_NODE = 0x3c
    const val CRS = 0x40
    const val CIS = 0x42
    const val CUS = 0x44
    const val CRC = 0x46
    const val CIC = 0x48
    const val CUC = 0x4a
}

/** Where each field of a BeiDou record sits. */
internal object BeidouLayout {
    const val SVID = 0x00
    const val IODE = 0x02
    const val TOC = 0x08
    const val CLOCK_BIAS = 0x0c
    const val CLOCK_DRIFT = 0x10
    const val CLOCK_DRIFT_RATE = 0x14
    const val GROUP_DELAY = 0x16
    const val TOE = 0x1c
    const val SQRT_A = 0x20
    const val ECCENTRICITY = 0x24
    const val PERIGEE = 0x28
    const val MEAN_MOTION_DELTA = 0x2c
    const val MEAN_ANOMALY = 0x30
    const val ASCENDING_NODE = 0x34
    const val ASCENDING_NODE_RATE = 0x38
    const val INCLINATION = 0x3c
    const val INCLINATION_RATE = 0x40
    const val CUC = 0x44
    const val CUS = 0x48
    const val CRC = 0x4c
    const val CRS = 0x50
    const val CIC = 0x54
    const val CIS = 0x58
}

private fun encodeGps(o: BroadcastOrbit, time: Long, svid: Int, r: ByteArray, at: Int) {
    val l = GpsLayout
    r.fill(0, at, at + GPS_RECORD_BYTES)
    r[at + l.SVID] = (svid - 1).toByte()
    putU16(r, at + l.WEEK, time / SECONDS_PER_WEEK)
    putI32(r, at + l.MEAN_ANOMALY, scaledAngle(o.meanAnomaly, P2_31))
    putI16(r, at + l.MEAN_MOTION_DELTA, scaledAngle(o.meanMotionDelta, P2_43))
    putI32(r, at + l.ECCENTRICITY, scaled(o.eccentricity, P2_33))
    putI32(r, at + l.SQRT_A, scaled(o.sqrtA, P2_19))
    putI32(r, at + l.ASCENDING_NODE, scaledAngle(o.ascendingNode, P2_31))
    putI32(r, at + l.INCLINATION, scaledAngle(o.inclination, P2_31))
    putI32(r, at + l.PERIGEE, scaledAngle(o.perigee, P2_31))
    putI32(r, at + l.ASCENDING_NODE_RATE, scaledAngle(o.ascendingNodeRate, P2_43))
    putI16(r, at + l.INCLINATION_RATE, scaledAngle(o.inclinationRate, P2_43))
    putI16(r, at + l.CUC, scaled(o.cuc, P2_29))
    putI16(r, at + l.CUS, scaled(o.cus, P2_29))
    putI16(r, at + l.CRC, scaled(o.crc, P2_5))
    putI16(r, at + l.CRS, scaled(o.crs, P2_5))
    putI16(r, at + l.CIC, scaled(o.cic, P2_29))
    putI16(r, at + l.CIS, scaled(o.cis, P2_29))
    r[at + l.GROUP_DELAY] = scaled(o.groupDelay, P2_31).toByte()
    putI32(r, at + l.CLOCK_BIAS, scaled(o.clockBias, P2_31))
    putI32(r, at + l.CLOCK_DRIFT, scaled(o.clockDrift, P2_43))
    val toc = (time % SECONDS_PER_WEEK / GPS_TOC_UNIT_SECONDS) and 0xFFFF
    putU16(r, at + l.TOC, toc)
    putU16(r, at + l.TOE, toc)
    putI32(r, at + l.CLOCK_DRIFT_RATE, scaled(o.clockDriftRate, P2_55))
    r[at + l.URE] = GPS_URE_UNKNOWN.toByte()
}

private fun encodeKeplerShared(o: BroadcastOrbit, r: ByteArray, at: Int) {
    val k = GalileoQzssLayout
    putI32(r, at + k.PERIGEE, scaledAngle(o.perigee, P2_31))
    putI16(r, at + k.MEAN_MOTION_DELTA, scaledAngle(o.meanMotionDelta, P2_43))
    putI32(r, at + k.MEAN_ANOMALY, scaledAngle(o.meanAnomaly, P2_31))
    putI32(r, at + k.ASCENDING_NODE_RATE, scaledAngle(o.ascendingNodeRate, P2_43))
    putI32(r, at + k.ECCENTRICITY, scaled(o.eccentricity, P2_33))
    putI16(r, at + k.INCLINATION_RATE, scaledAngle(o.inclinationRate, P2_43))
    putI32(r, at + k.SQRT_A, scaled(o.sqrtA, P2_19))
    putI32(r, at + k.INCLINATION, scaledAngle(o.inclination, P2_31))
    putI32(r, at + k.ASCENDING_NODE, scaledAngle(o.ascendingNode, P2_31))
    putI16(r, at + k.CUC, scaled(o.cuc, P2_29))
    putI16(r, at + k.CUS, scaled(o.cus, P2_29))
    putI16(r, at + k.CRC, scaled(o.crc, P2_5))
    putI16(r, at + k.CRS, scaled(o.crs, P2_5))
    putI16(r, at + k.CIC, scaled(o.cic, P2_29))
    putI16(r, at + k.CIS, scaled(o.cis, P2_29))
}

private fun encodeGalileo(o: BroadcastOrbit, time: Long, svid: Int, r: ByteArray, at: Int) {
    val k = GalileoQzssLayout
    r.fill(0, at, at + GALILEO_RECORD_BYTES)
    r[at + k.SVID] = (svid - 1).toByte()
    val toe = (time % SECONDS_PER_WEEK) / GALILEO_TOE_UNIT_SECONDS
    putU32(r, at + k.TOC, toe)
    putU32(r, at + k.TOE, toe)
    putI32(r, at + k.CLOCK_BIAS, scaled(o.clockBias, P2_34))
    putI32(r, at + k.CLOCK_DRIFT, scaled(o.clockDrift, P2_46))
    putI32(r, at + k.CLOCK_DRIFT_RATE, scaled(o.clockDriftRate, P2_59))
    putI16(r, at + k.GROUP_DELAY, scaled(o.groupDelay, P2_32))
    encodeKeplerShared(o, r, at)
}

private fun encodeQzss(o: BroadcastOrbit, time: Long, svid: Int, r: ByteArray, at: Int) {
    val k = GalileoQzssLayout
    r.fill(0, at, at + QZSS_RECORD_BYTES)
    r[at + k.SVID] = (svid - 1).toByte()
    val toe = (time % SECONDS_PER_WEEK shr QZSS_TOE_SHIFT) and 0xFFFF
    putU16(r, at + k.TOC, toe)
    putU16(r, at + k.TOE, toe)
    putI32(r, at + k.CLOCK_BIAS, scaled(o.clockBias, P2_31))
    putI32(r, at + k.CLOCK_DRIFT, scaled(o.clockDrift, P2_43))
    putI32(r, at + k.CLOCK_DRIFT_RATE, scaled(o.clockDriftRate, P2_55))
    r[at + k.GROUP_DELAY] = scaled(o.groupDelay, P2_31).toByte()
    encodeKeplerShared(o, r, at)
}

private fun encodeBeidou(o: BroadcastOrbit, time: Long, svid: Int, rsmc: Boolean, r: ByteArray, at: Int) {
    val b = BeidouLayout
    r.fill(0, at, at + BEIDOU_RECORD_BYTES)
    r[at + b.SVID] = (svid - 1).toByte()
    val toe = time % SECONDS_PER_WEEK / BEIDOU_TOE_UNIT_SECONDS
    putU32(r, at + b.TOC, toe)
    putU32(r, at + b.TOE, toe)
    putU16(r, at + b.IODE, (toe and 0xFFFF) and BEIDOU_IODE_MASK)
    putI32(r, at + b.CLOCK_BIAS, scaled(o.clockBias, P2_33))
    putI32(r, at + b.CLOCK_DRIFT, scaled(o.clockDrift, P2_50))
    putI16(r, at + b.CLOCK_DRIFT_RATE, roundToInt64(o.clockDriftRate * P2_50 * P2_16))
    putI16(r, at + b.GROUP_DELAY, scaled(o.groupDelay, BEIDOU_GROUP_DELAY_SCALE))
    putI32(r, at + b.SQRT_A, scaled(o.sqrtA, P2_19))
    putI32(r, at + b.ECCENTRICITY, scaled(o.eccentricity, P2_33))
    putI32(r, at + b.PERIGEE, scaledAngle(o.perigee, P2_31))
    putI16(r, at + b.MEAN_MOTION_DELTA, scaledAngle(o.meanMotionDelta, if (rsmc) P2_42 else P2_43))
    putI32(r, at + b.MEAN_ANOMALY, scaledAngle(o.meanAnomaly, P2_31))
    putI32(r, at + b.ASCENDING_NODE, scaledAngle(o.ascendingNode, P2_31))
    putI32(r, at + b.ASCENDING_NODE_RATE, scaledAngle(o.ascendingNodeRate, P2_43))
    putI32(r, at + b.INCLINATION, scaledAngle(o.inclination, P2_31))
    putI16(r, at + b.INCLINATION_RATE, scaledAngle(o.inclinationRate, P2_43))
    putI32(r, at + b.CUC, scaled(o.cuc, P2_31))
    putI32(r, at + b.CUS, scaled(o.cus, P2_31))
    putI32(r, at + b.CRC, scaled(o.crc, P2_6))
    putI32(r, at + b.CRS, scaled(o.crs, P2_6))
    putI32(r, at + b.CIC, scaled(o.cic, P2_31))
    putI32(r, at + b.CIS, scaled(o.cis, P2_31))
}

internal fun recordBytes(constellation: Constellation): Int = when (constellation) {
    Constellation.GPS -> GPS_RECORD_BYTES
    Constellation.GALILEO -> GALILEO_RECORD_BYTES
    Constellation.BEIDOU -> BEIDOU_RECORD_BYTES
    Constellation.QZSS -> QZSS_RECORD_BYTES
    Constellation.GLONASS -> 0
}

internal fun blockBytes(constellation: Constellation): Int = when (constellation) {
    Constellation.GPS -> GPS_BLOCK_BYTES
    Constellation.GALILEO -> GALILEO_BLOCK_BYTES
    Constellation.BEIDOU -> BEIDOU_BLOCK_BYTES
    Constellation.QZSS -> QZSS_BLOCK_BYTES
    Constellation.GLONASS -> GLONASS_BLOCK_BYTES
}

private fun weekStart(constellation: Constellation, week: Int): Double =
    if (constellation == Constellation.GPS) week.toDouble() * SECONDS_PER_WEEK.toDouble() else weekSeconds(week).toInt().toDouble()

private fun applyClock(constellation: Constellation, s: FitSession, toe: Long, orbit: BroadcastOrbit) {
    orbit.clockDrift = s.clockDrift
    orbit.clockDriftRate = s.clockDriftRate
    val dt = (toe.toDouble() - weekStart(constellation, s.week)) - s.start.toDouble()
    orbit.clockBias = s.clockBias + orbit.clockDrift * dt + dt * orbit.clockDriftRate * HALF * dt
}

internal fun encodeRecord(constellation: Constellation, orbit: BroadcastOrbit, toe: Long, svid: Int, rsmc: Boolean, r: ByteArray, at: Int): Boolean {
    when (constellation) {
        Constellation.GPS -> encodeGps(orbit, toe, svid, r, at)
        Constellation.GALILEO -> encodeGalileo(orbit, toe, svid, r, at)
        Constellation.BEIDOU -> encodeBeidou(orbit, toe, svid, rsmc, r, at)
        Constellation.QZSS -> encodeQzss(orbit, toe, svid, r, at)
        Constellation.GLONASS -> return false
    }
    return true
}

/** The block for the slot centred on [time]: a count, then one record per satellite whose orbit fits. */
internal fun buildBroadcastBlock(
    constellation: Constellation,
    fits: FitSet,
    time: Long,
    rsmc: Boolean,
    ctx: Context,
    predictions: PredictionSet,
    block: ByteArray,
): Boolean {
    if (!predictSatellites(fits, time, predictions, ctx)) return false
    val count = predictions.count
    if (count == 0 || count > constellation.maxSatellites) return false

    val stride = recordBytes(constellation)
    if (stride == 0) return false
    block[0] = 0
    for (i in 0 until count) {
        val satellite = predictions.slots[i]
        val toe = satellite.samples[REFERENCE_SAMPLE].time
        val orbit = BroadcastOrbit()
        val fit = fits.satellites.firstOrNull { it.svid == satellite.svid }
        if (fit == null && constellation != Constellation.GPS) continue
        if (fit != null) {
            val session = findSession(fit, toe)
            if (session >= 0) applyClock(constellation, fit.sessions[session], toe, orbit)
        }
        orbit.groupDelay = satellite.groupDelay
        if (!fitBroadcastOrbit(constellation, satellite, orbit)) continue
        val inRanges = if (constellation == Constellation.BEIDOU) fitsBeidouRanges(orbit, rsmc) else fitsStandardRanges(orbit)
        if (!inRanges) continue
        val written = block[0].toInt() and 0xFF
        if (!encodeRecord(constellation, orbit, toe, satellite.svid, rsmc, block, BLOCK_COUNT_BYTES + written * stride)) return false
        block[0] = (written + 1).toByte()
    }
    return true
}
