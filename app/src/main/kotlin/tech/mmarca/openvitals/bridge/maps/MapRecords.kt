package tech.mmarca.openvitals.bridge.maps

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Which of a region's files are still in OpenBridge. */
data class PresentFiles(val map: Boolean, val tiles: Set<String>)

/**
 * What one OpenVitals build has taken from OpenBridge: each region's map, by the time the map
 * was made, and the elevation tiles. A tile never changes, so one it has is never downloaded again.
 */
data class TakenMaps(val maps: Map<String, Long> = emptyMap(), val tiles: Set<String> = emptySet()) {
    fun plus(taken: Handover): TakenMaps = TakenMaps(
        maps = if (taken.withMap && taken.mapCreatedMillis != null) maps + (taken.stem to taken.mapCreatedMillis) else maps,
        tiles = tiles + taken.tiles,
    )
}

/**
 * Files of a region handed to the OpenVitals build [target], which said yes to them. OpenVitals
 * deletes a file here only once it has imported it, so a file gone is a file it has.
 */
data class Handover(
    val stem: String,
    val target: String,
    val mapCreatedMillis: Long?,
    val withMap: Boolean,
    val tiles: Set<String>,
) {
    val isEmpty: Boolean get() = !withMap && tiles.isEmpty()

    /** What OpenVitals has taken of these files, by what is still here, and what it has not yet. */
    fun settle(present: PresentFiles): Settled {
        val taken = copy(withMap = withMap && !present.map, tiles = tiles - present.tiles)
        val left = copy(withMap = withMap && present.map, tiles = tiles intersect present.tiles)
        return Settled(taken = taken, left = left.takeUnless { it.isEmpty })
    }
}

data class Settled(val taken: Handover, val left: Handover?)

/** Where a region's newest copy is, which decides what the screen offers for it. */
sealed interface RegionStatus {
    /** Neither waiting here nor in OpenVitals. */
    data object New : RegionStatus

    /** Downloaded and waiting here; [newerMillis] when the mirror has made a newer map since. */
    data class Here(val createdMillis: Long?, val newerMillis: Long?) : RegionStatus

    /** OpenVitals took the map made at [createdMillis]; [newerMillis] when the mirror's is newer. */
    data class InOpenVitals(val createdMillis: Long, val newerMillis: Long?) : RegionStatus

    companion object {
        fun of(stem: String, mirrorMillis: Long?, here: MapSet?, taken: TakenMaps): RegionStatus {
            fun newer(than: Long?): Long? = mirrorMillis?.takeIf { than != null && it > than }
            if (here?.map != null) return Here(here.createdMillis, newer(here.createdMillis))
            val had = taken.maps[stem] ?: return New
            return InOpenVitals(had, newer(had))
        }
    }
}

/**
 * The hand-overs not finished yet and what each OpenVitals build has taken, kept so that a region
 * OpenVitals already has is not downloaded again. OpenBridge cannot see OpenVitals' maps: a map
 * removed there still counts as taken here, which is why the screen keeps "Download again".
 */
class MapRecords(private val prefs: SharedPreferences) {

    @Synchronized
    fun taken(target: String): TakenMaps = MapRecordsCodec.decodeTaken(prefs.getString(TakenKey + target, null))

    /** OpenVitals said yes to [handover]: it replaces an earlier one of the same region and build. */
    @Synchronized
    fun handOver(handover: Handover) {
        val kept = handovers().filterNot { it.stem == handover.stem && it.target == handover.target }
        prefs.edit { putString(HandoversKey, MapRecordsCodec.encodeHandovers(kept + handover)) }
    }

    /** Records what OpenVitals has taken since the last look; returns those files, whose grants can go. */
    @Synchronized
    fun settle(present: (Handover) -> PresentFiles): List<Handover> {
        val handovers = handovers()
        if (handovers.isEmpty()) return emptyList()
        val settled = handovers.map { it.settle(present(it)) }
        val taken = settled.map { it.taken }.filterNot { it.isEmpty }
        if (taken.isEmpty()) return emptyList()
        prefs.edit {
            taken.groupBy { it.target }.forEach { (target, parts) ->
                val before = MapRecordsCodec.decodeTaken(prefs.getString(TakenKey + target, null))
                putString(TakenKey + target, MapRecordsCodec.encodeTaken(parts.fold(before) { all, part -> all.plus(part) }))
            }
            putString(HandoversKey, MapRecordsCodec.encodeHandovers(settled.mapNotNull { it.left }))
        }
        return taken
    }

    /** Forgets the hand-overs of [stem], whose files are about to go; returns them, to take the grants back. */
    @Synchronized
    fun drop(stem: String): List<Handover> {
        val (dropped, kept) = handovers().partition { it.stem == stem }
        if (dropped.isNotEmpty()) prefs.edit { putString(HandoversKey, MapRecordsCodec.encodeHandovers(kept)) }
        return dropped
    }

    private fun handovers(): List<Handover> = MapRecordsCodec.decodeHandovers(prefs.getString(HandoversKey, null))

    private companion object {
        const val HandoversKey = "handovers"
        const val TakenKey = "taken:"
    }
}

/** The records as JSON. Anything unreadable reads as nothing, which at worst offers a download again. */
object MapRecordsCodec {
    fun encodeTaken(taken: TakenMaps): String = JsonObject(
        mapOf(
            "maps" to JsonObject(taken.maps.mapValues { JsonPrimitive(it.value) }),
            "tiles" to JsonArray(taken.tiles.sorted().map { JsonPrimitive(it) }),
        ),
    ).toString()

    fun decodeTaken(json: String?): TakenMaps = json?.let {
        runCatching {
            val root = Json.parseToJsonElement(it).jsonObject
            TakenMaps(
                maps = root["maps"]?.jsonObject.orEmpty().mapNotNull { (stem, value) ->
                    value.jsonPrimitive.longOrNull?.let { millis -> stem to millis }
                }.toMap(),
                tiles = root["tiles"]?.jsonArray.orEmpty().mapTo(mutableSetOf()) { tile -> tile.jsonPrimitive.content },
            )
        }.getOrNull()
    } ?: TakenMaps()

    fun encodeHandovers(handovers: List<Handover>): String = JsonArray(
        handovers.map { handover ->
            JsonObject(
                buildMap {
                    put("stem", JsonPrimitive(handover.stem))
                    put("target", JsonPrimitive(handover.target))
                    handover.mapCreatedMillis?.let { put("created", JsonPrimitive(it)) }
                    put("map", JsonPrimitive(handover.withMap))
                    put("tiles", JsonArray(handover.tiles.sorted().map { JsonPrimitive(it) }))
                },
            )
        },
    ).toString()

    fun decodeHandovers(json: String?): List<Handover> = json?.let {
        runCatching {
            Json.parseToJsonElement(it).jsonArray.mapNotNull { element ->
                val item = element.jsonObject
                val stem = item["stem"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val target = item["target"]?.jsonPrimitive?.content ?: return@mapNotNull null
                Handover(
                    stem = stem,
                    target = target,
                    mapCreatedMillis = item["created"]?.jsonPrimitive?.longOrNull,
                    withMap = item["map"]?.jsonPrimitive?.booleanOrNull == true,
                    tiles = item["tiles"]?.jsonArray.orEmpty().mapTo(mutableSetOf()) { tile -> tile.jsonPrimitive.content },
                )
            }
        }.getOrNull()
    }.orEmpty()
}
