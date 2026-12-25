package tech.mmarca.openvitals.bridge.maps

/** A region from its download to OpenVitals: one card, whose content changes as it goes. */
sealed interface RegionCard {
    val stem: String

    data class Downloading(val progress: MapDownloadProgress) : RegionCard {
        override val stem: String get() = progress.stem
    }

    /** [partial] when it left a part behind, which the next download of the region goes on from. */
    data class Failed(override val stem: String, val error: MapsError, val partial: Boolean) : RegionCard

    /** Whole, and still here. [missingTiles] are cells of open sea; [sent] when OpenVitals said yes to it. */
    data class Ready(val set: MapSet, val missingTiles: Int, val sent: Boolean) : RegionCard {
        override val stem: String get() = set.stem
    }

    data class Stopped(override val stem: String) : RegionCard

    companion object {
        /** What runs or went wrong first, then what waits for OpenVitals, then what stopped part way. */
        fun of(download: DownloadState?, ready: List<MapSet>, stopped: List<String>, sent: Set<String>): List<RegionCard> {
            val latest = when {
                download == null -> null
                download.running -> Downloading(download.progress)
                download.error != null -> Failed(download.progress.stem, download.error, partial = download.progress.stem in stopped)
                else -> null
            }
            val waiting = ready.map { set ->
                Ready(set, missingTiles = download?.takeIf { it.progress.stem == set.stem }?.missingTiles ?: 0, sent = set.stem in sent)
            }
            // The part a failed download left is on that download's card, not on a second one.
            return (listOfNotNull(latest) + waiting + stopped.map(::Stopped)).distinctBy { it.stem }
        }
    }
}

/** The regions whose name holds [query], whatever the case and the accents: "Aland" finds "Åland". */
fun List<MirrorEntry>.matching(query: String): List<MirrorEntry> {
    val wanted = query.trim().plain()
    return if (wanted.isEmpty()) this else filter { wanted in it.name.plain() }
}

private fun String.plain(): String =
    java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD).replace(Marks, "").lowercase()

private val Marks = Regex("\\p{Mn}+")
