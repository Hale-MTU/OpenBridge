package tech.mmarca.openvitals.bridge.satellites.predicted

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Satellite positions, Earth-fixed, in metres, as a receiver works them out: from a broadcast-style
 * orbit by each system's interface document (GPS, Galileo, BeiDou and QZSS, BeiDou's
 * geostationary satellites with their 5-degree tilt), and from a GLONASS state vector by
 * integrating its equations of motion. Used to check the files against the broadcast orbits.
 */
internal object OrbitPositions {

    /** The orbit elements of one record, in SI units and radians; [toe] in seconds of its system's week. */
    class Kepler(
        val constellation: Constellation,
        val svid: Int,
        val toe: Double,
        val sqrtA: Double,
        val eccentricity: Double,
        val inclination: Double,
        val ascendingNode: Double,
        val perigee: Double,
        val meanAnomaly: Double,
        val meanMotionDelta: Double,
        val ascendingNodeRate: Double,
        val inclinationRate: Double,
        val cuc: Double,
        val cus: Double,
        val crc: Double,
        val crs: Double,
        val cic: Double,
        val cis: Double,
    )

    private const val GM_GPS = 3.986005e14
    private const val GM_GALILEO_BEIDOU = 3.986004418e14
    private const val OMEGA_E = 7.2921151467e-5
    private const val OMEGA_E_BEIDOU = 7.292115e-5
    private val GEO_TILT = Math.toRadians(-5.0)

    /** The position [tk] seconds after the record's reference time. */
    fun kepler(k: Kepler, tk: Double): DoubleArray {
        val (gm, we) = when (k.constellation) {
            Constellation.GALILEO -> GM_GALILEO_BEIDOU to OMEGA_E
            Constellation.BEIDOU -> GM_GALILEO_BEIDOU to OMEGA_E_BEIDOU
            else -> GM_GPS to OMEGA_E
        }
        val a = k.sqrtA * k.sqrtA
        val n = sqrt(gm / (a * a * a)) + k.meanMotionDelta
        val m = k.meanAnomaly + n * tk
        var e = m
        repeat(30) { e -= (e - k.eccentricity * sin(e) - m) / (1 - k.eccentricity * cos(e)) }
        val v = atan2(sqrt(1 - k.eccentricity * k.eccentricity) * sin(e), cos(e) - k.eccentricity)
        val phi = v + k.perigee
        val u = phi + k.cus * sin(2 * phi) + k.cuc * cos(2 * phi)
        val r = a * (1 - k.eccentricity * cos(e)) + k.crs * sin(2 * phi) + k.crc * cos(2 * phi)
        val i = k.inclination + k.inclinationRate * tk + k.cis * sin(2 * phi) + k.cic * cos(2 * phi)
        val xp = r * cos(u)
        val yp = r * sin(u)
        if (isBeidouGeo(k.constellation, k.svid)) {
            val node = k.ascendingNode + k.ascendingNodeRate * tk - we * k.toe
            val xg = xp * cos(node) - yp * cos(i) * sin(node)
            val yg = xp * sin(node) + yp * cos(i) * cos(node)
            val zg = yp * sin(i)
            val turn = we * tk
            return doubleArrayOf(
                cos(turn) * xg + sin(turn) * cos(GEO_TILT) * yg + sin(turn) * sin(GEO_TILT) * zg,
                -sin(turn) * xg + cos(turn) * cos(GEO_TILT) * yg + cos(turn) * sin(GEO_TILT) * zg,
                -sin(GEO_TILT) * yg + cos(GEO_TILT) * zg,
            )
        }
        val node = k.ascendingNode + (k.ascendingNodeRate - we) * tk - we * k.toe
        return doubleArrayOf(
            xp * cos(node) - yp * cos(i) * sin(node),
            xp * sin(node) + yp * cos(i) * cos(node),
            yp * sin(i),
        )
    }

    private const val GLONASS_GM = 398_600.4418
    private const val GLONASS_AE = 6_378.136
    private const val GLONASS_J2 = 1.08262575e-3
    private const val GLONASS_OMEGA = 7.292115e-5
    private const val STEP_SECONDS = 30.0

    /** A GLONASS state (km, km/s, km/s^2, PZ-90) carried [dt] seconds on; the position returned in metres. */
    fun glonass(position: DoubleArray, velocity: DoubleArray, acceleration: DoubleArray, dt: Double): DoubleArray {
        var state = doubleArrayOf(position[0], position[1], position[2], velocity[0], velocity[1], velocity[2])
        var left = dt
        while (abs(left) > 1e-9) {
            val h = if (abs(left) > STEP_SECONDS) STEP_SECONDS * kotlin.math.sign(left) else left
            val k1 = derivative(state, acceleration)
            val k2 = derivative(add(state, k1, h / 2), acceleration)
            val k3 = derivative(add(state, k2, h / 2), acceleration)
            val k4 = derivative(add(state, k3, h), acceleration)
            state = DoubleArray(6) { j -> state[j] + h / 6 * (k1[j] + 2 * k2[j] + 2 * k3[j] + k4[j]) }
            left -= h
        }
        return doubleArrayOf(state[0] * 1000, state[1] * 1000, state[2] * 1000)
    }

    private fun add(state: DoubleArray, rate: DoubleArray, h: Double) = DoubleArray(6) { state[it] + rate[it] * h }

    private fun derivative(s: DoubleArray, acceleration: DoubleArray): DoubleArray {
        val (x, y, z) = Triple(s[0], s[1], s[2])
        val r2 = x * x + y * y + z * z
        val r = sqrt(r2)
        val mu = GLONASS_GM / (r2 * r)
        val j2 = 1.5 * GLONASS_J2 * GLONASS_GM * GLONASS_AE * GLONASS_AE / (r2 * r2 * r)
        val zz = 5 * z * z / r2
        val w2 = GLONASS_OMEGA * GLONASS_OMEGA
        return doubleArrayOf(
            s[3],
            s[4],
            s[5],
            -mu * x - j2 * x * (1 - zz) + w2 * x + 2 * GLONASS_OMEGA * s[4] + acceleration[0],
            -mu * y - j2 * y * (1 - zz) + w2 * y - 2 * GLONASS_OMEGA * s[3] + acceleration[1],
            -mu * z - j2 * z * (3 - zz) + acceleration[2],
        )
    }

    fun distance(a: DoubleArray, b: DoubleArray): Double = sqrt((0 until 3).sumOf { (a[it] - b[it]) * (a[it] - b[it]) })

    fun radius(a: DoubleArray): Double = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
}
