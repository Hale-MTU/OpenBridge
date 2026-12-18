package tech.mmarca.openvitals.bridge.maps

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertThrows
import org.junit.Test

class MirrorClientTest {
    private val folder: File = Files.createTempDirectory("maps").toFile()
    private val target = File(folder, "andorra/andorra.map")
    private val part = File(target.path + ".part")
    private val etag = File(target.path + ".etag")

    private class FakeMirror(private val answer: (Map<String, String>) -> MirrorResponse) : MirrorTransport {
        val asked = mutableListOf<Map<String, String>>()

        override fun get(url: String, headers: Map<String, String>): MirrorResponse {
            asked += headers
            return answer(headers)
        }
    }

    private fun response(status: Int, body: String, vararg headers: Pair<String, String>) =
        MirrorResponse(status, mapOf(*headers), ByteArrayInputStream(body.toByteArray()))

    @Test
    fun `a whole download lands under the target name, and no part is left`() {
        val mirror = FakeMirror { response(200, "0123456789", "Content-Length" to "10", "ETag" to "\"v1\"") }

        val result = MirrorClient(mirror).download("https://mirror/andorra.map", target)

        assertThat(result).isEqualTo(DownloadResult.Done(10))
        assertThat(target.readText()).isEqualTo("0123456789")
        assertThat(part.exists()).isFalse()
        assertThat(etag.exists()).isFalse()
    }

    @Test
    fun `a stopped download resumes with the rest of the same version`() {
        target.parentFile!!.mkdirs()
        part.writeText("01234")
        etag.writeText("\"v1\"")
        val mirror = FakeMirror { response(206, "56789", "Content-Range" to "bytes 5-9/10", "ETag" to "\"v1\"") }

        val result = MirrorClient(mirror).download("https://mirror/andorra.map", target)

        assertThat(mirror.asked.single()).containsExactly("Range", "bytes=5-", "If-Range", "\"v1\"")
        assertThat(result).isEqualTo(DownloadResult.Done(10))
        assertThat(target.readText()).isEqualTo("0123456789")
    }

    @Test
    fun `a newer file on the mirror starts the download over`() {
        target.parentFile!!.mkdirs()
        part.writeText("old-part")
        etag.writeText("\"v1\"")
        val mirror = FakeMirror { response(200, "fresh", "Content-Length" to "5", "ETag" to "\"v2\"") }

        MirrorClient(mirror).download("https://mirror/andorra.map", target)

        assertThat(target.readText()).isEqualTo("fresh")
    }

    @Test
    fun `a part without its version is not trusted`() {
        target.parentFile!!.mkdirs()
        part.writeText("01234")
        val mirror = FakeMirror { response(200, "0123456789", "Content-Length" to "10") }

        MirrorClient(mirror).download("https://mirror/andorra.map", target)

        assertThat(mirror.asked.single()).isEmpty()
        assertThat(target.readText()).isEqualTo("0123456789")
    }

    @Test
    fun `a connection that ends early keeps the part for the next try`() {
        val mirror = FakeMirror { response(200, "01234", "Content-Length" to "10", "ETag" to "\"v1\"") }

        assertThrows(IOException::class.java) { MirrorClient(mirror).download("https://mirror/andorra.map", target) }

        assertThat(target.exists()).isFalse()
        assertThat(part.readText()).isEqualTo("01234")
        assertThat(etag.readText()).isEqualTo("\"v1\"")
    }

    @Test
    fun `a tile the mirror does not have is open sea`() {
        val mirror = FakeMirror { response(404, "") }

        assertThat(MirrorClient(mirror).download("https://mirror/N00W030.hgt.zip", target)).isEqualTo(DownloadResult.NotFound)
        assertThat(target.exists()).isFalse()
    }

    @Test
    fun `a map's info comes from its first bytes and the range's total`() {
        val header = ByteArray(MapsforgeHeader.HeaderBytes)
        "mapsforge binary OSM".toByteArray().copyInto(header)
        java.nio.ByteBuffer.wrap(header).putLong(36, 1_796_370_068_286L)
        val mirror = FakeMirror {
            MirrorResponse(206, mapOf("Content-Range" to "bytes 0-59/2553519"), ByteArrayInputStream(header))
        }

        val info = MirrorClient(mirror).mapInfo("europe/andorra.map")

        assertThat(mirror.asked.single()).containsExactly("Range", "bytes=0-59")
        assertThat(info.sizeBytes).isEqualTo(2553519L)
        assertThat(info.box).isEqualTo(BoundingBox(0.0, 0.0, 0.0, 0.0))
        assertThat(info.createdMillis).isEqualTo(1_796_370_068_286L)
    }
}
