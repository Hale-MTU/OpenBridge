package tech.mmarca.openvitals.bridge.satellites

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import kotlin.math.PI
import org.junit.Assert.assertThrows
import org.junit.Test

/** Assistance data made from a slice of BKG's broadcast snapshot of 2026-12-22, at 17:20 UTC. */
class AgnssTest {

    private val now = Instant.parse("2026-12-22T17:20:00Z")

    private fun broadcast() = Broadcast().also {
        it.add(javaClass.getResourceAsStream("/satellites/brdc_2026-12-22T1743Z.rnx")!!.use { stream -> stream.readBytes().decodeToString() })
    }

    @Test
    fun `each system's freshest healthy ephemeris becomes its RTCM message, and the file checks fresh`() {
        val (bytes, _) = Agnss.build(broadcast(), now)

        Agnss.validateFresh(bytes, now)
        val messages = Rtcm.payloads(bytes).map(RtcmMessage::decode)
        assertThat(messages.map { it.number }.toSet()).containsAtLeast(1019, 1020, 1042, 1046)
        // Each satellite once: GPS 1-6, GLONASS 1-4, BeiDou 19-22, Galileo 2-5, where healthy.
        assertThat(messages.filter { it.number == 1019 }.map { it.values.getValue("prn").toInt() }).isEqualTo(messages.filter { it.number == 1019 }.map { it.values.getValue("prn").toInt() }.distinct())
        assertThat(messages.count { it.number == 1019 }).isAtMost(6)
    }

    @Test
    fun `a GPS ephemeris carries the RINEX values in RTCM's units, angles in semicircles`() {
        val broadcast = broadcast()
        val gps = GnssTime.gps(now).toDouble()
        val navigation = broadcast.nearestToe(GnssSystem.GPS, 1, gps)!!
        val message = RtcmMessage.decode(Rtcm.payloads(Rtcm.frame(Agnss.fromNavigation(navigation).encode())).single())

        assertThat(message.values.getValue("sqrt_a")).isWithin(1e-5).of(navigation.get("sqrt_a"))
        assertThat(message.values.getValue("ecc")).isWithin(1e-9).of(navigation.get("ecc"))
        assertThat(message.values.getValue("m0")).isWithin(1e-9).of(navigation.get("m0") / PI)
        assertThat(message.values.getValue("toe")).isEqualTo(navigation.get("toe"))
        assertThat(message.values.getValue("week")).isEqualTo(Math.floorMod(Math.floorDiv(navigation.toe().toLong(), 604_800L), 1024L).toDouble())
    }

    @Test
    fun `a Galileo satellite gives its F-NAV record, and an old snapshot is refused`() {
        val broadcast = broadcast()
        val galileo = broadcast.nearestToe(GnssSystem.GALILEO, 2, GnssTime.gps(now).toDouble())!!
        assertThat(galileo.get("data_sources").toInt() and 2).isEqualTo(2)

        val (bytes, _) = Agnss.build(broadcast, now)
        // Four hours on, GLONASS's and GPS's ephemerides are out of date.
        assertThrows(IllegalArgumentException::class.java) { Agnss.validateFresh(bytes, now.plusSeconds(4 * 3_600)) }
    }

    @Test
    fun `GPS time counts the leap seconds since 1980`() {
        assertThat(GnssTime.gps(Instant.parse("1980-01-06T00:00:00Z"))).isEqualTo(0)
        assertThat(GnssTime.gps(Instant.parse("2017-01-01T00:00:00Z")) - GnssTime.gps(Instant.parse("2016-12-31T23:59:59Z"))).isEqualTo(2)
        assertThat(GnssTime.unix(GnssTime.gps(now))).isEqualTo(now.epochSecond)
    }
}
