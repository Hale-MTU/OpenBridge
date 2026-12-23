package tech.mmarca.openvitals.bridge.satellites.predicted

import kotlin.math.abs

/** huac's orbit_fit.cpp: a broadcast-style orbit fitted by least squares to a satellite's predicted positions. */

private val EARTH_ROTATION = doubleArrayOf(0.000072921151467, 0.000072921151467, 0.00007292115, 0.000072921151467, 0.000072921151467)
private val EARTH_GM = doubleArrayOf(398600500000000.4, 398600500000000.4, 398600500000000.4, 398600441800000.2, 398600500000000.4)

private const val KEPLER_EARTH_ROTATION = 7.2921151467e-05
private const val KEPLER_BEIDOU_EARTH_ROTATION = 7.292115e-05

private const val SIN_GEO_TILT = 0.08715574274765817
private const val COS_GEO_TILT = 0.9961946980917455

private const val GEO_SVID_SPACE = 64
private const val LAST_LOW_GEO_SVID = 5
private const val FIRST_HIGH_GEO_SVID = 59

private const val NEAR_ZERO = 1e-07
private const val KEPLER_ITERATIONS = 11
private const val KEPLER_TOLERANCE = 0.0001

private const val FIT_ITERATIONS = 12
private const val FIT_DONE_SIGMA = 0.001
private const val FIT_MAX_SIGMA = 1.0
private const val NORMAL_DIAGONAL_BOOST = 1.00000000000001

private const val UNKNOWNS = 15
private const val ROW_BLOCK = AXES * UNKNOWNS
private const val MAX_INVERT_SIZE = 30

private const val COLUMN_DAY_SCALE = 0.00001157407407407407
private const val UPDATE_DAY_SCALE = 1.1574074074074073e-05
private const val HARMONIC_RADIUS_SCALE = 100000.0

private val COLUMN_SCALE = doubleArrayOf(
    1.0, 1.0, 1.0, 1.0, 1.0, 1.0,
    COLUMN_DAY_SCALE, COLUMN_DAY_SCALE, COLUMN_DAY_SCALE,
    1.0, 1.0, 1.0, 1.0,
    HARMONIC_RADIUS_SCALE, HARMONIC_RADIUS_SCALE,
)

private class OrbitPoint {
    var elapsed = 0.0
    var gm = 0.0
    var sqrtA = 0.0
    var eccentricity = 0.0
    var eccentricAnomaly = 0.0
    var latitudeArgument = 0.0
    var correctedLatitude = 0.0
    var radius = 0.0
    var inclination = 0.0
    var node = 0.0
}

private fun sumOfProducts(count: Int, a: DoubleArray, b: DoubleArray): Double {
    var sum = 0.0
    for (i in 0 until count) sum += a[i] * b[i]
    return sum
}

private fun normalizeAngle(angle: Double): Double {
    var v = angle % TWO_PI
    if (v >= GNSS_PI) v -= TWO_PI else if (v < -GNSS_PI) v += TWO_PI
    return v
}

private fun nearZero(v: Double): Boolean = abs(v - 0.0) <= NEAR_ZERO

private fun multiply(rows: Int, inner: Int, cols: Int, a: DoubleArray, b: DoubleArray, out: DoubleArray) {
    for (i in 0 until rows) {
        for (j in 0 until cols) {
            var sum = 0.0
            for (k in 0 until inner) sum += a[i * inner + k] * b[k * cols + j]
            out[i * cols + j] = sum
        }
    }
}

private fun transpose(rows: Int, cols: Int, input: DoubleArray, out: DoubleArray) {
    for (i in 0 until rows) for (j in 0 until cols) out[j * rows + i] = input[i * cols + j]
}

private fun earthRotation(constellation: Constellation): Double = EARTH_ROTATION[constellation.index]

private fun sin(x: Double): Double = StrictMath.sin(x)

private fun cos(x: Double): Double = StrictMath.cos(x)

private fun sqrt(x: Double): Double = StrictMath.sqrt(x)

private fun atan2(y: Double, x: Double): Double = StrictMath.atan2(y, x)

private fun pow(x: Double, y: Double): Double = StrictMath.pow(x, y)

private fun tiltGeoSamples(satellite: PredictedSatellite, reference: Int) {
    val w = earthRotation(Constellation.BEIDOU)
    val ref = satellite.samples[reference]
    val vz = ref.velocity[2]
    val vyTurned = ref.velocity[1] + w * ref.position[0]
    ref.velocity[0] = ref.velocity[0] - w * ref.position[1]
    ref.velocity[2] = vz * COS_GEO_TILT - vyTurned * SIN_GEO_TILT
    ref.velocity[1] = vz * SIN_GEO_TILT + vyTurned * COS_GEO_TILT

    var i = 0
    while (i < satellite.sampleCount && i < satellite.samples.size) {
        val s = satellite.samples[i]
        val angle = (s.time.toDouble() - ref.time.toDouble()) * -w
        val sn = sin(angle)
        val cs = cos(angle)
        val turned = s.position[1] * cs - s.position[0] * sn
        s.position[0] = s.position[0] * cs + s.position[1] * sn
        s.position[1] = s.position[2] * SIN_GEO_TILT + turned * COS_GEO_TILT
        s.position[2] = s.position[2] * COS_GEO_TILT - turned * SIN_GEO_TILT
        i++
    }
}

private fun inertialState(sample: OrbitSample, constellation: Constellation, svid: Int, pos: DoubleArray, vel: DoubleArray) {
    val w = if (constellation == Constellation.GLONASS) 0.0 else earthRotation(constellation)
    val angle = w * -(sample.time % SECONDS_PER_WEEK).toDouble()
    val sn = sin(angle)
    val cs = cos(angle)
    val rotation = doubleArrayOf(cs, sn, 0.0, -sn, cs, 0.0, 0.0, 0.0, 1.0)
    val p = sample.position.copyOf()
    val v = doubleArrayOf(sample.velocity[0] - w * p[1], sample.velocity[1] + w * p[0], sample.velocity[2])
    if (isBeidouGeo(constellation, svid)) {
        v[0] = sample.velocity[0]
        v[1] = sample.velocity[1]
    }
    multiply(AXES, AXES, 1, rotation, p, pos)
    multiply(AXES, AXES, 1, rotation, v, vel)
}

private fun initialOrbit(constellation: Constellation, svid: Int, sample: OrbitSample, orbit: BroadcastOrbit) {
    val p = DoubleArray(AXES)
    val v = DoubleArray(AXES)
    inertialState(sample, constellation, svid, p, v)
    val gm = if (constellation == Constellation.GLONASS) 0.0 else EARTH_GM[constellation.index]

    val h = doubleArrayOf(p[1] * v[2] - p[2] * v[1], p[2] * v[0] - p[0] * v[2], p[0] * v[1] - p[1] * v[0])
    val hSize = sqrt(sumOfProducts(AXES, h, h))
    orbit.ascendingNode = normalizeAngle(atan2(h[0], -h[1]))
    orbit.inclination = atan2(sqrt(h[0] * h[0] + h[1] * h[1]), h[2])
    val latitude = atan2(hSize * p[2], h[0] * p[1] - h[1] * p[0])
    val r = sqrt(sumOfProducts(AXES, p, p))
    if (nearZero(r)) return
    val speed2 = sumOfProducts(AXES, v, v)
    val a = 1.0 / (2.0 / r - speed2 / gm)
    if (a < 0) return
    orbit.sqrtA = sqrt(a)
    val d = 1.0 - r / a
    val y = sumOfProducts(AXES, p, v) / sqrt(gm * a)
    val e2 = d * d + y * y
    orbit.eccentricity = sqrt(e2)
    orbit.meanAnomaly = normalizeAngle(atan2(y, d) - y)
    if (1.0 - e2 >= 0.0) orbit.perigee = normalizeAngle(latitude - atan2(y * sqrt(1.0 - e2), d - e2))
}

private fun keplerEarthRotation(constellation: Constellation): Double = when (constellation) {
    Constellation.BEIDOU -> KEPLER_BEIDOU_EARTH_ROTATION
    Constellation.GLONASS -> 0.0
    else -> KEPLER_EARTH_ROTATION
}

private fun keplerPosition(
    constellation: Constellation,
    svid: Int,
    orbit: BroadcastOrbit,
    start: Long,
    end: Long,
    pos: DoubleArray,
    pt: OrbitPoint,
): Boolean {
    val gm = EARTH_GM[constellation.index]
    pt.gm = gm
    val sqrtA = orbit.sqrtA
    val ecc = orbit.eccentricity
    pt.elapsed = end.toDouble() - start.toDouble()

    val m = orbit.meanAnomaly + pt.elapsed * (orbit.meanMotionDelta + sqrt(gm) / pow(orbit.sqrtA, 3.0))
    pt.eccentricAnomaly = 0.0
    repeat(KEPLER_ITERATIONS) { pt.eccentricAnomaly = m + ecc * sin(pt.eccentricAnomaly) }
    val previous = pt.eccentricAnomaly
    pt.eccentricAnomaly = m + ecc * sin(pt.eccentricAnomaly)
    if (!(abs(previous - pt.eccentricAnomaly) <= KEPLER_TOLERANCE)) return false

    val oneMinusE2 = 1.0 - ecc * ecc
    if (!(oneMinusE2 >= 0.0)) return false

    val eSin = sin(pt.eccentricAnomaly)
    val eCos = cos(pt.eccentricAnomaly)
    val phi = atan2(eSin * sqrt(oneMinusE2), eCos - ecc) + orbit.perigee
    pt.latitudeArgument = phi
    val sin2 = sin(pt.latitudeArgument * 2.0)
    val cos2 = cos(pt.latitudeArgument * 2.0)
    pt.correctedLatitude = phi + orbit.cuc * cos2 + orbit.cus * sin2
    pt.radius = cos2 * orbit.crc + sin2 * orbit.crs + sqrtA * sqrtA * (1.0 - eCos * ecc)
    pt.inclination = cos2 * orbit.cic + sin2 * orbit.cis + orbit.inclination + pt.elapsed * orbit.inclinationRate

    val uSin = sin(pt.correctedLatitude)
    val uCos = cos(pt.correctedLatitude)
    val w = keplerEarthRotation(constellation)
    val turn = w * (start % SECONDS_PER_WEEK).toDouble()
    pt.node = (orbit.ascendingNode + (orbit.ascendingNodeRate - w) * pt.elapsed) - turn
    if (isBeidouGeo(constellation, svid)) pt.node = (orbit.ascendingNode + pt.elapsed * orbit.ascendingNodeRate) - turn

    val nSin = sin(pt.node)
    val nCos = cos(pt.node)
    pos[0] = uCos * pt.radius * nCos - nSin * (uSin * pt.radius) * cos(pt.inclination)
    pos[1] = uCos * pt.radius * nSin + nCos * (uSin * pt.radius) * cos(pt.inclination)
    pos[2] = (uSin * pt.radius) * sin(pt.inclination)
    pt.sqrtA = sqrtA
    pt.eccentricity = ecc
    return true
}

@Suppress("LongMethod")
private fun partials(pt: OrbitPoint, pos: DoubleArray, h: DoubleArray): Boolean {
    val sqrtA = pt.sqrtA
    val ecc = pt.eccentricity
    val radius = pt.radius
    val tk = pt.elapsed

    val uSin = sin(pt.correctedLatitude)
    val uCos = cos(pt.correctedLatitude)
    val nSin = sin(pt.node)
    val nCos = cos(pt.node)
    val iSin = sin(pt.inclination)
    val iCos = cos(pt.inclination)

    val uSinISin = uSin * iSin
    val uCosISin = uCos * iSin
    val partX = uCos * nCos - uSin * nSin * iCos
    val partY = uCos * nSin + uSin * nCos * iCos
    val partXTurn = nCos * -uSin - uCos * nSin * iCos
    val partYTurn = uCos * nCos * iCos - uSin * nSin

    val eSin = sin(pt.eccentricAnomaly)
    val eCos = cos(pt.eccentricAnomaly)
    val oneMinusECosE = 1.0 - (ecc * eCos)
    if (nearZero(oneMinusECosE)) return false
    val oneMinusE2 = 1.0 - (ecc * ecc)
    if (oneMinusE2 < 0.0) return false
    val a = sqrtA * sqrtA

    val eRate = (a * ecc * eSin) / oneMinusECosE
    val pRate = (sqrt(oneMinusE2) * radius) / (oneMinusECosE * oneMinusECosE)
    val latX = partX * eRate + partXTurn * pRate
    val latY = eRate * partY + pRate * partYTurn
    val latZ = eRate * uSinISin + pRate * uCosISin
    val motion = tk * sqrt(pt.gm) * -3.0 * pow(sqrtA, -4.0)
    val dEcc = (a * (ecc - eCos)) / oneMinusECosE
    val dAnomaly = (radius * (((eSin * 2.0) - eCos * ecc * eSin) - ecc * ecc * eSin)) /
        (sqrt(oneMinusE2) * oneMinusECosE * oneMinusECosE)

    val sin2 = sin(pt.latitudeArgument * 2.0)
    val cos2 = cos(pt.latitudeArgument * 2.0)

    h[0] = (pos[0] * (2.0 / sqrtA)) + (latX * motion)
    h[1] = partX * dEcc + partXTurn * dAnomaly
    h[2] = (radius * uSin) * (iSin * nSin)
    h[3] = radius * (nSin * -uCos - nCos * uSin * iCos)
    h[4] = partXTurn * radius
    h[5] = latX
    h[6] = h[5] * tk
    h[7] = h[3] * tk
    h[8] = h[2] * tk
    h[9] = cos2 * (radius * (nCos * -uSin - nSin * uCos * iCos))
    h[10] = sin2 * (radius * (nCos * -uSin - nSin * uCos * iCos))
    h[11] = h[2] * cos2
    h[12] = h[2] * sin2
    h[13] = partX * cos2
    h[14] = partX * sin2

    h[15] = (pos[1] * (2.0 / sqrtA)) + (latY * motion)
    h[16] = partY * dEcc + partYTurn * dAnomaly
    h[17] = (radius * uSin) * (nCos * -iSin)
    h[18] = radius * (uCos * nCos - nSin * uSin * iCos)
    h[19] = partYTurn * radius
    h[20] = latY
    h[21] = h[20] * tk
    h[22] = h[18] * tk
    h[23] = h[17] * tk
    h[24] = cos2 * (radius * (nCos * uCos * iCos - uSin * nSin))
    h[25] = sin2 * (radius * (nCos * uCos * iCos - uSin * nSin))
    h[26] = h[17] * cos2
    h[27] = h[17] * sin2
    h[28] = partY * cos2
    h[29] = partY * sin2

    h[30] = (pos[2] * (2.0 / sqrtA)) + (latZ * motion)
    h[31] = uSinISin * dEcc + uCosISin * dAnomaly
    h[32] = (radius * uSin) * (iCos)
    h[33] = radius * 0.0
    h[34] = uCosISin * radius
    h[35] = latZ
    h[36] = h[35] * tk
    h[37] = h[33] * tk
    h[38] = h[32] * tk
    h[39] = cos2 * (radius * uCos * iSin)
    h[40] = sin2 * (radius * uCos * iSin)
    h[41] = h[32] * cos2
    h[42] = h[32] * sin2
    h[43] = uSinISin * cos2
    h[44] = uSinISin * sin2
    return true
}

private fun designRows(
    constellation: Constellation,
    satellite: PredictedSatellite,
    orbit: BroadcastOrbit,
    start: Long,
    rows: DoubleArray,
    misses: DoubleArray,
): Boolean {
    val h = DoubleArray(ROW_BLOCK)
    val pos = DoubleArray(AXES)
    for (i in 0 until satellite.sampleCount) {
        val s = satellite.samples[i]
        pos.fill(0.0)
        val pt = OrbitPoint()
        if (!keplerPosition(constellation, satellite.svid, orbit, start, s.time, pos, pt)) return false
        val miss0 = s.position[0] - pos[0]
        val miss1 = s.position[1] - pos[1]
        val miss2 = s.position[2] - pos[2]
        h.fill(0.0)
        if (!partials(pt, pos, h)) return false
        for (j in 0 until UNKNOWNS) {
            val scale = COLUMN_SCALE[j]
            rows[i * ROW_BLOCK + j] = h[j] * scale
            rows[i * ROW_BLOCK + j + UNKNOWNS] = h[j + UNKNOWNS] * scale
            rows[i * ROW_BLOCK + j + 2 * UNKNOWNS] = h[j + 2 * UNKNOWNS] * scale
        }
        misses[i * AXES] = miss0
        misses[i * AXES + 1] = miss1
        misses[i * AXES + 2] = miss2
    }
    return true
}

/** Gauss-Jordan elimination with the converter's own pivot search, in place. */
private fun eliminate(n: Int, m: DoubleArray, rowOf: IntArray, colOf: IntArray): Boolean {
    var pivotRow = -1
    var pivotCol = -1
    for (i in 0 until n) {
        var best = 0.0
        for (row in 0 until n) {
            if (row == colOf[i]) continue
            for (col in 0 until n) {
                if (col == rowOf[i]) continue
                val v = m[row * n + col]
                if (abs(v) > best) {
                    best = abs(v)
                    pivotRow = row
                    pivotCol = col
                }
            }
        }
        if (pivotRow == -1 || pivotCol == -1) return false
        if (rowOf[pivotRow] != -1 || colOf[pivotCol] != -1) return false
        rowOf[pivotRow] = pivotCol
        colOf[pivotCol] = pivotRow

        val p = pivotRow * n
        if (abs(m[p + pivotCol]) <= NEAR_ZERO) return false
        for (j in 0 until n) {
            if (j == pivotRow) continue
            for (k in 0 until n) {
                if (k != pivotCol) m[j * n + k] = m[j * n + k] - (m[j * n + pivotCol] * m[p + k]) / m[p + pivotCol]
            }
            m[pivotCol + j * n] = m[pivotCol + j * n] / m[p + pivotCol]
        }
        for (j in 0 until n) {
            if (j != pivotCol) m[p + j] = -m[p + j] / m[p + pivotCol]
        }
        m[p + pivotCol] = 1.0 / m[p + pivotCol]
    }
    return true
}

private fun restoreOrder(n: Int, order: IntArray, swapLines: (Int, Int) -> Unit) {
    for (line in 0 until n - 1) {
        if (order[line] == line) continue
        for (other in line + 1 until n) {
            if (order[other] != line) continue
            swapLines(line, other)
            val kept = order[line]
            order[line] = order[other]
            order[other] = kept
        }
    }
}

private fun invert(n: Int, input: DoubleArray, out: DoubleArray): Boolean {
    if (n > MAX_INVERT_SIZE) return false
    val rowOf = IntArray(MAX_INVERT_SIZE) { -1 }
    val colOf = IntArray(MAX_INVERT_SIZE) { -1 }
    for (i in 0 until n * n) out[i] = input[i]
    if (!eliminate(n, out, rowOf, colOf)) return false
    restoreOrder(n, rowOf) { a, b ->
        for (k in 0 until n) {
            val kept = out[a * n + k]
            out[a * n + k] = out[b * n + k]
            out[b * n + k] = kept
        }
    }
    restoreOrder(n, colOf) { a, b ->
        for (k in 0 until n) {
            val kept = out[k * n + a]
            out[k * n + a] = out[k * n + b]
            out[k * n + b] = kept
        }
    }
    return true
}

/** One least-squares step: the orbit corrected, and the fit's error in metres; null where the step cannot be made. */
private fun leastSquares(samples: Int, rows: DoubleArray, misses: DoubleArray, orbit: BroadcastOrbit): Double? {
    val count = samples * AXES
    val rowsT = DoubleArray(count * UNKNOWNS)
    val fitted = DoubleArray(count)
    val residuals = DoubleArray(count)
    val normal = DoubleArray(UNKNOWNS * UNKNOWNS)
    val inverse = DoubleArray(UNKNOWNS * UNKNOWNS)
    val rhs = DoubleArray(UNKNOWNS)
    val step = DoubleArray(UNKNOWNS)

    transpose(count, UNKNOWNS, rows, rowsT)
    multiply(UNKNOWNS, count, UNKNOWNS, rowsT, rows, normal)
    for (i in 0 until UNKNOWNS) normal[i * (UNKNOWNS + 1)] = normal[i * (UNKNOWNS + 1)] * NORMAL_DIAGONAL_BOOST
    if (!invert(UNKNOWNS, normal, inverse)) return null

    multiply(UNKNOWNS, count, 1, rowsT, misses, rhs)
    multiply(UNKNOWNS, UNKNOWNS, 1, inverse, rhs, step)
    orbit.sqrtA += step[0]
    orbit.eccentricity += step[1]
    orbit.inclination += step[2]
    orbit.ascendingNode += step[3]
    orbit.perigee += step[4]
    orbit.meanAnomaly += step[5]
    orbit.meanMotionDelta += step[6] * UPDATE_DAY_SCALE
    orbit.ascendingNodeRate += step[7] * UPDATE_DAY_SCALE
    orbit.inclinationRate += step[8] * UPDATE_DAY_SCALE
    orbit.cuc += step[9]
    orbit.cus += step[10]
    orbit.cic += step[11]
    orbit.cis += step[12]
    orbit.crc += step[13] * HARMONIC_RADIUS_SCALE
    orbit.crs += step[14] * HARMONIC_RADIUS_SCALE

    multiply(count, UNKNOWNS, 1, rows, step, fitted)
    for (i in 0 until count) residuals[i] = fitted[i] - misses[i]
    val sum = sumOfProducts(count, residuals, residuals)
    if (count <= UNKNOWNS) return null
    return sqrt(sum / (count - UNKNOWNS).toDouble())
}

internal fun isBeidouGeo(constellation: Constellation, svid: Int): Boolean {
    if (constellation != Constellation.BEIDOU || svid >= GEO_SVID_SPACE) return false
    val low = svid % GEO_SVID_SPACE
    return low <= LAST_LOW_GEO_SVID || low >= FIRST_HIGH_GEO_SVID
}

/** Fits [orbit] to [satellite]'s samples; false where the fit fails, is over a metre off or comes out hyperbolic. */
internal fun fitBroadcastOrbit(constellation: Constellation, satellite: PredictedSatellite, orbit: BroadcastOrbit): Boolean {
    if (satellite.sampleCount == 0 || satellite.sampleCount > satellite.samples.size) return false
    if (isBeidouGeo(constellation, satellite.svid)) tiltGeoSamples(satellite, REFERENCE_SAMPLE)
    initialOrbit(constellation, satellite.svid, satellite.samples[REFERENCE_SAMPLE], orbit)

    val samples = satellite.sampleCount
    val rows = DoubleArray(samples * ROW_BLOCK)
    val misses = DoubleArray(samples * AXES)
    val start = satellite.samples[REFERENCE_SAMPLE].time
    var ok = true
    var sigma = 0.0
    for (i in 0 until FIT_ITERATIONS) {
        val step = if (designRows(constellation, satellite, orbit, start, rows, misses)) leastSquares(samples, rows, misses, orbit) else null
        if (step == null) {
            ok = false
            break
        }
        sigma = step
        if (sigma < FIT_DONE_SIGMA) break
    }

    orbit.ascendingNode = normalizeAngle(orbit.ascendingNode)
    orbit.perigee = normalizeAngle(orbit.perigee)
    orbit.meanAnomaly = normalizeAngle(orbit.meanAnomaly)
    orbit.inclinationRate = normalizeAngle(orbit.inclinationRate)
    if (!ok) return false
    if (sigma > FIT_MAX_SIGMA) return false
    return orbit.eccentricity >= 0.0
}
