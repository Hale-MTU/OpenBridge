package tech.mmarca.openvitals.bridge.satellites

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** RTCM 3 messages and framing, against the published Klobuchar vector the reference tests too. */
class RtcmTest {

    @Test
    fun `the GPS ionosphere message is the published bytes, and a flipped bit fails its CRC`() {
        val names = listOf("alpha0", "alpha1", "alpha2", "alpha3", "beta0", "beta1", "beta2", "beta3", "tag")
        val values = listOf(1.0245e-8, 2.2352e-8, -5.9605e-8, -1.1921e-7, 9.4208e4, 9.8304e4, -1.3107e5, -5.2429e5, 6.0)
        val frame = Rtcm.frame(RtcmMessage(4056, names.zip(values).toMap()).encode())

        assertThat(frame.map { it.toInt() and 0xFF }).containsExactly(
            0xD3, 0, 0x0B, 0xFD, 0x80, 6, 0x0B, 3, 0xFF, 0xFE, 0x2E, 6, 0xFE, 0xF8, 0x49, 0xCF, 0x19,
        ).inOrder()
        val flipped = frame.copyOf().also { it[5] = (it[5].toInt() xor 1).toByte() }
        assertThrows(IllegalArgumentException::class.java) { Rtcm.payloads(flipped) }
    }

    @Test
    fun `fields cross byte boundaries both ways, and values past their width are refused`() {
        val writer = BitWriter()
        writer.unsigned(3, 5)
        writer.signed(13, -4096)
        writer.signMagnitude(9, -255)
        writer.signed(8, -50)
        val reader = BitReader(writer.finish())
        assertThat(reader.unsigned(3)).isEqualTo(5)
        assertThat(reader.signed(13)).isEqualTo(-4096)
        assertThat(reader.signMagnitude(9)).isEqualTo(-255)
        assertThat(reader.signed(8)).isEqualTo(-50)

        assertThrows(IllegalArgumentException::class.java) { BitWriter().signed(8, 128) }
        assertThrows(IllegalArgumentException::class.java) { BitWriter().unsigned(8, 256) }
        assertThrows(IllegalArgumentException::class.java) { BitWriter().signMagnitude(8, -128) }
    }
}
