package tech.mmarca.openvitals.bridge.maps

import java.util.Locale

/**
 * Where the maps come from: the Mapsforge files on the mirror of Hochschule Esslingen, the one
 * download.mapsforge.org itself points to for downloads (its own server is "not suitable for mass
 * downloads"). Maps are under [MapsRoot], one `.map` file per region; elevation tiles under
 * [ElevationRoot], one zipped SRTM `.hgt` per one-degree cell, from viewfinderpanoramas.org.
 * Map data © OpenStreetMap contributors, ODbL.
 */
object MapsforgeMirror {
    const val Base = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/"
    const val MapsRoot = "maps/v5/"
    const val ElevationRoot = "maps/dem/dem3/"

    fun mapsUrl(path: String): String = Base + MapsRoot + path

    fun elevationUrl(tile: String): String = Base + ElevationRoot + ElevationTiles.path(tile)

    /**
     * The folders and `.map` files of one directory listing (Apache's index page): its rows,
     * in their order. The parent link, the sort links and any other file are left out.
     */
    fun parseListing(html: String, folder: String): List<MirrorEntry> =
        RowPattern.findAll(html).mapNotNull { match ->
            val href = match.groupValues[1]
            val size = match.groupValues[2].trim()
            when {
                href.contains('/') && !href.endsWith('/') -> null
                href.endsWith('/') -> MirrorEntry.Folder(folder + href)
                href.endsWith(".map", ignoreCase = true) -> MirrorEntry.Map(folder + href, approximateBytes(size))
                else -> null
            }
        }.toList()

    /** "2.4M" as the listing prints it, in bytes; null for "-" or anything else. */
    fun approximateBytes(label: String): Long? {
        val match = SizePattern.matchEntire(label.trim()) ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = when (match.groupValues[2].uppercase(Locale.ROOT)) {
            "" -> 1L
            "K" -> 1L shl 10
            "M" -> 1L shl 20
            "G" -> 1L shl 30
            "T" -> 1L shl 40
            else -> return null
        }
        return (number * unit).toLong()
    }

    /** "europe/bosnia-herzegovina.map" as "Bosnia Herzegovina"; a folder the same, without its slash. */
    fun displayName(path: String): String =
        path.trimEnd('/').substringAfterLast('/').removeSuffix(".map")
            .split('-', '_')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    // <a href="andorra.map">andorra.map</a></td><td align="right">2026-12-04 08:42  </td><td align="right">2.4M</td>
    private val RowPattern = Regex(
        """<a href="([^"?/][^"]*)">[^<]*</a>\s*</td>\s*<td[^>]*>[^<]*</td>\s*<td[^>]*>([^<]*)</td>""",
    )
    private val SizePattern = Regex("""(\d+(?:\.\d+)?)\s*([KMGT]?)""", RegexOption.IGNORE_CASE)
}

/** A row of a mirror listing. [path] is relative to [MapsforgeMirror.MapsRoot]. */
sealed interface MirrorEntry {
    val path: String
    val name: String get() = MapsforgeMirror.displayName(path)

    data class Folder(override val path: String) : MirrorEntry

    /** [approximateBytes] is the listing's rounded size; the download asks for the exact one. */
    data class Map(override val path: String, val approximateBytes: Long?) : MirrorEntry {
        /** The file name without `.map`: the name of its folder on the phone and in OpenVitals. */
        val stem: String get() = path.substringAfterLast('/').removeSuffix(".map")
    }
}
