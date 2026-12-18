package tech.mmarca.openvitals.bridge.maps

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MapsforgeMirrorTest {

    // Rows as the mirror's Apache index prints them, parent and sort links included.
    private val listing = """
        <tr><th><a href="?C=N;O=D">Name</a></th><th><a href="?C=M;O=A">Last modified</a></th><th><a href="?C=S;O=A">Size</a></th></tr>
        <tr><td valign="top"><img src="/icons/back.gif" alt="[PARENTDIR]"></td><td><a href="/pub/Mirrors/download.mapsforge.org/maps/v5/">Parent Directory</a></td><td>&nbsp;</td><td align="right">  - </td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/unknown.gif" alt="[   ]"></td><td><a href="andorra.map">andorra.map</a></td><td align="right">2026-12-04 08:42  </td><td align="right">2.4M</td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/unknown.gif" alt="[   ]"></td><td><a href="germany.map">germany.map</a></td><td align="right">2026-12-16 13:27  </td><td align="right">3.0G</td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/folder.gif" alt="[DIR]"></td><td><a href="germany/">germany/</a></td><td align="right">2026-12-07 03:12  </td><td align="right">  - </td><td>&nbsp;</td></tr>
        <tr><td valign="top"><img src="/icons/text.gif" alt="[TXT]"></td><td><a href="README.txt">README.txt</a></td><td align="right">2026-12-07 03:12  </td><td align="right">120 </td><td>&nbsp;</td></tr>
    """.trimIndent()

    @Test
    fun `a listing yields its folders and maps under the folder's path, and nothing else`() {
        val entries = MapsforgeMirror.parseListing(listing, "europe/")

        assertThat(entries).containsExactly(
            MirrorEntry.Map("europe/andorra.map", (2.4 * (1 shl 20)).toLong()),
            MirrorEntry.Map("europe/germany.map", 3L shl 30),
            MirrorEntry.Folder("europe/germany/"),
        ).inOrder()
    }

    @Test
    fun `a map is named after its file and keeps its stem`() {
        val map = MirrorEntry.Map("europe/bosnia-herzegovina.map", null)

        assertThat(map.name).isEqualTo("Bosnia Herzegovina")
        assertThat(map.stem).isEqualTo("bosnia-herzegovina")
        assertThat(MirrorEntry.Folder("north-america/us/").name).isEqualTo("Us")
    }

    @Test
    fun `sizes read as the listing rounds them`() {
        assertThat(MapsforgeMirror.approximateBytes("512K")).isEqualTo(512L * 1024)
        assertThat(MapsforgeMirror.approximateBytes(" 120 ")).isEqualTo(120L)
        assertThat(MapsforgeMirror.approximateBytes("-")).isNull()
    }

    @Test
    fun `urls point at the mirror's maps and elevation folders`() {
        assertThat(MapsforgeMirror.mapsUrl("europe/andorra.map"))
            .isEqualTo("https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/europe/andorra.map")
        assertThat(MapsforgeMirror.elevationUrl("S12W077"))
            .isEqualTo("https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/dem/dem3/S12/S12W077.hgt.zip")
    }

    @Test
    fun `a download's minutes are estimated at the mirror's usual speed`() {
        assertThat(MapsforgeMirror.downloadMinutes(2_500_000L)).isEqualTo(1)
        // Spain: 1.1 GB with its elevation tiles, about seven and a half minutes.
        assertThat(MapsforgeMirror.downloadMinutes(1_300_000_000L)).isEqualTo(8)
        assertThat(MapsforgeMirror.isLongDownload(116L shl 20)).isFalse()
        assertThat(MapsforgeMirror.isLongDownload(1_300_000_000L)).isTrue()
    }

    @Test
    fun `a map's regions are the folder of the same name beside it`() {
        val europe = MapsforgeMirror.parseListing(listing, "europe/")
        val germany = europe[1] as MirrorEntry.Map
        val states = listOf(
            MirrorEntry.Map("europe/germany/bremen.map", 20L shl 20),
            MirrorEntry.Map("europe/germany/bayern.map", 600L shl 20),
            MirrorEntry.Map("europe/germany/berlin.map", 40L shl 20),
        )

        val folder = MapsforgeMirror.regionsFolder(europe, germany)!!

        assertThat(folder).isEqualTo(MirrorEntry.Folder("europe/germany/"))
        assertThat(MapsforgeMirror.regionsFolder(europe, europe[0] as MirrorEntry.Map)).isNull()
        assertThat(MapsforgeMirror.regions(folder, states)).isEqualTo(Regions(folder, count = 3, smallestBytes = 20L shl 20, largestBytes = 600L shl 20))
        assertThat(MapsforgeMirror.regions(folder, emptyList())).isNull()
    }
}
