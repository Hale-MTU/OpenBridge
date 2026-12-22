package tech.mmarca.openvitals.bridge.satellites

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs

/** One broadcast ephemeris of one satellite, as a RINEX navigation file gives it. */
internal class Navigation(
    val system: GnssSystem,
    val svid: Int,
    /** GPS time of its epoch (BeiDou's moved to GPS time, GLONASS's from UTC). */
    val epoch: Double,
    /** Its epoch as written, in its system's own time, counted from the GPS epoch's date. */
    val systemEpoch: Double,
    val values: Map<String, Double>,
) {
    var unhealthyCopy: Boolean = false

    fun get(key: String): Double = values[key] ?: throw IllegalStateException("${system.code}$svid misses $key")

    val healthy: Boolean
        get() = !unhealthyCopy && values[healthField(system)] == 0.0

    /** The ephemeris' reference time, GPS seconds: GLONASS's is its epoch, the others' the time of week nearest the epoch. */
    fun toe(): Double {
        if (system == GnssSystem.GLONASS) return epoch
        val delta = (get("toe") - systemEpoch.mod(WEEK) + HALF_WEEK).mod(WEEK) - HALF_WEEK
        return epoch + delta
    }

    /** The values, with the angles RINEX gives in radians as RTCM wants them, in semicircles. */
    fun semicircleFields(): MutableMap<String, Double> =
        values.toMutableMap().also { fields -> for (key in ANGLES) fields[key]?.let { fields[key] = it / PI } }

    companion object {
        private const val WEEK = 604_800.0
        private const val HALF_WEEK = 302_400.0
        private val ANGLES = listOf("idot", "delta_n", "m0", "omega0", "i0", "omega", "omegadot")

        fun healthField(system: GnssSystem): String = when (system) {
            GnssSystem.GLONASS -> "health"
            GnssSystem.BEIDOU -> "sath1"
            else -> "sv_health"
        }
    }
}

/** The GPS ionosphere's Klobuchar coefficients, and when they were given. */
internal class Klobuchar(val time: Double, val alpha: DoubleArray, val beta: DoubleArray)

/**
 * The broadcast ephemerides of RINEX 3 or 4 navigation files, by satellite, for GPS, GLONASS,
 * Galileo, BeiDou and QZSS; a record given twice for an epoch keeps the later copy, and an epoch
 * any copy of which is unhealthy is unhealthy. Ported from weinav-forge (AGPL-3.0).
 */
internal class Broadcast {
    val records: MutableMap<Pair<GnssSystem, Int>, MutableList<Navigation>> = HashMap()
    var klobuchar: Klobuchar? = null
        private set

    fun add(text: String) {
        val lines = text.lines()
        val version = number(lines.firstOrNull()?.take(9) ?: error("empty RINEX"))
        require(version >= 3.0 && version < 5.0) { "RINEX version must be 3 or 4" }
        val end = lines.indexOfFirst { it.drop(60).trim() == "END OF HEADER" }
        require(end >= 0) { "missing RINEX header terminator" }
        var alpha: DoubleArray? = null
        var beta: DoubleArray? = null
        for (line in lines.subList(0, end)) {
            if (line.drop(60).trim() != "IONOSPHERIC CORR") continue
            val values = DoubleArray(4) { number(line.substring(5 + it * 12, 17 + it * 12)) }
            when (line.take(4).trim()) {
                "GPSA" -> alpha = values
                "GPSB" -> beta = values
            }
        }
        var index = end + 1
        var wanted = true
        var parsed = 0
        var firstEpoch = Double.POSITIVE_INFINITY
        while (index < lines.size) {
            val line = lines[index]
            if (line.startsWith(">")) {
                val parts = line.drop(1).trim().split(Regex("\\s+"))
                if (parts.getOrNull(0) == "ION" && parts.getOrNull(1)?.startsWith("G") == true && parts.getOrNull(2) == "LNAV") {
                    update(klobucharRecord(lines.subList(index + 1, index + 4)))
                    wanted = false
                    index += 4
                    continue
                }
                wanted = parts.getOrNull(0) == "EPH" && parts.getOrNull(2) in RECORD_KINDS
                index++
                continue
            }
            val system = line.firstOrNull()?.let(GnssSystem::of)
            if (!wanted || line.isBlank() || system == null) {
                index++
                continue
            }
            val svid = line.substring(1, 3).trim().toInt()
            require(svid in 1..99) { "invalid RINEX satellite" }
            val unix = calendar(line.substring(4, 23))
            val systemEpoch = (unix - GnssTime.GPS_EPOCH_UNIX).toDouble()
            val epoch = when (system) {
                GnssSystem.GLONASS -> GnssTime.gps(unix).toDouble()
                GnssSystem.BEIDOU -> systemEpoch + BEIDOU_LAG
                else -> systemEpoch
            }
            val values = arrayOfNulls<Double>(MAX_FIELDS)
            for (i in 0 until 3) values[i] = number(line.substring(23 + i * 19, 42 + i * 19))
            index++
            val maxLines = if (system == GnssSystem.GLONASS) 4 else 7
            var body = 0
            while (body < maxLines && index < lines.size && lines[index].startsWith("    ")) {
                val orbit = lines[index]
                for (i in 0 until 4) {
                    val field = orbit.substring(minOf(orbit.length, 4 + i * 19), minOf(orbit.length, 23 + i * 19)).trim()
                    values[3 + body * 4 + i] = if (field.isEmpty()) null else number(field)
                }
                body++
                index++
            }
            require(body >= if (system == GnssSystem.GLONASS) 3 else 7) { "truncated RINEX orbit" }
            val names = RinexFields.of(system)
            val fields = names.mapIndexedNotNull { i, name -> values.getOrNull(i)?.let { name to it } }.toMap()
            val navigation = Navigation(system, svid, epoch, systemEpoch, fields)
            firstEpoch = minOf(firstEpoch, epoch)
            val kept = records.getOrPut(system to svid) { ArrayList() }
            navigation.unhealthyCopy = kept.any { it.epoch == epoch && !it.healthy }
            val unhealthy = !navigation.healthy
            kept.filter { it.epoch == epoch }.forEach { it.unhealthyCopy = it.unhealthyCopy || unhealthy }
            val same = kept.indexOfFirst { it.epoch == epoch && it.values["data_sources"] == navigation.values["data_sources"] }
            if (same >= 0) kept[same] = navigation else kept += navigation
            parsed++
        }
        require(parsed > 0) { "RINEX has no supported navigation records" }
        val a = alpha
        val b = beta
        if (a != null && b != null) update(Klobuchar(firstEpoch, a, b))
        records.values.forEach { list -> list.sortBy { it.epoch } }
    }

    /** The healthy-or-not record of a satellite whose reference time is nearest [time], within two hours; Galileo's from F/NAV. */
    fun nearestToe(system: GnssSystem, svid: Int, time: Double): Navigation? =
        records[system to svid].orEmpty()
            .filter { carriesFnav(system, it) }
            .mapNotNull { record -> runCatching { record to abs(record.toe() - time) }.getOrNull() }
            .filter { it.second <= FRESH_WINDOW }
            .minByOrNull { it.second }?.first

    private fun update(candidate: Klobuchar) {
        val current = klobuchar
        if (current == null || candidate.time >= current.time) klobuchar = candidate
    }

    private fun klobucharRecord(block: List<String>): Klobuchar {
        val time = (calendar(block[0].substring(4, 23)) - GnssTime.GPS_EPOCH_UNIX).toDouble()
        fun field(line: String, i: Int) = number(line.substring(4 + i * 19, 23 + i * 19))
        return Klobuchar(
            time,
            doubleArrayOf(field(block[0], 1), field(block[0], 2), field(block[0], 3), field(block[1], 0)),
            doubleArrayOf(field(block[1], 1), field(block[1], 2), field(block[1], 3), field(block[2], 0)),
        )
    }

    companion object {
        private const val MAX_FIELDS = 31
        private const val BEIDOU_LAG = 14.0
        private const val FRESH_WINDOW = 7_200.0
        private val RECORD_KINDS = setOf("LNAV", "FDMA", "INAV", "FNAV", "D1", "D2")

        private fun carriesFnav(system: GnssSystem, record: Navigation): Boolean =
            system != GnssSystem.GALILEO || (record.values["data_sources"]?.toInt() ?: 0) and 2 != 0

        /** A RINEX number: Fortran's D exponent taken, nothing infinite. */
        fun number(text: String): Double {
            val value = text.trim().replace('D', 'e').replace('d', 'e').toDouble()
            require(value.isFinite()) { "nonfinite numeric field" }
            return value
        }

        /** "yyyy mm dd hh mm ss" as Unix seconds, read as UTC (each system's own time is written so). */
        fun calendar(text: String): Long {
            val parts = text.trim().split(Regex("\\s+"))
            require(parts.size == 6) { "invalid calendar date" }
            val seconds = number(parts[5])
            require(seconds >= 0 && seconds < 60) { "invalid calendar seconds" }
            return LocalDateTime.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(), parts[3].toInt(), parts[4].toInt(), seconds.toInt())
                .toEpochSecond(ZoneOffset.UTC)
        }
    }
}

/** The names of a RINEX navigation record's values, in order, by system. */
internal object RinexFields {
    private val KEPLER = listOf(
        "af0", "af1", "af2", "iode", "crs", "delta_n", "m0", "cuc", "ecc", "cus", "sqrt_a", "toe", "cic", "omega0", "cis",
        "i0", "crc", "omega", "omegadot", "idot", "codes_l2", "week", "l2p", "sv_accuracy", "sv_health", "tgd", "iodc",
        "trans_time", "fit_interval", "spare1", "spare2",
    )
    private val GALILEO = listOf(
        "af0", "af1", "af2", "iodnav", "crs", "delta_n", "m0", "cuc", "ecc", "cus", "sqrt_a", "toe", "cic", "omega0", "cis",
        "i0", "crc", "omega", "omegadot", "idot", "data_sources", "week", "spare0", "sisa", "sv_health", "bgd_e5a", "bgd_e5b",
        "trans_time", "spare1", "spare2", "spare3",
    )
    private val BEIDOU = listOf(
        "af0", "af1", "af2", "aode", "crs", "delta_n", "m0", "cuc", "ecc", "cus", "sqrt_a", "toe", "cic", "omega0", "cis",
        "i0", "crc", "omega", "omegadot", "idot", "spare0", "week", "spare1", "sv_accuracy", "sath1", "tgd1", "tgd2",
        "trans_time", "aodc", "spare2", "spare3",
    )
    private val GLONASS = listOf(
        "minus_tau_n", "gamma_n", "frame_time", "x", "vx", "ax", "health", "y", "vy", "ay", "freq", "z", "vz", "az", "age",
        "status_flags", "dtau_n", "urai", "health_flags",
    )

    fun of(system: GnssSystem): List<String> = when (system) {
        GnssSystem.GPS, GnssSystem.QZSS -> KEPLER
        GnssSystem.GALILEO -> GALILEO
        GnssSystem.BEIDOU -> BEIDOU
        GnssSystem.GLONASS -> GLONASS
    }
}
