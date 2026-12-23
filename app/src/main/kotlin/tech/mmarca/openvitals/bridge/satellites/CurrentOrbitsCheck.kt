package tech.mmarca.openvitals.bridge.satellites

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import tech.mmarca.openvitals.bridge.satellites.predicted.Constellation
import tech.mmarca.openvitals.bridge.satellites.predicted.OrbitPositions
import tech.mmarca.openvitals.bridge.satellites.predicted.PredictedOrbitsCheck

/**
 * The check the current orbits must pass before a watch is given them: wrong satellite data has
 * broken watches for good. Each ephemeris downloaded has its orbit and clock held against the ones
 * its satellite broadcast before, both carried to the time halfway between the two ([standing]): a
 * satellite that does not agree with itself is left out, for it may have been moved. Then every
 * ephemeris is read back from the finished file and held against the one it was made from, over the
 * time a watch uses it ([check]): a fault there is ours, and refuses the file whole.
 */
internal object CurrentOrbitsCheck {

    class Refused(reason: String) : IllegalArgumentException(reason)

    /** What a satellite's broadcast before says of the ephemeris chosen for it. */
    enum class Standing { AGREES, NONE_BEFORE, OUT_OF_PLACE }

    /**
     * How far, in metres, a satellite may be from where its broadcast before puts it, and its clock
     * from what that one says (in metres of light's way). In BKG's files of 2026-12-10 to 23
     * satellites left alone were within 33 m; a field in the wrong unit or a time read in the wrong
     * scale is kilometres off.
     */
    const val LIMIT_METRES = 100.0

    /**
     * How far, in metres, the finished file may put a satellite or its clock from the download: the
     * file's units are the broadcast's own, so nothing is lost but the last digit of the text.
     */
    const val WRITTEN_LIMIT_METRES = 1.0

    /**
     * Satellites that may be left out as out of place before the download itself is refused: a
     * geostationary one is moved back to its place every few days without being marked unhealthy.
     * BKG's files of those two weeks had three such hours, one satellite in each.
     */
    const val MAX_OUT_OF_PLACE = 2

    private const val LIGHT = 299_792_458.0
    private const val WEEK = 604_800.0
    private const val BEIDOU_LAG = 14.0
    private const val MOSCOW_SECONDS = 10_800L

    /**
     * How much older the broadcast before may be, in seconds. Too young a one hides an orbit that
     * turns at the wrong rate, which takes time to show (Galileo's come every ten minutes); a
     * GLONASS state is no longer good for a comparison after two hours.
     */
    private fun older(system: GnssSystem) = if (system == GnssSystem.GLONASS) 1_800.0..7_200.0 else 3_000.0..14_400.0

    /** How long before and after its reference time a watch uses an ephemeris, in seconds. */
    private fun life(system: GnssSystem): Double = if (system == GnssSystem.GLONASS) 900.0 else 7_200.0

    /** An ephemeris as the check reads it: its reference time in GPS seconds, and its satellite's place and clock so many seconds from it. */
    private class Ephemeris(val toe: Double, val position: (Double) -> DoubleArray, val clock: (Double) -> Double)

    /** How far apart two ephemerides put a satellite and its clock, in metres. */
    private class Gap(val place: Double, val clock: Double) {
        // Written so that a figure that is no number does not pass.
        fun within(limit: Double): Boolean = place <= limit && clock <= limit
    }

    /** Whether the ephemeris downloaded for a satellite agrees with the one it broadcast before. */
    fun standing(broadcast: Broadcast, navigation: Navigation): Standing {
        val now = ephemeris(navigation)
        val before = before(broadcast, navigation.system, navigation.svid, now.toe) ?: return Standing.NONE_BEFORE
        return if (gap(now, before, (now.toe + before.toe) / 2).within(LIMIT_METRES)) Standing.AGREES else Standing.OUT_OF_PLACE
    }

    /** A line per system on what was checked in [agnss], the file made for [now]; throws [Refused] with the first fault. */
    fun check(agnss: ByteArray, broadcast: Broadcast, now: Instant): List<String> {
        val places = LinkedHashMap<GnssSystem, MutableList<Double>>()
        for (payload in Rtcm.payloads(agnss)) {
            val message = RtcmMessage.decode(payload)
            val system = system(message.number) ?: continue
            val svid = message.value(if (system == GnssSystem.GLONASS) "slot" else "prn").toInt()
            val sent = ephemeris(system, svid, message, now)
            if (OrbitPositions.radius(sent.position(0.0)) !in PredictedOrbitsCheck.ORBIT_RADIUS_MIN..PredictedOrbitsCheck.ORBIT_RADIUS_MAX) {
                refuse("${system.name} $svid: no satellite flies that orbit")
            }
            val source = broadcast.nearestToe(system, svid, GnssTime.gps(now).toDouble())?.let(::ephemeris) ?: refuse("${system.name} $svid is not in the download")
            for (aside in listOf(-life(system), 0.0, life(system))) {
                val gap = gap(sent, source, source.toe + aside)
                if (!gap.within(WRITTEN_LIMIT_METRES)) refuse("${system.name} $svid is ${gap.place.toLong()} m, and its clock ${gap.clock.toLong()} m, from the download it was made from")
            }
            val before = before(broadcast, system, svid, sent.toe) ?: refuse("${system.name} $svid has no broadcast before to be held against")
            val gap = gap(sent, before, (sent.toe + before.toe) / 2)
            if (!gap.within(LIMIT_METRES)) refuse("${system.name} $svid is ${gap.place.toLong()} m, and its clock ${gap.clock.toLong()} m, from its broadcast before")
            places.getOrPut(system) { ArrayList() } += gap.place
        }
        if (GnssSystem.GPS !in places) refuse("no GPS satellite could be checked")
        return places.map { (system, gaps) -> "%s: %d satellites checked against their broadcast before (worst %.1f m)".format(system.name, gaps.size, gaps.max()) }
    }

    private fun refuse(reason: String): Nothing = throw Refused(reason)

    /** The latest healthy ephemeris a satellite broadcast before the one of reference time [toe]; null where none is near enough. */
    private fun before(broadcast: Broadcast, system: GnssSystem, svid: Int, toe: Double): Ephemeris? =
        broadcast.records[system to svid].orEmpty()
            .filter { it.healthy }
            // A record with a field missing is passed over for the one before it.
            .mapNotNull { record -> runCatching { ephemeris(record) }.getOrNull() }
            .filter { toe - it.toe in older(system) }
            .maxByOrNull { it.toe }

    /** How far apart two ephemerides put their satellite at one time, in GPS seconds. */
    private fun gap(a: Ephemeris, b: Ephemeris, at: Double): Gap = Gap(
        OrbitPositions.distance(a.position(at - a.toe), b.position(at - b.toe)),
        LIGHT * abs(a.clock(at - a.toe) - b.clock(at - b.toe)),
    )

    private fun system(message: Int): GnssSystem? = when (message) {
        1019 -> GnssSystem.GPS
        1020 -> GnssSystem.GLONASS
        1042 -> GnssSystem.BEIDOU
        1046 -> GnssSystem.GALILEO
        else -> null
    }

    private fun constellation(system: GnssSystem): Constellation = when (system) {
        GnssSystem.GPS -> Constellation.GPS
        GnssSystem.GLONASS -> Constellation.GLONASS
        GnssSystem.GALILEO -> Constellation.GALILEO
        GnssSystem.BEIDOU -> Constellation.BEIDOU
        GnssSystem.QZSS -> Constellation.QZSS
    }

    /** A RINEX record, which gives its angles in radians and GLONASS's clock with its sign turned. */
    private fun ephemeris(n: Navigation): Ephemeris =
        if (n.system == GnssSystem.GLONASS) {
            glonass(n.toe(), n::get, -n.get("minus_tau_n"))
        } else {
            val orbit = PredictedOrbitsCheck.broadcastKepler(constellation(n.system), n)
            Ephemeris(n.toe(), { OrbitPositions.kepler(orbit, it) }, clock(n::get))
        }

    /** A message of the file, which gives its angles in semicircles; its time is worked out from its own fields. */
    private fun ephemeris(system: GnssSystem, svid: Int, m: RtcmMessage, now: Instant): Ephemeris {
        if (system == GnssSystem.GLONASS) {
            val day = LocalDate.of(1996 + 4 * (m.value("n4").toInt() - 1), 1, 1).plusDays(m.value("nt").toLong() - 1)
            val unix = day.atStartOfDay(ZoneOffset.UTC).toEpochSecond() + m.value("tb").toLong() - MOSCOW_SECONDS
            return glonass(GnssTime.gps(unix).toDouble(), { m.value(it) }, m.value("tau_n"))
        }
        val lag = if (system == GnssSystem.BEIDOU) BEIDOU_LAG else 0.0
        val systemNow = GnssTime.gps(now) - lag
        val toe = systemNow + ((m.value("toe") - systemNow.mod(WEEK) + WEEK / 2).mod(WEEK) - WEEK / 2) + lag
        fun angle(key: String) = m.value(key) * PI
        val orbit = OrbitPositions.Kepler(
            constellation(system), svid, m.value("toe"), m.value("sqrt_a"), m.value("ecc"),
            angle("i0"), angle("omega0"), angle("omega"), angle("m0"), angle("delta_n"), angle("omegadot"), angle("idot"),
            m.value("cuc"), m.value("cus"), m.value("crc"), m.value("crs"), m.value("cic"), m.value("cis"),
        )
        return Ephemeris(toe, { OrbitPositions.kepler(orbit, it) }, clock { m.value(it) })
    }

    private fun RtcmMessage.value(key: String): Double = values.getValue(key)

    private fun glonass(toe: Double, value: (String) -> Double, tau: Double): Ephemeris {
        val position = doubleArrayOf(value("x"), value("y"), value("z"))
        val velocity = doubleArrayOf(value("vx"), value("vy"), value("vz"))
        val acceleration = doubleArrayOf(value("ax"), value("ay"), value("az"))
        val gamma = value("gamma_n")
        return Ephemeris(toe, { OrbitPositions.glonass(position, velocity, acceleration, it) }, { gamma * it - tau })
    }

    private fun clock(value: (String) -> Double): (Double) -> Double {
        val (bias, drift, rate) = listOf(value("af0"), value("af1"), value("af2"))
        return { bias + drift * it + rate * it * it }
    }
}
