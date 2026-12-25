package tech.mmarca.openvitals.bridge.satellites

import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What a watch's app is given, from a download of BKG's broadcast snapshot of 2026-12-22. */
class SatelliteDataTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val snapshot = javaClass.getResourceAsStream("/satellites/brdc_2026-12-22T1743Z.rnx")!!.use { it.readBytes().decodeToString() }

    private fun data(rinex: String) = SatelliteData(MemoryPreferences(), folder.root, { rinex.encodeToByteArray() }, { Instant.parse("2026-12-22T17:20:00Z") })
        .also { it.setEnabled(true) }

    /** The snapshot with the mean anomaly of these GPS satellites' 18:00 ephemerides changed: the fourth value of a record's second line. */
    private fun moved(vararg satellites: String): String {
        val lines = snapshot.lines().toMutableList()
        for (satellite in satellites) {
            val at = lines.indexOfFirst { it.startsWith("$satellite 2026 12 22 18 00 00") } + 1
            lines[at] = lines[at].take(61) + " 1.234567890120e+00"
        }
        return lines.joinToString("\n")
    }

    @Test
    fun `BKG's daily file is found on a phone in any language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertThat(SatelliteData.sources(Instant.parse("2026-02-03T10:00:00Z")).last())
                .isEqualTo("https://igs.bkg.bund.de/root_ftp/IGS/BRDC/2026/034/BRDC00WRD_S_20260340000_01D_MN.rnx.gz")
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `a file is given with what was checked in it`() {
        val data = data(snapshot)

        assertThat(data.fresh()).isInstanceOf(SatelliteResult.Ready::class.java)
        assertThat(data.status.value.notes.first()).matches("GPS: \\d+ satellites checked against their broadcast before \\(worst \\d+\\.\\d m\\)")
        assertThat(data.status.value.failure).isNull()
    }

    @Test
    fun `a download with satellites out of place gives no file, and says why`() {
        val data = data(moved("G01", "G02", "G03"))

        assertThat((data.fresh() as SatelliteResult.Failed).reason).isEqualTo("3 satellites are not where their broadcasts before put them")
        assertThat(folder.root.list()).asList().doesNotContain("HW_AGNSS_RTCM_33")
        assertThat(data.status.value.madeAt).isNull()
    }
}

/** Preferences kept in memory: what the satellite data stores its state in. */
private class MemoryPreferences : SharedPreferences {
    private val values = HashMap<String, Any?>()

    override fun getAll(): Map<String, *> = values
    override fun getString(key: String, default: String?): String? = values[key] as String? ?: default
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? = values[key] as Set<String>? ?: default
    override fun getInt(key: String, default: Int): Int = values[key] as Int? ?: default
    override fun getLong(key: String, default: Long): Long = values[key] as Long? ?: default
    override fun getFloat(key: String, default: Float): Float = values[key] as Float? ?: default
    override fun getBoolean(key: String, default: Boolean): Boolean = values[key] as Boolean? ?: default
    override fun contains(key: String): Boolean = key in values
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = also { values[key] = value }
        override fun putStringSet(key: String, value: Set<String>?) = also { values[key] = value }
        override fun putInt(key: String, value: Int) = also { values[key] = value }
        override fun putLong(key: String, value: Long) = also { values[key] = value }
        override fun putFloat(key: String, value: Float) = also { values[key] = value }
        override fun putBoolean(key: String, value: Boolean) = also { values[key] = value }
        override fun remove(key: String) = also { values.remove(key) }
        override fun clear() = also { values.clear() }
        override fun commit() = true
        override fun apply() = Unit
    }
}
