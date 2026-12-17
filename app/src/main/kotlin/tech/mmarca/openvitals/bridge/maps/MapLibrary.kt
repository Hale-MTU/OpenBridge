package tech.mmarca.openvitals.bridge.maps

import java.io.File

/**
 * The maps on the phone that wait for OpenVitals: one folder per region under [root], holding
 * `<stem>.map` and its elevation tiles `N45E007.hgt.zip`. OpenVitals deletes each file once it
 * has imported it (through the file provider, with the write grant the hand-off gives), so a
 * folder empties itself; what is left is what OpenVitals has not taken yet.
 */
class MapLibrary(private val root: File) {

    fun folder(stem: String): File = File(root, stem)

    fun mapFile(stem: String): File = File(folder(stem), "$stem.map")

    fun tileFile(stem: String, tile: String): File = File(folder(stem), ElevationTiles.fileName(tile))

    /**
     * The regions ready to hand over, except [downloading]. A folder with a part file is a
     * download that stopped; it is left for the next download of the region to finish.
     */
    fun ready(downloading: String? = null): List<MapSet> {
        val folders = root.listFiles { file -> file.isDirectory }.orEmpty().sortedBy { it.name }
        return folders.mapNotNull { folder ->
            val files = folder.listFiles().orEmpty()
            if (files.isEmpty()) {
                folder.delete()
                return@mapNotNull null
            }
            if (folder.name == downloading || files.any { it.name.endsWith(".part") || it.name.endsWith(".etag") }) {
                return@mapNotNull null
            }
            val map = files.firstOrNull { it.isFile && it.name == "${folder.name}.map" }
            val tiles = files.filter { it.isFile && it.name.endsWith(".hgt.zip") }.sortedBy { it.name }
            if (map == null && tiles.isEmpty()) null else MapSet(folder.name, map, tiles)
        }
    }

    /** A region whose download stopped part way, so the screen can offer to resume or remove it. */
    fun stopped(downloading: String? = null): List<String> =
        root.listFiles { file -> file.isDirectory }.orEmpty()
            .filter { folder -> folder.name != downloading && folder.listFiles().orEmpty().any { it.name.endsWith(".part") } }
            .map { it.name }
            .sorted()

    fun delete(stem: String) {
        folder(stem).deleteRecursively()
    }

    /** The space the folder's disk has left. */
    fun usableBytes(): Long {
        root.mkdirs()
        return root.usableSpace
    }
}

/** A region on the phone: its map, when OpenVitals has not taken it yet, and its elevation tiles. */
data class MapSet(val stem: String, val map: File?, val tiles: List<File>) {
    val files: List<File> get() = listOfNotNull(map) + tiles
    val bytes: Long get() = files.sumOf { it.length() }
    val name: String get() = MapsforgeMirror.displayName(stem)
}
