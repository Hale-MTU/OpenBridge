package tech.mmarca.openvitals.bridge.maps

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class RegionCardTest {
    private fun set(stem: String) = MapSet(stem, File("$stem.map"), emptyList())

    private fun download(stem: String, running: Boolean = false, error: MapsError? = null, missingTiles: Int = 0) =
        DownloadState(MapDownloadProgress(stem), running, error, missingTiles)

    @Test
    fun `a finished download is one card, which says what it lacks`() {
        assertThat(RegionCard.of(download("malta", missingTiles = 2), listOf(set("malta"), set("andorra")), emptyList(), emptySet()))
            .containsExactly(
                RegionCard.Ready(set("malta"), missingTiles = 2, sent = false),
                RegionCard.Ready(set("andorra"), missingTiles = 0, sent = false),
            ).inOrder()
    }

    @Test
    fun `the running download comes first, what stopped comes last`() {
        val cards = RegionCard.of(download("spain", running = true), listOf(set("andorra")), listOf("austria"), setOf("andorra"))
        assertThat(cards).containsExactly(
            RegionCard.Downloading(MapDownloadProgress("spain")),
            RegionCard.Ready(set("andorra"), missingTiles = 0, sent = true),
            RegionCard.Stopped("austria"),
        ).inOrder()
    }

    @Test
    fun `a failed download and the part it left are one card`() {
        val error = MapsError(MapsError.Kind.DOWNLOAD, "HTTP 503")
        assertThat(RegionCard.of(download("spain", error = error), emptyList(), listOf("spain"), emptySet()))
            .containsExactly(RegionCard.Failed("spain", error, partial = true))
        assertThat(RegionCard.of(download("spain", error = error), emptyList(), emptyList(), emptySet()))
            .containsExactly(RegionCard.Failed("spain", error, partial = false))
    }

    @Test
    fun `a download OpenVitals has taken leaves no card`() {
        assertThat(RegionCard.of(download("andorra"), emptyList(), emptyList(), emptySet())).isEmpty()
        assertThat(RegionCard.of(null, emptyList(), emptyList(), emptySet())).isEmpty()
    }

    @Test
    fun `the filter ignores case, accents and spaces around it`() {
        val entries = listOf(MirrorEntry.Folder("europe/spain/"), MirrorEntry.Map("europe/åland.map", null), MirrorEntry.Map("europe/faroe-islands.map", null))
        assertThat(entries.matching(" aland ").map { it.name }).containsExactly("Åland")
        assertThat(entries.matching("ROE IS").map { it.name }).containsExactly("Faroe Islands")
        assertThat(entries.matching("  ")).isEqualTo(entries)
        assertThat(entries.matching("france")).isEmpty()
    }
}
