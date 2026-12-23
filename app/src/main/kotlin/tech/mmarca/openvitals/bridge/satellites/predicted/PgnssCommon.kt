package tech.mmarca.openvitals.bridge.satellites.predicted

/*
 * Huawei's predicted orbits (HW_PGNSS_*), made from Huawei's HiEE.dat as Huawei Health makes them
 * for a watch. Ported from huac's converter (codeberg.org/Me7c7/huac, devices/huawei/src/gnss,
 * AGPL-3.0, commit 2a0ee41): each file here answers one of its sources, in the same order and
 * with the same arithmetic, so the bytes come out the same. Where the C++ counts in unsigned 32
 * bits, a Long kept to 32 bits ([u32]) stands in for it; trigonometry is StrictMath's, so a test
 * on the computer and the phone agree.
 */

internal const val GNSS_PI = 3.141592653589793
internal const val TWO_PI = 2.0 * GNSS_PI

internal const val UNIX_TO_GPS_EPOCH_SECONDS = 315_964_800L
internal const val GPS_LEAP_SECONDS = 18L

internal const val SECONDS_PER_HOUR = 3_600L
internal const val SECONDS_PER_DAY = 86_400L
internal const val SECONDS_PER_WEEK = 604_800L
internal const val SLOT_SECONDS = 7_200L
internal const val SLOTS_PER_DAY = 12
internal const val BDT_OFFSET_SECONDS = 14L
internal const val GLONASS_STEP_SECONDS = 900L
internal const val GLONASS_UTC_OFFSET_SECONDS = 10_800L
internal const val FIT_SPAN_SECONDS = 43_200L
internal const val PREDICTION_SPAN_SECONDS = 14_400L
internal const val PREDICTION_STEP_SECONDS = 300L
internal const val PREDICTION_SAMPLES = (PREDICTION_SPAN_SECONDS / PREDICTION_STEP_SECONDS + 1).toInt()
internal const val REFERENCE_SAMPLE = 24

internal const val INDEX_SLOT_BYTES = 12
internal const val FIELD_TEXT_LIMIT = 0x32000

internal const val FIT_SESSIONS = 3
internal const val CHEBYSHEV_TERMS = 20
internal const val MAX_PREDICTED_SATELLITES = 64
internal const val PREDICTION_SATELLITE_LIMIT = 65

internal const val BLOCK_COUNT_BYTES = 4
internal const val AXES = 3

/** The five systems, numbered as the files number them. */
internal enum class Constellation(val index: Int, val maxSatellites: Int) {
    GPS(0, 32),
    GLONASS(1, 24),
    BEIDOU(2, 63),
    GALILEO(3, 36),
    QZSS(4, 10),
}

/** One fitted session of a satellite's seed orbit: Chebyshev terms per axis over twelve hours. */
internal class FitSession(
    val week: Int = 0,
    val health: Int = 0,
    val start: Long = 0,
    val end: Long = 0,
    val clockBias: Double = 0.0,
    val clockDrift: Double = 0.0,
    val clockDriftRate: Double = 0.0,
    val x: DoubleArray = DoubleArray(CHEBYSHEV_TERMS),
    val y: DoubleArray = DoubleArray(CHEBYSHEV_TERMS),
    val z: DoubleArray = DoubleArray(CHEBYSHEV_TERMS),
)

internal class FitSatellite(val svid: Int, val groupDelay: Double) {
    val sessions: Array<FitSession> = Array(FIT_SESSIONS) { EMPTY_SESSION }
}

internal val EMPTY_SESSION = FitSession()

internal class FitSet(val constellation: Constellation, val satellites: List<FitSatellite>)

/** A satellite's state at one time; the buffers are reused, as the C++ reuses its structs. */
internal class OrbitSample {
    var time: Long = 0
    val position = DoubleArray(AXES)
    val velocity = DoubleArray(AXES)
    val acceleration = DoubleArray(AXES)
    var clockNs = 0.0

    fun reset() {
        time = 0
        position.fill(0.0)
        velocity.fill(0.0)
        acceleration.fill(0.0)
        clockNs = 0.0
    }
}

internal class PredictedSatellite {
    var svid = 0
    var sampleCount = 0
    var groupDelay = 0.0
    val samples = Array(PREDICTION_SAMPLES) { OrbitSample() }

    fun reset() {
        svid = 0
        sampleCount = 0
        groupDelay = 0.0
        samples.forEach(OrbitSample::reset)
    }
}

internal class PredictionSet {
    val slots = Array(MAX_PREDICTED_SATELLITES) { PredictedSatellite() }
    var count = 0
    var touched = 0
}

/** A broadcast-style Keplerian orbit, as the records carry it. */
internal class BroadcastOrbit {
    var clockBias = 0.0
    var clockDrift = 0.0
    var clockDriftRate = 0.0
    var groupDelay = 0.0
    var sqrtA = 0.0
    var eccentricity = 0.0
    var inclination = 0.0
    var ascendingNode = 0.0
    var perigee = 0.0
    var meanAnomaly = 0.0
    var meanMotionDelta = 0.0
    var ascendingNodeRate = 0.0
    var inclinationRate = 0.0
    var cuc = 0.0
    var cus = 0.0
    var cic = 0.0
    var cis = 0.0
    var crc = 0.0
    var crs = 0.0
}

/** The seed's leap seconds: the converter leaves them at 0, so GLONASS's times stay in UTC. */
internal class Context(val leapSeconds: Long = 0)

/** An unsigned 32-bit value, wrapped as the C++ wraps it. */
internal fun u32(value: Long): Long = value and 0xFFFF_FFFFL

internal fun gpsTimeAt(unixTime: Long): Long = u32(unixTime - (UNIX_TO_GPS_EPOCH_SECONDS - GPS_LEAP_SECONDS))

internal fun weekSeconds(week: Int): Long = u32(week.toLong() * SECONDS_PER_WEEK)

internal fun putU16(bytes: ByteArray, at: Int, value: Long) {
    bytes[at] = value.toByte()
    bytes[at + 1] = (value shr 8).toByte()
}

internal fun putU32(bytes: ByteArray, at: Int, value: Long) {
    bytes[at] = value.toByte()
    bytes[at + 1] = (value shr 8).toByte()
    bytes[at + 2] = (value shr 16).toByte()
    bytes[at + 3] = (value shr 24).toByte()
}

internal fun putI16(bytes: ByteArray, at: Int, value: Long) = putU16(bytes, at, value)

internal fun putI32(bytes: ByteArray, at: Int, value: Long) = putU32(bytes, at, value)

private const val INT64_UPPER_BOUND = 9.223372036854775807E18
private const val INT64_LOWER_BOUND = -9.223372036854775807E18
private const val INT32_UPPER_BOUND = 2_147_483_648.0
private const val INT32_LOWER_BOUND = -2_147_483_649.0
private const val UINT32_UPPER_BOUND = 4_294_967_296.0
private const val UINT32_LOWER_BOUND = -1.0

/** C's llround: to the nearest integer, halves away from zero. */
internal fun llround(value: Double): Long {
    val whole = if (value < 0) StrictMath.ceil(value) else StrictMath.floor(value)
    val rest = value - whole
    return when {
        rest >= 0.5 -> whole.toLong() + 1
        rest <= -0.5 -> whole.toLong() - 1
        else -> whole.toLong()
    }
}

internal fun roundToInt64(value: Double): Long = when {
    value.isNaN() -> 0
    value >= INT64_UPPER_BOUND -> Long.MAX_VALUE
    value <= INT64_LOWER_BOUND -> Long.MIN_VALUE
    else -> llround(value)
}

internal fun truncToInt32(value: Double): Int = when {
    value.isNaN() -> 0
    value >= INT32_UPPER_BOUND -> Int.MAX_VALUE
    value <= INT32_LOWER_BOUND -> Int.MIN_VALUE
    else -> value.toInt()
}

internal fun truncToUint32(value: Double): Long = when {
    value.isNaN() || value <= UINT32_LOWER_BOUND -> 0
    value >= UINT32_UPPER_BOUND -> 0xFFFF_FFFFL
    else -> value.toLong()
}

/** A file's index: (time, offset, size) per two-hour slot, ahead of the blocks it points at. */
internal fun writeIndexSlot(index: ByteArray, slot: Int, time: Long, offset: Long, size: Long): Boolean {
    val at = slot * INDEX_SLOT_BYTES
    if (at + INDEX_SLOT_BYTES > index.size) return false
    putU32(index, at, time)
    putU32(index, at + 4, offset)
    putU32(index, at + 8, size)
    return true
}
