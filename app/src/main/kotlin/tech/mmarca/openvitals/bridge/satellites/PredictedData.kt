package tech.mmarca.openvitals.bridge.satellites

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.mmarca.openvitals.bridge.satellites.predicted.HuaweiSeed
import tech.mmarca.openvitals.bridge.satellites.predicted.PredictedOrbits
import tech.mmarca.openvitals.bridge.satellites.predicted.PredictedOrbitsCheck

/** The predicted orbits last made: when, from which of Huawei's files, how big, what the check found; or why the last try failed. */
data class PredictedStatus(
    val enabled: Boolean = false,
    val madeAt: Instant? = null,
    val seedVersion: String? = null,
    val bytes: Int = 0,
    val notes: List<String> = emptyList(),
    val failure: String? = null,
)

/** What a watch's app is given: the six files, zipped, and when they were made; or why there are none. */
sealed interface PredictedResult {
    class Ready(val file: File, val madeAt: Instant, val seedVersion: String) : PredictedResult
    data object Off : PredictedResult
    class Failed(val reason: String) : PredictedResult
}

/**
 * Huawei's predicted orbits for a watch (HW_PGNSS_*), made when a watch's app asks and switched on
 * here, beside the broadcast satellite data. Huawei's HiEE.dat is downloaded from Huawei's servers
 * without an account, checked whole by its signature, kept for [SEED_REUSE] while it covers the
 * three days ahead, and converted as Huawei Health converts it ([PredictedOrbits]). The set is
 * given only when it passes [PredictedOrbitsCheck] against the broadcast orbits of now, and is
 * kept for the two-hour slot it was made for.
 */
class PredictedData internal constructor(
    private val prefs: SharedPreferences,
    private val folder: File,
    private val download: (String) -> ByteArray,
    private val now: () -> Instant,
    private val satellites: SatelliteData,
) {
    private val seedFile: File get() = File(folder, SEED_FILE)
    private val setFile: File get() = File(folder, SET_FILE)

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<PredictedStatus> = _status.asStateFlow()

    val enabled: Boolean get() = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, on) }
        if (!on) {
            folder.deleteRecursively()
            prefs.edit { KEYS.forEach(::remove) }
        }
        _status.value = readStatus()
    }

    /** The set for now: the one kept for this two-hour slot, else one made now. Blocks while it downloads and converts. */
    @Synchronized
    fun fresh(): PredictedResult {
        if (!enabled || !satellites.enabled) return PredictedResult.Off
        val at = now()
        val slot = GnssTime.gps(at) / SLOT_SECONDS
        kept(slot)?.let { return it }
        // A watch asks again every twenty seconds: a set refused is not made again in its slot.
        if (prefs.getLong(KEY_REFUSED_SLOT, -1) == slot) return PredictedResult.Failed(prefs.getString(KEY_FAILURE, null).orEmpty())
        return try {
            val (seed, version) = seed(at)
            val files = PredictedOrbits.build(seed, at.epochSecond) ?: throw IOException("Huawei's file cannot be read")
            val checked = PredictedOrbitsCheck.check(files, satellites.broadcast(at), at.epochSecond)
            folder.mkdirs()
            val written = File(folder, "$SET_FILE.part")
            ZipOutputStream(written.outputStream()).use { zip ->
                for (file in checked.files) {
                    zip.putNextEntry(ZipEntry(file.name))
                    zip.write(file.bytes)
                    zip.closeEntry()
                }
            }
            if (!written.renameTo(setFile)) throw IOException("the set could not be kept")
            prefs.edit {
                putLong(KEY_SLOT, slot)
                putLong(KEY_MADE_AT, at.toEpochMilli())
                putString(KEY_MADE_FROM, version)
                putString(KEY_NOTES, checked.notes.joinToString("\n"))
                remove(KEY_FAILURE)
            }
            // Switched off while it was made: nothing is kept.
            if (!enabled) {
                setEnabled(false)
                return PredictedResult.Off
            }
            _status.value = readStatus()
            PredictedResult.Ready(setFile, at, version)
        } catch (error: Exception) {
            val reason = error.message ?: error::class.java.simpleName
            prefs.edit {
                putString(KEY_FAILURE, reason)
                if (error is PredictedOrbitsCheck.Refused) putLong(KEY_REFUSED_SLOT, slot)
            }
            _status.value = readStatus()
            PredictedResult.Failed(reason)
        }
    }

    /** The set last made, while the switches are on: what [SatelliteProvider] streams once [fresh] said it is ready. */
    fun latest(): File? = setFile.takeIf { enabled && satellites.enabled && it.isFile }

    private fun kept(slot: Long): PredictedResult.Ready? {
        if (prefs.getLong(KEY_SLOT, -1) != slot || !setFile.isFile) return null
        val madeAt = Instant.ofEpochMilli(prefs.getLong(KEY_MADE_AT, 0))
        return PredictedResult.Ready(setFile, madeAt, prefs.getString(KEY_MADE_FROM, null) ?: return null)
    }

    /** Huawei's file and its version: the one kept while it is young and covers the three days ahead, else downloaded. */
    private fun seed(at: Instant): Pair<ByteArray, String> {
        val gps = GnssTime.gps(at)
        val keptVersion = prefs.getString(KEY_SEED_VERSION, null)
        val keptAt = Instant.ofEpochMilli(prefs.getLong(KEY_SEED_AT, 0))
        val kept = keptVersion?.let { runCatching { seedFile.readBytes() }.getOrNull() }
            ?.takeIf { bytes -> HuaweiSeed.window(bytes)?.let { HuaweiSeed.covers(it, gps) } == true }
        if (kept != null && !keptAt.isAfter(at) && Duration.between(keptAt, at) <= SEED_REUSE) return kept to keptVersion
        val fetched = runCatching {
            val source = HuaweiSeed.source(download(HuaweiSeed.CONFIG_URL).toString(Charsets.UTF_8))
            val bytes = download(source.url)
            if (bytes.size > HuaweiSeed.MAX_BYTES) throw IOException("Huawei's file is too big")
            if (!HuaweiSeed.whole(bytes, source)) throw IOException("Huawei's file does not match its signature")
            val window = HuaweiSeed.window(bytes) ?: throw IOException("Huawei's file says no time it covers")
            if (!HuaweiSeed.covers(window, gps)) throw IOException("Huawei's file does not cover the three days from now")
            folder.mkdirs()
            seedFile.writeBytes(bytes)
            prefs.edit {
                putString(KEY_SEED_VERSION, source.version)
                putLong(KEY_SEED_AT, at.toEpochMilli())
            }
            bytes to source.version
        }
        // A download that fails leaves the kept file in use while it still covers the days ahead.
        return fetched.getOrNull() ?: kept?.let { it to keptVersion } ?: throw fetched.exceptionOrNull()!!
    }

    private fun readStatus() = PredictedStatus(
        enabled = enabled,
        madeAt = prefs.getLong(KEY_MADE_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        seedVersion = prefs.getString(KEY_MADE_FROM, null),
        bytes = if (setFile.isFile) setFile.length().toInt() else 0,
        notes = prefs.getString(KEY_NOTES, null)?.split('\n')?.filter(String::isNotEmpty).orEmpty(),
        failure = prefs.getString(KEY_FAILURE, null),
    )

    companion object {
        /** Huawei's file is used for a day before a newer one is asked for; it covers a week. */
        val SEED_REUSE: Duration = Duration.ofHours(24)

        private const val SLOT_SECONDS = 7_200L
        private const val SEED_FILE = "HiEE.dat"
        private const val SET_FILE = "HW_PGNSS.zip"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SLOT = "slot"
        private const val KEY_REFUSED_SLOT = "refused_slot"
        private const val KEY_MADE_AT = "made_at"
        private const val KEY_MADE_FROM = "made_from"
        private const val KEY_NOTES = "notes"
        private const val KEY_FAILURE = "failure"
        private const val KEY_SEED_VERSION = "seed_version"
        private const val KEY_SEED_AT = "seed_at"
        private val KEYS = listOf(KEY_SLOT, KEY_REFUSED_SLOT, KEY_MADE_AT, KEY_MADE_FROM, KEY_NOTES, KEY_FAILURE, KEY_SEED_VERSION, KEY_SEED_AT)

        @Volatile
        private var instance: PredictedData? = null

        fun get(context: Context): PredictedData = instance ?: synchronized(this) {
            instance ?: PredictedData(
                context.applicationContext.getSharedPreferences("predicted", Context.MODE_PRIVATE),
                File(context.applicationContext.filesDir, "predicted"),
                { SatelliteData.download(it) },
                Instant::now,
                SatelliteData.get(context),
            ).also { instance = it }
        }
    }
}
