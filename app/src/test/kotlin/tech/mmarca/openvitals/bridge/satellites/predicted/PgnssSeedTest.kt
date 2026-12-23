package tech.mmarca.openvitals.bridge.satellites.predicted

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The seed's reading, and the C arithmetic the port must copy. */
class PgnssSeedTest {

    @Test
    fun `a seed field is the base64 between its tag and the next field, read as bytes`() {
        val text = seedText("{\"HiEE\":[{\"seedInfo\":\"AAEC\"},{\"gpsNav\":\"/w==\"}]}".toByteArray() + byteArrayOf(0, 'x'.code.toByte()))

        assertThat(hasSeedList(text, "\"HiEE\":[")).isTrue()
        assertThat(decodeSeedField(text, "\"seedInfo\":\"")).isEqualTo(byteArrayOf(0, 1, 2))
        assertThat(decodeSeedField(text, "\"gpsNav\":\"")).isEqualTo(byteArrayOf(-1))
        assertThat(decodeSeedField(text, "\"galNav\":\"")).isNull()
        assertThat(text.endsWith("x")).isFalse()
    }

    @Test
    fun `bits are read most significant first, masked unsigned and shifted signed`() {
        val reader = BitReader(byteArrayOf(0b1011_0000.toByte(), 0x7F))

        assertThat(reader.readMasked(4)).isEqualTo(0b1011)
        assertThat(reader.readShifted(4)).isEqualTo(0)
        assertThat(reader.readShifted(4)).isEqualTo(7)
        assertThat(reader.readShifted(4)).isEqualTo(-1)
        assertThat(reader.overran).isFalse()
        reader.readMasked(8)
        assertThat(reader.overran).isTrue()
    }

    @Test
    fun `rounding sends halves away from zero and unsigned sums wrap at 32 bits`() {
        assertThat(llround(2.5)).isEqualTo(3)
        assertThat(llround(-2.5)).isEqualTo(-3)
        assertThat(llround(0.49999999999999994)).isEqualTo(0)
        assertThat(roundToInt64(Double.NaN)).isEqualTo(0)
        assertThat(truncToUint32(-0.5)).isEqualTo(0)
        assertThat(truncToInt32(3e9)).isEqualTo(Int.MAX_VALUE)
        assertThat(u32(5L - 7L)).isEqualTo(0xFFFF_FFFEL)
        assertThat(gpsTimeAt(315_964_800L)).isEqualTo(18)
    }
}
