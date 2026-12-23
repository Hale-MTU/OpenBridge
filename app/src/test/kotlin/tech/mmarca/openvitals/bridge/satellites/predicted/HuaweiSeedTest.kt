package tech.mmarca.openvitals.bridge.satellites.predicted

import com.google.common.truth.Truth.assertThat
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertThrows
import org.junit.Test

/** Huawei's answer read, the file checked whole, and the week it covers. */
class HuaweiSeedTest {

    private val hash = "a".repeat(64)

    private fun answer(url: String = "https://configdownload-dre.dbankcdn.com/update/Higeo/$hash/HiEE.dat", signature: String = hash) =
        """[{"downloadUrl":"$url","ver":"20261223060319","signature":"$signature","fileId":"HW_EE"}]"""

    @Test
    fun `the answer gives the file's address on Huawei's download servers, its version and signature`() {
        val source = HuaweiSeed.source(answer())

        assertThat(source.url).isEqualTo("https://configdownload-dre.dbankcdn.com/update/Higeo/$hash/HiEE.dat")
        assertThat(source.version).isEqualTo("20261223060319")
        assertThat(source.signature).isEqualTo(hash)
    }

    @Test
    fun `an answer pointing elsewhere, over plain HTTP, or listing two files is refused`() {
        assertThrows(IllegalArgumentException::class.java) { HuaweiSeed.source(answer(url = "https://example.org/HiEE.dat")) }
        assertThrows(IllegalArgumentException::class.java) { HuaweiSeed.source(answer(url = "http://configdownload-dre.dbankcdn.com/HiEE.dat")) }
        assertThrows(IllegalArgumentException::class.java) { HuaweiSeed.source(answer().dropLast(1) + "," + answer().drop(1)) }
        assertThrows(IllegalArgumentException::class.java) { HuaweiSeed.source(answer(signature = "not-a-hash")) }
    }

    @Test
    fun `the file is whole when its SHA-256 followed by the version is the signature`() {
        val bytes = "seed".toByteArray()
        val signature = MessageDigest.getInstance("SHA-256").digest(bytes + "20261223060319".toByteArray()).joinToString("") { "%02x".format(it) }
        val source = HuaweiSeed.source(answer(signature = signature))

        assertThat(HuaweiSeed.whole(bytes, source)).isTrue()
        assertThat(HuaweiSeed.whole("seeds".toByteArray(), source)).isFalse()
    }

    @Test
    fun `the seed covers the week its seedInfo gives, and must reach three days past the slot`() {
        val start = 1_482_034_096L
        val end = start + 7 * 86_400
        val info = ByteArray(9).also {
            for (i in 0 until 4) {
                it[i] = (start shr (24 - 8 * i)).toByte()
                it[4 + i] = (end shr (24 - 8 * i)).toByte()
            }
            it[8] = 18
        }
        val seed = "{\"HiEE\":[{\"seedInfo\":\"${Base64.getEncoder().encodeToString(info)}\"},{\"gpsNav\":\"AA==\"}]}".toByteArray()

        val window = HuaweiSeed.window(seed)!!
        assertThat(window).isEqualTo(start..end)
        assertThat(HuaweiSeed.covers(window, start + 7_200)).isTrue()
        // An hour after it starts, the slot began before it.
        assertThat(HuaweiSeed.covers(window, (start / 7_200 + 1) * 7_200 - 1)).isFalse()
        // Five days on, three more do not fit.
        assertThat(HuaweiSeed.covers(window, start + 5 * 86_400)).isFalse()
        assertThat(HuaweiSeed.window("{}".toByteArray())).isNull()
    }
}
