package tech.mmarca.openvitals.bridge.satellites.predicted

/** huac's fit_decode.cpp and orbit_predict.cpp: a system's seed sessions, and positions sampled from them. */

private val NAV_TAGS = mapOf(
    Constellation.GPS to "\"gpsNav\":\"",
    Constellation.GLONASS to "\"gloNav\":\"",
    Constellation.BEIDOU to "\"bdsNav\":\"",
    Constellation.GALILEO to "\"galNav\":\"",
    Constellation.QZSS to "\"qzsNav\":\"",
)

private const val COUNT_BITS = 8
private const val SVID_BITS = 8
private const val SESSION_COUNT_BITS = 6
private const val FIT_TYPE_BITS = 2
private const val SIGNAL_BITS = 8
private const val SATELLITE_TERM_BITS = 16
private const val SATELLITE_TAIL_BITS = 32
private const val WEEK_BITS = 13
private const val HEALTH_BITS = 8
private const val TOE_BITS = 16
private const val CLOCK_BIAS_BITS = 31
private const val CLOCK_DRIFT_BITS = 25

private val TERM_BITS = intArrayOf(38, 38, 37, 37, 36, 34, 33, 32, 30, 29, 27, 25, 23, 22, 20, 19, 17, 16, 14, 13)

private const val TOE_UNIT_SECONDS = 16.0
private const val GROUP_DELAY_SCALE = 2.3283064365386963e-10
private const val CLOCK_BIAS_SCALE = 5.820766091346741e-11
private const val CLOCK_DRIFT_SCALE = 8.881784197001252e-16
private const val TERM_SCALE = 0.0009765625

private const val FIRST_GEO_SVID = 59
private const val LAST_GEO_SVID = 63

private const val NANOSECONDS_PER_SECOND = 1_000_000_000.0
private const val PREDICTION_LEAD_SECONDS = PREDICTION_SPAN_SECONDS / 2

private fun readToe(reader: BitReader, leapSeconds: Long): Long =
    u32(leapSeconds + truncToUint32(reader.readMasked(TOE_BITS).toDouble() * TOE_UNIT_SECONDS))

private fun readTerms(reader: BitReader): DoubleArray =
    DoubleArray(CHEBYSHEV_TERMS) { i -> reader.readShifted(TERM_BITS[i]).toDouble() * TERM_SCALE }

private fun readSession(reader: BitReader, constellation: Constellation, ctx: Context): FitSession {
    val leapSeconds = if (constellation == Constellation.GLONASS) ctx.leapSeconds else 0
    val week = (reader.readMasked(WEEK_BITS) and 0xFFFF).toInt()
    val health = (reader.readMasked(HEALTH_BITS) and 0xFF).toInt()
    val start = readToe(reader, leapSeconds)
    val end = readToe(reader, leapSeconds)
    val clockBias = reader.readShifted(CLOCK_BIAS_BITS).toDouble() * CLOCK_BIAS_SCALE
    val clockDrift = reader.readShifted(CLOCK_DRIFT_BITS).toDouble() * CLOCK_DRIFT_SCALE
    val x = readTerms(reader)
    val y = readTerms(reader)
    val z = readTerms(reader)
    return FitSession(week, health, start, end, clockBias, clockDrift, 0.0, x, y, z)
}

/** Puts [session] in the slot it covers for the day starting [dayStart]; false where it covers none. */
private fun placeSession(dayStart: Long, session: FitSession, satellite: FitSatellite): Boolean {
    val start = u32(session.start + weekSeconds(session.week))
    val slot = when {
        dayStart >= start && dayStart < u32(start + FIT_SPAN_SECONDS) -> 0
        dayStart < start && u32(start - FIT_SPAN_SECONDS) <= dayStart -> 1
        dayStart < u32(start - SECONDS_PER_DAY) || u32(start - FIT_SPAN_SECONDS) <= dayStart -> return false
        else -> 2
    }
    satellite.sessions[slot] = session
    return true
}

/** The satellites of [constellation] with a session for the day starting [dayStart]; null where the field cannot be read. */
internal fun decodeFitSet(text: String, dayStart: Long, constellation: Constellation, ctx: Context): FitSet? {
    val raw = decodeSeedField(text, NAV_TAGS.getValue(constellation)) ?: return null
    val reader = BitReader(raw)
    val count = reader.readMasked(COUNT_BITS)
    if (count < 0 || count > constellation.maxSatellites) return null
    val satellites = ArrayList<FitSatellite>(count.toInt())
    for (i in 0 until count) {
        val svid = (reader.readMasked(SVID_BITS) and 0xFF).toInt()
        val sessions = (reader.readMasked(SESSION_COUNT_BITS) and 0xFF).toInt()
        reader.readMasked(FIT_TYPE_BITS)
        reader.readMasked(SIGNAL_BITS)
        val groupDelay = reader.readShifted(SATELLITE_TERM_BITS).toDouble() * GROUP_DELAY_SCALE
        reader.readShifted(SATELLITE_TERM_BITS)
        reader.readShifted(SATELLITE_TERM_BITS)
        reader.readMasked(SATELLITE_TERM_BITS)
        reader.readMasked(SATELLITE_TAIL_BITS)
        val satellite = FitSatellite(svid, groupDelay)
        var usable = false
        repeat(sessions) {
            if (placeSession(dayStart, readSession(reader, constellation, ctx), satellite)) usable = true
        }
        if (usable) satellites += satellite
    }
    return FitSet(constellation, satellites)
}

/** The session of [satellite] covering [time], or -1. */
internal fun findSession(satellite: FitSatellite, time: Long): Int {
    val geo = satellite.svid in FIRST_GEO_SVID..LAST_GEO_SVID
    for (i in 0 until FIT_SESSIONS) {
        val s = satellite.sessions[i]
        if (!geo && s.health != 0) continue
        if (u32(weekSeconds(s.week) + s.start) > time) continue
        val endWeek = (if (s.start >= s.end) s.week + 1 else s.week) and 0xFFFF
        if (u32(weekSeconds(endWeek) + s.end) > time) return i
    }
    return -1
}

private fun sumOfProducts(a: DoubleArray, b: DoubleArray): Double {
    var sum = 0.0
    for (i in 0 until CHEBYSHEV_TERMS) sum += a[i] * b[i]
    return sum
}

/** Position, velocity and acceleration of [session] at [time], written into [out]; nothing where the session spans no time. */
internal fun evaluateSession(session: FitSession, time: Long, out: OrbitSample) {
    val t0 = session.week.toDouble() * SECONDS_PER_WEEK.toDouble() + session.start.toDouble()
    var t1 = session.week.toDouble() * SECONDS_PER_WEEK.toDouble() + session.end.toDouble()
    if (session.end < session.start) t1 += SECONDS_PER_WEEK.toDouble()
    val span = t1 - t0
    if (span == 0.0) return

    val x = 2.0 * (time.toDouble() - t0) / span - 1.0
    val value = DoubleArray(CHEBYSHEV_TERMS)
    val slope = DoubleArray(CHEBYSHEV_TERMS)
    val curve = DoubleArray(CHEBYSHEV_TERMS)
    value[0] = 1.0
    value[1] = x
    slope[1] = 1.0
    for (n in 1 until CHEBYSHEV_TERMS - 1) {
        value[n + 1] = 2.0 * x * value[n] - value[n - 1]
        slope[n + 1] = 2.0 * value[n] + 2.0 * x * slope[n] - slope[n - 1]
        curve[n + 1] = 4.0 * slope[n] + 2.0 * x * curve[n] - curve[n - 1]
    }

    val axes = arrayOf(session.x, session.y, session.z)
    val fitSpan = FIT_SPAN_SECONDS.toDouble()
    for (a in 0 until AXES) out.position[a] = sumOfProducts(value, axes[a])
    for (a in 0 until AXES) out.velocity[a] = (2.0 * sumOfProducts(slope, axes[a])) / fitSpan
    for (a in 0 until AXES) out.acceleration[a] = ((sumOfProducts(curve, axes[a]) * 4.0) / fitSpan) / fitSpan
}

internal fun sessionClockNs(session: FitSession, time: Long): Double {
    val week = session.week.toDouble()
    val toe = session.start.toDouble()
    val dt = (time.toDouble() - week * SECONDS_PER_WEEK.toDouble()) - toe
    return (session.clockBias + session.clockDrift * dt + dt * session.clockDriftRate * dt) * NANOSECONDS_PER_SECOND
}

internal fun systemTime(constellation: Constellation, gpsTime: Long, ctx: Context): Long = when (constellation) {
    Constellation.GLONASS -> u32(gpsTime - ctx.leapSeconds + GLONASS_UTC_OFFSET_SECONDS)
    Constellation.BEIDOU -> u32(gpsTime - BDT_OFFSET_SECONDS)
    else -> gpsTime
}

/** Each satellite of [fits] sampled every five minutes for two hours either side of [time], into [out]. */
internal fun predictSatellites(fits: FitSet, time: Long, out: PredictionSet, ctx: Context): Boolean {
    for (i in 0 until out.touched) out.slots[i].reset()
    out.count = 0
    out.touched = 0

    if (time < PREDICTION_LEAD_SECONDS) return false
    if (fits.satellites.size >= PREDICTION_SATELLITE_LIMIT || fits.satellites.size > out.slots.size) return false

    val first = u32(time - PREDICTION_LEAD_SECONDS)
    for (satellite in fits.satellites) {
        val slot = out.slots[out.count]
        out.touched = maxOf(out.touched, out.count + 1)
        var t = first
        var complete = true
        for (j in 0 until PREDICTION_SAMPLES) {
            val session = findSession(satellite, t)
            if (session < 0) {
                complete = false
                break
            }
            val s = satellite.sessions[session]
            val sample = slot.samples[j]
            evaluateSession(s, t, sample)
            sample.clockNs = sessionClockNs(s, t)
            sample.time = systemTime(fits.constellation, t, ctx)
            t = u32(t + PREDICTION_STEP_SECONDS)
        }
        if (!complete) continue
        slot.svid = satellite.svid
        slot.sampleCount = PREDICTION_SAMPLES
        slot.groupDelay = satellite.groupDelay
        out.count++
    }
    return true
}
