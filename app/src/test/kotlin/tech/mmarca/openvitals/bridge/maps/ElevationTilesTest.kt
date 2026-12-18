package tech.mmarca.openvitals.bridge.maps

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ElevationTilesTest {

    /** The first 60 bytes of the mirror's andorra.map. */
    private val andorraHeader = (
        "6d617073666f7267652062696e617279204f534d000012940000000500000000" +
            "0026f6af000001a23ffff33e0285de30001406700 28c6c32001cccf9"
        ).replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `a map's header gives its area`() {
        val box = MapsforgeHeader.boundingBox(andorraHeader)!!

        assertThat(box.minLat).isWithin(1e-6).of(42.3276)
        assertThat(box.minLon).isWithin(1e-6).of(1.312368)
        assertThat(box.maxLat).isWithin(1e-6).of(42.757170)
        assertThat(box.maxLon).isWithin(1e-6).of(1.887481)
    }

    @Test
    fun `a map's header gives the time it was made`() {
        // 2026-12-04 07:41:08 UTC, the day the mirror lists for the file.
        assertThat(MapsforgeHeader.createdMillis(andorraHeader)).isEqualTo(1_796_370_068_286L)
    }

    @Test
    fun `a file that is not a Mapsforge map has no area and no date`() {
        val bytes = andorraHeader.copyOf().also { it[0] = 'x'.code.toByte() }

        assertThat(MapsforgeHeader.boundingBox(bytes)).isNull()
        assertThat(MapsforgeHeader.createdMillis(bytes)).isNull()
        assertThat(MapsforgeHeader.boundingBox(andorraHeader.copyOf(40))).isNull()
    }

    @Test
    fun `a region takes every cell its area touches`() {
        val tiles = ElevationTiles.tilesFor(BoundingBox(minLat = 42.3, minLon = 1.3, maxLat = 43.1, maxLon = 2.5))

        assertThat(tiles).containsExactly("N42E001", "N42E002", "N43E001", "N43E002").inOrder()
    }

    @Test
    fun `an area ending on a whole degree stops before the next cell`() {
        assertThat(ElevationTiles.tilesFor(BoundingBox(45.0, 7.0, 46.0, 8.0))).containsExactly("N45E007")
    }

    @Test
    fun `south and west cells are named by their south-west corner`() {
        val tiles = ElevationTiles.tilesFor(BoundingBox(minLat = -12.5, minLon = -77.2, maxLat = -12.1, maxLon = -76.9))

        assertThat(tiles).containsExactly("S13W078", "S13W077").inOrder()
        assertThat(ElevationTiles.path("S13W078")).isEqualTo("S13/S13W078.hgt.zip")
    }
}
