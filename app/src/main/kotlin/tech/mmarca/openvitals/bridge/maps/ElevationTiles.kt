package tech.mmarca.openvitals.bridge.maps

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** The area a map covers, in degrees. */
data class BoundingBox(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

/**
 * A Mapsforge `.map` file starts with its area: after the 20-byte magic "mapsforge binary OSM",
 * the header size (4 bytes), the file version (4), the file size (8) and the creation date (8),
 * four big-endian ints in microdegrees: min latitude, min longitude, max latitude, max longitude.
 * The first [HeaderBytes] bytes of the file hold all of it, so a range request is enough.
 */
object MapsforgeHeader {
    const val HeaderBytes = 60
    private const val Magic = "mapsforge binary OSM"
    private const val CreatedOffset = 36
    private const val BoxOffset = 44

    fun boundingBox(bytes: ByteArray): BoundingBox? {
        if (!isMap(bytes)) return null
        val buffer = ByteBuffer.wrap(bytes, BoxOffset, 16).order(ByteOrder.BIG_ENDIAN)
        val box = BoundingBox(
            minLat = buffer.int / 1e6,
            minLon = buffer.int / 1e6,
            maxLat = buffer.int / 1e6,
            maxLon = buffer.int / 1e6,
        )
        val valid = box.minLat in -90.0..90.0 && box.maxLat in -90.0..90.0 &&
            box.minLon in -180.0..180.0 && box.maxLon in -180.0..180.0 &&
            box.minLat <= box.maxLat && box.minLon <= box.maxLon
        return box.takeIf { valid }
    }

    /** When the map was made, in milliseconds since 1970: two builds of a region differ in it. */
    fun createdMillis(bytes: ByteArray): Long? {
        if (!isMap(bytes)) return null
        return ByteBuffer.wrap(bytes, CreatedOffset, 8).order(ByteOrder.BIG_ENDIAN).long.takeIf { it > 0 }
    }

    private fun isMap(bytes: ByteArray): Boolean =
        bytes.size >= HeaderBytes && String(bytes, 0, Magic.length, Charsets.US_ASCII) == Magic
}

/**
 * SRTM tiles: one per one-degree cell, named by its south-west corner, `N45E007` for 45 to 46 N
 * and 7 to 8 E. The mirror keeps them as `N45/N45E007.hgt.zip`; a cell of open sea has none.
 */
object ElevationTiles {
    /** More than this many is a region too large to cover; a smaller one of the mirror fits. */
    const val MaxTiles = 400

    /** About what one zipped 3 arc-second tile weighs on the mirror, for an estimate before the download. */
    const val ApproximateTileBytes = 1_500_000L

    fun tilesFor(box: BoundingBox): List<String> {
        val south = floor(box.minLat).toInt()
        val west = floor(box.minLon).toInt()
        // A box ending on a whole degree does not reach into the next cell.
        val north = max(south, ceil(box.maxLat).toInt() - 1)
        val east = max(west, ceil(box.maxLon).toInt() - 1)
        return buildList {
            for (lat in south..north.coerceAtMost(89)) {
                for (lon in west..east.coerceAtMost(179)) add(name(lat, lon))
            }
        }
    }

    fun name(lat: Int, lon: Int): String =
        String.format(
            Locale.ROOT,
            "%s%02d%s%03d",
            if (lat < 0) "S" else "N",
            kotlin.math.abs(lat),
            if (lon < 0) "W" else "E",
            kotlin.math.abs(lon),
        )

    fun path(tile: String): String = "${tile.take(3)}/$tile.hgt.zip"

    fun fileName(tile: String): String = "$tile.hgt.zip"
}
