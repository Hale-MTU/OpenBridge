package tech.mmarca.openvitals.bridge.maps

import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test

class MapRecordsTest {

    private val made = 1_796_370_068_286L
    private val later = made + 30L * 24 * 60 * 60 * 1000
    private val andorra = Handover("andorra", "tech.mmarca.openvitals", made, withMap = true, tiles = setOf("N42E001", "N42E002"))

    @Test
    fun `a file gone is taken, a file still here is not yet`() {
        val settled = andorra.settle(PresentFiles(map = false, tiles = setOf("N42E002")))

        assertThat(settled.taken).isEqualTo(andorra.copy(tiles = setOf("N42E001")))
        assertThat(settled.left).isEqualTo(andorra.copy(withMap = false, tiles = setOf("N42E002")))
        assertThat(andorra.settle(PresentFiles(map = false, tiles = emptySet())).left).isNull()
        assertThat(andorra.settle(PresentFiles(map = true, tiles = andorra.tiles)).taken.isEmpty).isTrue()
    }

    @Test
    fun `a region's status follows its newest copy`() {
        val taken = TakenMaps().plus(andorra)
        val here = MapSet("andorra", File("andorra.map"), emptyList(), createdMillis = made)

        assertThat(RegionStatus.of("monaco", made, here = null, taken = taken)).isEqualTo(RegionStatus.New)
        assertThat(RegionStatus.of("andorra", made, here = null, taken = taken)).isEqualTo(RegionStatus.InOpenVitals(made, newerMillis = null))
        assertThat(RegionStatus.of("andorra", later, here = null, taken = taken)).isEqualTo(RegionStatus.InOpenVitals(made, newerMillis = later))
        // A copy waiting here comes before the one OpenVitals has.
        assertThat(RegionStatus.of("andorra", later, here = here, taken = taken)).isEqualTo(RegionStatus.Here(made, newerMillis = later))
        // Tiles alone waiting here, the map taken: OpenVitals has the map.
        val tilesOnly = here.copy(map = null, createdMillis = null)
        assertThat(RegionStatus.of("andorra", made, here = tilesOnly, taken = taken)).isEqualTo(RegionStatus.InOpenVitals(made, newerMillis = null))
    }

    @Test
    fun `a download skips the tiles OpenVitals has, unless it is a download again`() {
        val selected = SelectedMap(
            entry = MirrorEntry.Map("europe/andorra.map", approximateBytes = null),
            info = MapInfo(sizeBytes = 1L, box = BoundingBox(42.3, 1.3, 42.7, 2.5), createdMillis = made),
            loading = false,
        )
        val taken = TakenMaps(tiles = setOf("N42E001"))

        assertThat(selected.tilesToFetch(taken, again = false)).containsExactly("N42E002")
        assertThat(selected.tilesToFetch(taken, again = true)).containsExactly("N42E001", "N42E002")
    }

    @Test
    fun `the records read back as written, and unreadable ones read as nothing`() {
        val taken = TakenMaps(maps = mapOf("andorra" to made), tiles = setOf("N42E001"))

        assertThat(MapRecordsCodec.decodeTaken(MapRecordsCodec.encodeTaken(taken))).isEqualTo(taken)
        val unknownDate = andorra.copy(mapCreatedMillis = null)
        assertThat(MapRecordsCodec.decodeHandovers(MapRecordsCodec.encodeHandovers(listOf(andorra, unknownDate))))
            .containsExactly(andorra, unknownDate).inOrder()
        assertThat(MapRecordsCodec.decodeTaken("{not json")).isEqualTo(TakenMaps())
        assertThat(MapRecordsCodec.decodeHandovers("[{\"stem\":1}]")).isEmpty()
    }

    @Test
    fun `the store records each build's files as OpenVitals takes them`() {
        val records = MapRecords(FakePreferences())
        val debug = andorra.copy(target = "tech.mmarca.openvitals.debug")
        records.handOver(andorra)
        records.handOver(andorra.copy(tiles = setOf("N42E001")))
        records.handOver(debug)

        // The map first, then the tile: each look records what went since the last.
        val first = records.settle { PresentFiles(map = false, tiles = it.tiles) }
        val second = records.settle { PresentFiles(map = false, tiles = emptySet()) }

        assertThat(first.map { it.target to it.withMap }).containsExactly(andorra.target to true, debug.target to true)
        assertThat(second.flatMap { it.tiles }).containsExactly("N42E001", "N42E001", "N42E002")
        assertThat(records.taken(andorra.target)).isEqualTo(TakenMaps(mapOf("andorra" to made), setOf("N42E001")))
        assertThat(records.taken(debug.target)).isEqualTo(TakenMaps(mapOf("andorra" to made), setOf("N42E001", "N42E002")))
        assertThat(records.settle { error("nothing is pending") }).isEmpty()
    }

    @Test
    fun `a region deleted here before OpenVitals took it is not recorded`() {
        val records = MapRecords(FakePreferences())
        records.handOver(andorra)

        val dropped = records.drop("andorra")

        assertThat(dropped).containsExactly(andorra)
        assertThat(records.settle { PresentFiles(map = false, tiles = emptySet()) }).isEmpty()
        assertThat(records.taken(andorra.target)).isEqualTo(TakenMaps())
    }

    /** Only what [MapRecords] uses: strings, and an editor that applies them. */
    private class FakePreferences : SharedPreferences {
        private val values = mutableMapOf<String, String>()

        override fun getString(key: String?, defValue: String?): String? = values[key] ?: defValue

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, String?>()

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                changes[key!!] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                changes[key!!] = null
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?) = unsupported()

            override fun putInt(key: String?, value: Int) = unsupported()

            override fun putLong(key: String?, value: Long) = unsupported()

            override fun putFloat(key: String?, value: Float) = unsupported()

            override fun putBoolean(key: String?, value: Boolean) = unsupported()

            override fun clear() = unsupported()
        }

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()

        override fun getStringSet(key: String?, defValues: MutableSet<String>?) = unsupported()

        override fun getInt(key: String?, defValue: Int) = unsupported()

        override fun getLong(key: String?, defValue: Long) = unsupported()

        override fun getFloat(key: String?, defValue: Float) = unsupported()

        override fun getBoolean(key: String?, defValue: Boolean) = unsupported()

        override fun contains(key: String?): Boolean = key in values

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private fun unsupported(): Nothing = throw UnsupportedOperationException()
    }
}
