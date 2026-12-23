package tech.mmarca.openvitals.bridge.satellites.predicted

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import tech.mmarca.openvitals.bridge.satellites.Broadcast

/**
 * The port against huac's own output, on Huawei's real files. Each folder under
 * OPENBRIDGE_PGNSS_REFERENCE holds a HiEE.dat, a `time` file (Unix seconds) and the six files huac
 * built from them at that time; one with a `brdc.rnx` (BKG's broadcast orbits of that time) is
 * checked as the phone would check it. Huawei's files stay out of the repository, so without the
 * variable this test is skipped.
 *
 * The files must match byte for byte, with one allowance: C's and Java's trigonometry can differ
 * in the last bit, and on the nearly circular Galileo and BeiDou orbits that moves a few units
 * between the mean anomaly and the argument of perigee, whose sum fixes where the satellite is.
 * Those two fields may differ where the satellite's position stays within 10 cm: one unit of an
 * angle field moves a satellite 4 cm, so that is a couple of units, the files' own resolution.
 */
class PredictedOrbitsReferenceTest {

    private companion object {
        const val RESOLUTION_METRES = 0.1
    }

    private val anglesBySystem = mapOf(
        Constellation.GPS to listOf(GpsLayout.MEAN_ANOMALY, GpsLayout.PERIGEE),
        Constellation.GALILEO to listOf(GalileoQzssLayout.MEAN_ANOMALY, GalileoQzssLayout.PERIGEE),
        Constellation.QZSS to listOf(GalileoQzssLayout.MEAN_ANOMALY, GalileoQzssLayout.PERIGEE),
        Constellation.BEIDOU to listOf(BeidouLayout.MEAN_ANOMALY, BeidouLayout.PERIGEE),
    )

    @Test
    fun `the port builds what huac builds, and the files pass the check`() {
        val root = System.getenv("OPENBRIDGE_PGNSS_REFERENCE")?.let(::File)
        assumeTrue(root != null && root.isDirectory)
        val cases = root!!.listFiles { f -> f.isDirectory && File(f, "HiEE.dat").isFile }!!.sortedBy { it.name }
        assumeTrue(cases.isNotEmpty())
        val faults = ArrayList<String>()
        for (case in cases) {
            val time = File(case, "time").readText().trim().toLong()
            val started = System.nanoTime()
            val built = PredictedOrbits.build(File(case, "HiEE.dat").readBytes(), time)
            println("${case.name}: built in ${(System.nanoTime() - started) / 1_000_000} ms")
            if (built == null) {
                faults += "${case.name}: not built"
                continue
            }
            for (file in built) {
                val expected = File(case, file.name).readBytes()
                compare(case.name, file.name, expected, file.bytes)?.let { faults += it }
            }
            File(case, "brdc.rnx").takeIf { it.isFile }?.let { rinex ->
                val broadcast = Broadcast().also { it.add(rinex.readText()) }
                runCatching { PredictedOrbitsCheck.check(built, broadcast, time) }
                    .onSuccess { checked -> checked.notes.forEach { println("${case.name} $it") } }
                    .onFailure { faults += "${case.name}: refused, ${it.message}" }
            }
        }
        assertWithMessage(faults.joinToString("\n")).that(faults).isEmpty()
    }

    private fun compare(case: String, name: String, expected: ByteArray, actual: ByteArray): String? {
        if (expected.size != actual.size) return "$case $name: ${actual.size} bytes, huac ${expected.size}"
        if (expected.contentEquals(actual)) return null
        val c = Constellation.entries.firstOrNull { it != Constellation.GLONASS && PredictedOrbits.fileName(it) == name }
            ?: return "$case $name differs"
        val angles = anglesBySystem.getValue(c)
        val block = blockBytes(c)
        val stride = recordBytes(c)
        var offset = PredictedOrbits.INDEX_BYTES
        if (!expected.copyOfRange(0, offset).contentEquals(actual.copyOfRange(0, offset))) return "$case $name: index differs"
        while (offset < expected.size) {
            if (expected[offset] != actual[offset]) return "$case $name: block at $offset counts differ"
            for (i in 0 until (expected[offset].toInt() and 0xFF)) {
                val at = offset + BLOCK_COUNT_BYTES + i * stride
                val a = expected.copyOfRange(at, at + stride)
                val b = actual.copyOfRange(at, at + stride)
                if (a.contentEquals(b)) continue
                for (field in angles) for (j in 0 until 4) { a[field + j] = 0; b[field + j] = 0 }
                if (!a.contentEquals(b)) return "$case $name: record at $at differs outside its angles"
                val ka = PredictedOrbitsCheck.decodeKepler(c, expected, at)
                val kb = PredictedOrbitsCheck.decodeKepler(c, actual, at)
                for (tk in listOf(-SLOT_SECONDS.toDouble(), 0.0, SLOT_SECONDS.toDouble())) {
                    val gap = OrbitPositions.distance(OrbitPositions.kepler(ka, tk), OrbitPositions.kepler(kb, tk))
                    if (gap > RESOLUTION_METRES) return "$case $name: record at $at puts its satellite %.3f m from huac's".format(gap)
                }
            }
            offset += block
        }
        return null
    }
}
