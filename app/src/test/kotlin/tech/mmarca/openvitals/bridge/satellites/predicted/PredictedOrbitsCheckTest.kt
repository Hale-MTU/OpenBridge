package tech.mmarca.openvitals.bridge.satellites.predicted

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import kotlin.math.sqrt
import org.junit.Assert.assertThrows
import org.junit.Test
import tech.mmarca.openvitals.bridge.satellites.Broadcast
import tech.mmarca.openvitals.bridge.satellites.GnssSystem
import tech.mmarca.openvitals.bridge.satellites.GnssTime
import tech.mmarca.openvitals.bridge.satellites.Navigation

/**
 * The check on sets made from BKG's broadcast snapshot of 2026-12-22 (GPS 1-6, GLONASS 1-4,
 * Galileo 2-5, BeiDou 19-22) rather than from Huawei's seed, which stays out of the repository:
 * each satellite's broadcast orbit carried to three two-hour slots, written as the converter
 * writes its records. Such a set passes; one fault anywhere refuses it.
 */
class PredictedOrbitsCheckTest {

    private val now = Instant.parse("2026-12-22T17:20:00Z")
    private val unixNow = now.epochSecond
    private val gpsNow = GnssTime.gps(now)
    private val firstSlot = gpsNow / SLOT_SECONDS * SLOT_SECONDS
    private val slots = 3

    private val broadcast = Broadcast().also {
        it.add(javaClass.getResourceAsStream("/satellites/brdc_2026-12-22T1743Z.rnx")!!.use { s -> s.readBytes().decodeToString() })
    }

    private fun check(files: List<PredictedFile>) = PredictedOrbitsCheck.check(files, broadcast, unixNow, minSlots = slots)

    @Test
    fun `a set where every satellite is where the broadcast puts it passes`() {
        val notes = check(set())

        assertThat(notes).hasSize(5)
        assertThat(notes.first()).startsWith("GPS: 3 slots, up to 6 satellites, 6 checked against the broadcast")
        assertThat(notes.last()).startsWith("GLONASS: 3 slots, up to 4 satellites, 4 checked against the broadcast")
    }

    @Test
    fun `a GPS orbit kilometres off is refused`() {
        val refused = assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(set(gpsMeanAnomalyError = 1e-4)) }

        assertThat(refused.message).startsWith("HW_PGNSS_GPS 1")
    }

    @Test
    fun `GLONASS read eighteen seconds out, as a leap-second slip would, is refused against the broadcast`() {
        val refused = assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(set(glonassSecondsOut = 18)) }

        assertThat(refused.message).contains("from where the broadcast puts it")
    }

    @Test
    fun `a GLONASS block labelled with the wrong quarter hour is refused`() {
        val files = set().toMutableList()
        val glonass = files[1].bytes.copyOf()
        val record = PredictedOrbits.INDEX_BYTES + GLONASS_BLOCK_BYTES + BLOCK_COUNT_BYTES
        glonass[record + GlonassLayout.SLOT_OF_DAY] = (glonass[record + GlonassLayout.SLOT_OF_DAY] + 1).toByte()
        files[1] = PredictedFile(files[1].name, glonass)

        val refused = assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(files) }

        assertThat(refused.message).contains("a record's time is not its block's")
    }

    @Test
    fun `an index pointing at the wrong block, files out of order and a seed ending too soon are refused`() {
        val files = set()
        val gps = files[0].bytes.copyOf().also { putU32(it, 4, PredictedOrbits.INDEX_BYTES + 1L) }
        val extra = files[5].bytes.copyOf().also { putU32(it, it.size - 12, gpsNow + SECONDS_PER_DAY) }

        assertThat(assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(listOf(PredictedFile(files[0].name, gps)) + files.drop(1)) }.message)
            .contains("points at the wrong block")
        assertThat(assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(files.reversed()) }.message)
            .contains("not the six")
        assertThat(assertThrows(PredictedOrbitsCheck.Refused::class.java) { check(files.dropLast(1) + PredictedFile(files[5].name, extra)) }.message)
            .contains("does not cover")
    }

    @Test
    fun `a GLONASS state carried half an hour on lands within metres of the next broadcast one`() {
        val (before, after) = broadcast.records.getValue(GnssSystem.GLONASS to 1).let { it.first() to it.last() }
        val carried = OrbitPositions.glonass(state(before, "x"), state(before, "vx"), state(before, "ax"), after.epoch - before.epoch)

        assertThat(after.epoch - before.epoch).isEqualTo(1800.0)
        assertThat(OrbitPositions.distance(carried, DoubleArray(3) { state(after, "x")[it] * 1000 })).isLessThan(20.0)
    }

    private fun state(n: Navigation, first: String): DoubleArray {
        val axis = first.dropLast(1)
        return doubleArrayOf(n.get("${axis}x"), n.get("${axis}y"), n.get("${axis}z"))
    }

    /** The six files, from the broadcast orbits; the arguments put faults in them. */
    private fun set(gpsMeanAnomalyError: Double = 0.0, glonassSecondsOut: Long = 0): List<PredictedFile> {
        val files = HashMap<String, ByteArray>()
        for (c in listOf(Constellation.GPS, Constellation.GALILEO, Constellation.BEIDOU, Constellation.QZSS)) {
            // QZSS is not in the snapshot: GPS's orbits stand in for it.
            val source = if (c == Constellation.QZSS) Constellation.GPS else c
            files[PredictedOrbits.fileName(c)] = keplerFile(c, source, if (c == Constellation.GPS) gpsMeanAnomalyError else 0.0)
        }
        files[PredictedOrbits.fileName(Constellation.GLONASS)] = glonassFile(glonassSecondsOut)
        files[PredictedOrbits.EXTRA_FILE] = ByteArray(EXTRA_FILE_BYTES).also {
            putU32(it, it.size - 16, gpsNow - 3_600)
            putU32(it, it.size - 12, gpsNow + 7 * SECONDS_PER_DAY)
        }
        return PredictedOrbits.FILE_NAMES.map { PredictedFile(it, files.getValue(it)) }
    }

    private fun system(c: Constellation) = when (c) {
        Constellation.GALILEO -> GnssSystem.GALILEO
        Constellation.BEIDOU -> GnssSystem.BEIDOU
        else -> GnssSystem.GPS
    }

    private fun keplerFile(c: Constellation, source: Constellation, meanAnomalyError: Double): ByteArray {
        val size = blockBytes(c)
        val index = ByteArray(PredictedOrbits.INDEX_BYTES)
        val lag = if (c == Constellation.BEIDOU) BDT_OFFSET_SECONDS else 0
        val navigations = (1..36).mapNotNull { broadcast.nearestToe(system(source), it, gpsNow.toDouble())?.takeIf(Navigation::healthy) }
        val blocks = (0 until slots).map { k ->
            val time = firstSlot + lag + (k + 1) * SLOT_SECONDS
            writeIndexSlot(index, k, time, PredictedOrbits.INDEX_BYTES + k.toLong() * size, size.toLong())
            ByteArray(size).also { block ->
                block[0] = navigations.size.toByte()
                navigations.forEachIndexed { i, n ->
                    val orbit = carried(source, n, time - n.toe())
                    orbit.meanAnomaly += meanAnomalyError
                    encodeRecord(c, orbit, time - lag, n.svid, false, block, BLOCK_COUNT_BYTES + i * recordBytes(c))
                }
            }
        }
        return index + blocks.reduce(ByteArray::plus)
    }

    /** A broadcast orbit moved to a reference time [dt] seconds later: the same path, its angles carried on. */
    private fun carried(c: Constellation, n: Navigation, dt: Double): BroadcastOrbit {
        val gm = if (c == Constellation.GPS) 3.986005e14 else 3.986004418e14
        val a = n.get("sqrt_a") * n.get("sqrt_a")
        return BroadcastOrbit().apply {
            sqrtA = n.get("sqrt_a")
            eccentricity = n.get("ecc")
            inclination = n.get("i0") + n.get("idot") * dt
            ascendingNode = n.get("omega0") + n.get("omegadot") * dt
            perigee = n.get("omega")
            meanAnomaly = n.get("m0") + (sqrt(gm / (a * a * a)) + n.get("delta_n")) * dt
            meanMotionDelta = n.get("delta_n")
            ascendingNodeRate = n.get("omegadot")
            inclinationRate = n.get("idot")
            cuc = n.get("cuc"); cus = n.get("cus"); crc = n.get("crc"); crs = n.get("crs"); cic = n.get("cic"); cis = n.get("cis")
        }
    }

    private fun glonassFile(secondsOut: Long): ByteArray {
        val index = ByteArray(PredictedOrbits.INDEX_BYTES)
        val blocks = (0 until slots * 8).map { j ->
            val utc = firstSlot + j * GLONASS_STEP_SECONDS
            if (j % 8 == 7) writeIndexSlot(index, j / 8, firstSlot + SECONDS_PER_HOUR + (j / 8) * SLOT_SECONDS, PredictedOrbits.INDEX_BYTES + (j / 8).toLong() * GLONASS_SLOT_BYTES, GLONASS_SLOT_BYTES.toLong())
            val gps = GnssTime.gps(utc + GnssTime.GPS_EPOCH_UNIX) + secondsOut
            ByteArray(GLONASS_BLOCK_BYTES).also { block ->
                block[0] = 4
                for (svid in 1..4) {
                    val n = broadcast.records.getValue(GnssSystem.GLONASS to svid).minBy { kotlin.math.abs(it.epoch - gps) }
                    val position = OrbitPositions.glonass(state(n, "x"), state(n, "vx"), state(n, "ax"), gps - n.epoch)
                    // The velocity from a second's step either side, close enough for a record.
                    val ahead = OrbitPositions.glonass(state(n, "x"), state(n, "vx"), state(n, "ax"), gps - n.epoch + 1)
                    val behind = OrbitPositions.glonass(state(n, "x"), state(n, "vx"), state(n, "ax"), gps - n.epoch - 1)
                    val velocity = DoubleArray(3) { (ahead[it] - behind[it]) / 2 }
                    encodeGlonassRecord(svid, utc + GLONASS_UTC_OFFSET_SECONDS, 0.0, 0.0, position, velocity, state(n, "ax"), block, BLOCK_COUNT_BYTES + (svid - 1) * GLONASS_RECORD_BYTES)
                }
            }
        }
        return index + blocks.reduce(ByteArray::plus)
    }
}
