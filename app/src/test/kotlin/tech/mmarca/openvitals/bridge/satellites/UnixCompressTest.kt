package tech.mmarca.openvitals.bridge.satellites

import com.google.common.truth.Truth.assertThat
import java.security.MessageDigest
import org.junit.Test

/** A `.Z` file as Unix compress writes it, checked by gzip, read back whole. */
class UnixCompressTest {

    private fun resource(name: String): ByteArray = javaClass.getResourceAsStream("/satellites/$name")!!.use { it.readBytes() }

    @Test
    fun `the start of a broadcast file comes back as it was, across the code widths`() {
        val compressed = resource("brdc_head.rnx.Z")
        assertThat(UnixCompress.isCompressed(compressed)).isTrue()

        val plain = UnixCompress.decompress(compressed)

        assertThat(plain).isEqualTo(resource("brdc_head.rnx"))
        val digest = MessageDigest.getInstance("SHA-256").digest(plain).joinToString("") { "%02x".format(it) }
        assertThat(digest).isEqualTo("f9313eb5fda5b03fd8d042b2765133f92908b6cff2840c835ba49d1f9644f7ff")
    }
}
