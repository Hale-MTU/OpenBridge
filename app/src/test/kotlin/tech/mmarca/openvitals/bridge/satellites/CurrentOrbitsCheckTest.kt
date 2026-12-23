package tech.mmarca.openvitals.bridge.satellites

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.time.Instant
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The check on the current orbits, over BKG's broadcast snapshot of 2026-12-22 (GPS 1-6, GLONASS
 * 1-4, BeiDou 19-22, Galileo 2-5, each with a broadcast before): the file made from it passes, a
 * satellite that does not agree with itself is left out, and a fault in the finished file refuses it.
 */
class CurrentOrbitsCheckTest {

    private val now = Instant.parse("2026-12-22T17:20:00Z")
    private val gpsNow = GnssTime.gps(now).toDouble()

    private val broadcast = Broadcast().also {
        it.add(javaClass.getResourceAsStream("/satellites/brdc_2026-12-22T1743Z.rnx")!!.use { s -> s.readBytes().decodeToString() })
    }

    private fun build() = Agnss.build(broadcast, now)

    private fun check(agnss: ByteArray) = CurrentOrbitsCheck.check(agnss, broadcast, now)

    private fun satellites(agnss: ByteArray, message: Int): List<Int> =
        Rtcm.payloads(agnss).map(RtcmMessage::decode).filter { it.number == message }
            .map { it.values.getValue(if (message == 1020) "slot" else "prn").toInt() }

    /** Changes the ephemeris a watch would be sent for a satellite, as a bad download would. */
    private fun alter(system: GnssSystem, svid: Int, field: String, change: (Double) -> Double) {
        val chosen = broadcast.nearestToe(system, svid, gpsNow)!!
        val records = broadcast.records.getValue(system to svid)
        records[records.indexOf(chosen)] =
            Navigation(system, svid, chosen.epoch, chosen.systemEpoch, chosen.values + (field to change(chosen.get(field))))
    }

    /** The file, with one satellite's message written with a field changed. */
    private fun rewritten(agnss: ByteArray, message: Int, field: String, change: (Double) -> Double): ByteArray {
        val out = ByteArrayOutputStream()
        var done = false
        for (payload in Rtcm.payloads(agnss)) {
            val m = RtcmMessage.decode(payload)
            val values = if (m.number == message && !done) m.values + (field to change(m.values.getValue(field))) else m.values
            done = done || m.number == message
            out.write(Rtcm.frame(RtcmMessage(m.number, values).encode()))
        }
        return out.toByteArray()
    }

    private fun refusal(agnss: ByteArray): String =
        assertThrows(CurrentOrbitsCheck.Refused::class.java) { check(agnss) }.message!!

    @Test
    fun `a file made from the broadcast passes, every satellite in it checked`() {
        val (agnss, _) = build()

        val notes = check(agnss)

        assertThat(notes.map { it.substringBefore(" satellites") }).containsExactly(
            "GPS: ${satellites(agnss, 1019).size}", "GLONASS: ${satellites(agnss, 1020).size}",
            "BEIDOU: ${satellites(agnss, 1042).size}", "GALILEO: ${satellites(agnss, 1046).size}",
        )
        assertThat(satellites(agnss, 1019)).isNotEmpty()
    }

    @Test
    fun `a satellite that is not where its broadcast before puts it is left out, and the others are sent`() {
        val before = build().first
        alter(GnssSystem.BEIDOU, 20, "m0") { it + 1e-4 }

        val (agnss, notes) = build()

        assertThat(satellites(before, 1042)).contains(20)
        assertThat(satellites(agnss, 1042)).isEqualTo(satellites(before, 1042) - 20)
        assertThat(satellites(agnss, 1019)).isEqualTo(satellites(before, 1019))
        assertThat(notes).contains("BEIDOU: 1 left out, not where the broadcast before puts it")
        check(agnss)
    }

    @Test
    fun `a satellite whose clock jumped is left out too`() {
        val gps = satellites(build().first, 1019).first()
        alter(GnssSystem.GPS, gps, "af0") { it + 1e-6 }

        assertThat(satellites(build().first, 1019)).doesNotContain(gps)
    }

    @Test
    fun `an orbit that turns at the wrong rate shows against a broadcast an hour older`() {
        val galileo = satellites(build().first, 1046).first()
        // The rate left in radians where semicircles were meant: 100 m off in five minutes, 600 m in half an hour.
        alter(GnssSystem.GALILEO, galileo, "omegadot") { it * Math.PI }

        assertThat(satellites(build().first, 1046)).doesNotContain(galileo)
    }

    @Test
    fun `three satellites out of place refuse the download`() {
        for (svid in satellites(build().first, 1046).take(3)) alter(GnssSystem.GALILEO, svid, "omega0") { it + 1e-4 }

        val refused = assertThrows(IllegalArgumentException::class.java) { build() }

        assertThat(refused.message).isEqualTo("3 satellites are not where their broadcasts before put them")
    }

    @Test
    fun `a satellite with no healthy broadcast before is left out`() {
        val gps = satellites(build().first, 1019).first()
        val chosen = broadcast.nearestToe(GnssSystem.GPS, gps, gpsNow)!!
        broadcast.records.getValue(GnssSystem.GPS to gps).filter { it !== chosen }.forEach { it.unhealthyCopy = true }

        val (agnss, notes) = build()

        assertThat(satellites(agnss, 1019)).doesNotContain(gps)
        assertThat(notes).contains("GPS: 1 left out with no broadcast before to be checked against")
    }

    @Test
    fun `a finished file with an orbit, a clock or a time written wrong is refused`() {
        val agnss = build().first

        assertThat(refusal(rewritten(agnss, 1019, "m0") { it + 1e-4 })).startsWith("GPS ")
        // An angle left in radians, and a clock with its sign not turned.
        assertThat(refusal(rewritten(agnss, 1046, "omegadot") { it * Math.PI })).startsWith("GALILEO ")
        assertThat(refusal(rewritten(agnss, 1020, "tau_n") { -it })).startsWith("GLONASS ")
        assertThat(refusal(rewritten(agnss, 1020, "tb") { it - 900 })).startsWith("GLONASS ")
        assertThat(refusal(rewritten(agnss, 1042, "toe") { it + 1_800 })).startsWith("BEIDOU ")
        // A field a few metres' worth out, as one read at the wrong scale is, is still not the download's.
        assertThat(refusal(rewritten(agnss, 1019, "crs") { it + 10 })).contains("from the download it was made from")
        assertThat(refusal(rewritten(agnss, 1019, "sqrt_a") { it / 2 })).contains("no satellite flies that orbit")
    }
}
