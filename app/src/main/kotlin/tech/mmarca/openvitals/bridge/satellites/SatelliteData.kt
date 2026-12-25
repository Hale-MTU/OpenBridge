package tech.mmarca.openvitals.bridge.satellites

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The satellite data last made: when, how big, and the notes of what was checked and what was left out; or why the last try failed. */
data class SatelliteStatus(
    val enabled: Boolean = false,
    val madeAt: Instant? = null,
    val bytes: Int = 0,
    val notes: List<String> = emptyList(),
    val failure: String? = null,
)

/** What a watch's app is given: the assistance file and when it was made, or why there is none. */
sealed interface SatelliteResult {
    class Ready(val agnss: ByteArray, val madeAt: Instant) : SatelliteResult
    data object Off : SatelliteResult
    class Failed(val reason: String) : SatelliteResult
}

/**
 * A watch's GPS assistance data, made from public broadcast ephemerides when a watch's app asks
 * for it ([SatelliteProvider]) and switched on here: the latest snapshot BKG (Germany's federal
 * agency for cartography and geodesy) publishes from the IGS stations every 15 minutes, else
 * today's merged daily file, made into RTCM 3 ([Agnss]) and checked, its age and where it puts
 * each satellite ([CurrentOrbitsCheck]), before it is given. A file less than [REUSE] old is given
 * again without a download. Nothing is sent but the requests.
 */
class SatelliteData internal constructor(
    private val prefs: SharedPreferences,
    private val folder: File,
    private val download: (String) -> ByteArray,
    private val now: () -> Instant,
) {
    private val file: File get() = File(folder, FILE)
    private val rinexFile: File get() = File(folder, RINEX_FILE)

    private val _status = MutableStateFlow(readStatus())
    val status: StateFlow<SatelliteStatus> = _status.asStateFlow()

    val enabled: Boolean get() = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(on: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, on) }
        if (!on) {
            file.delete()
            rinexFile.delete()
            prefs.edit { remove(KEY_MADE_AT); remove(KEY_NOTES); remove(KEY_FAILURE); remove(KEY_RINEX_AT) }
        }
        _status.value = readStatus()
    }

    /** The assistance file for now: the one kept where it is fresh enough, else one made now. Blocks while it downloads. */
    @Synchronized
    fun fresh(): SatelliteResult {
        if (!enabled) return SatelliteResult.Off
        val at = now()
        kept(at)?.let { return it }
        return try {
            val broadcast = broadcast(at)
            val (agnss, short) = Agnss.build(broadcast, at)
            Agnss.validateFresh(agnss, at)
            val notes = CurrentOrbitsCheck.check(agnss, broadcast, at) + short
            folder.mkdirs()
            file.writeBytes(agnss)
            prefs.edit {
                putLong(KEY_MADE_AT, at.toEpochMilli())
                putString(KEY_NOTES, notes.joinToString("\n"))
                remove(KEY_FAILURE)
            }
            _status.value = readStatus()
            SatelliteResult.Ready(agnss, at)
        } catch (error: Exception) {
            val reason = error.message ?: error::class.java.simpleName
            prefs.edit { putString(KEY_FAILURE, reason) }
            _status.value = readStatus()
            SatelliteResult.Failed(reason)
        }
    }

    /**
     * The broadcast orbits of now: the download kept for [REUSE], else a new one. The watch asks
     * for its broadcast file and then the predicted orbits, which are checked against these, so
     * both are made from one download.
     */
    @Synchronized
    internal fun broadcast(at: Instant): Broadcast {
        val keptAt = prefs.getLong(KEY_RINEX_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        val kept = keptAt?.takeIf { !it.isAfter(at) && Duration.between(it, at) <= REUSE }
            ?.let { runCatching { rinexFile.readText(Charsets.US_ASCII) }.getOrNull() }
        val text = kept ?: fetchRinex(at).also { fetched ->
            folder.mkdirs()
            rinexFile.writeText(fetched, Charsets.US_ASCII)
            prefs.edit { putLong(KEY_RINEX_AT, at.toEpochMilli()) }
        }
        return Broadcast().also { it.add(text) }
    }

    private fun kept(at: Instant): SatelliteResult.Ready? {
        val madeAt = prefs.getLong(KEY_MADE_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli) ?: return null
        if (madeAt.isAfter(at) || Duration.between(madeAt, at) > REUSE) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        // A file kept is checked again: its ephemerides age with it.
        return runCatching { Agnss.validateFresh(bytes, at) }.map { SatelliteResult.Ready(bytes, madeAt) }.getOrNull()
    }

    private fun fetchRinex(at: Instant): String {
        val failures = ArrayList<String>()
        for (url in sources(at)) {
            try {
                val bytes = download(url)
                val plain = when {
                    UnixCompress.isCompressed(bytes) -> UnixCompress.decompress(bytes, MAX_RINEX)
                    bytes.size > 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte() ->
                        GZIPInputStream(bytes.inputStream()).use { it.readNBytesCompat(MAX_RINEX) }
                    else -> bytes
                }
                return plain.toString(Charsets.US_ASCII)
            } catch (error: Exception) {
                failures += "${URL(url).host}: ${error.message ?: error::class.java.simpleName}"
            }
        }
        throw IOException("no broadcast ephemerides: ${failures.joinToString("; ")}")
    }

    private fun readStatus() = SatelliteStatus(
        enabled = enabled,
        madeAt = prefs.getLong(KEY_MADE_AT, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        bytes = if (file.isFile) file.length().toInt() else 0,
        notes = prefs.getString(KEY_NOTES, null)?.split('\n')?.filter(String::isNotEmpty).orEmpty(),
        failure = prefs.getString(KEY_FAILURE, null),
    )

    companion object {
        /** A file this young is given again: GLONASS's ephemerides, the shortest lived, are good for half an hour. */
        val REUSE: Duration = Duration.ofMinutes(15)

        private const val FILE = "HW_AGNSS_RTCM_33"
        private const val RINEX_FILE = "brdc.rnx"
        private const val KEY_RINEX_AT = "rinex_at"
        private const val MAX_RINEX = 64 * 1024 * 1024
        private const val TIMEOUT_MILLIS = 20_000
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MADE_AT = "made_at"
        private const val KEY_NOTES = "notes"
        private const val KEY_FAILURE = "failure"

        /** As the map download names itself: the app, its version and where its code is. */
        private val USER_AGENT = "OpenBridge/${tech.mmarca.openvitals.bridge.BuildConfig.VERSION_NAME} (+https://github.com/Hale-MTU/OpenBridge)"

        /** The latest snapshot (every 15 minutes, all systems), then today's merged daily file. */
        fun sources(at: Instant): List<String> {
            val day = at.atZone(ZoneOffset.UTC)
            val year = day.year
            // Not in the phone's language: Arabic would write the day in its own digits.
            val doy = "%03d".format(Locale.ROOT, day.dayOfYear)
            return listOf(
                "https://igs.bkg.bund.de/root_ftp/NTRIP/BRDC/brdc_last.rnx.Z",
                "https://igs.bkg.bund.de/root_ftp/IGS/BRDC/$year/$doy/BRDC00WRD_S_$year${doy}0000_01D_MN.rnx.gz",
            )
        }

        @Volatile
        private var instance: SatelliteData? = null

        fun get(context: Context): SatelliteData = instance ?: synchronized(this) {
            instance ?: SatelliteData(
                context.applicationContext.getSharedPreferences("satellites", Context.MODE_PRIVATE),
                File(context.applicationContext.filesDir, "satellites"),
                ::download,
                Instant::now,
            ).also { instance = it }
        }

        /** A file over HTTPS, the user agent naming OpenBridge; throws where the server does not give it. */
        internal fun download(url: String): ByteArray {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
                return connection.inputStream.use { it.readNBytesCompat(MAX_RINEX) }
            } finally {
                connection.disconnect()
            }
        }

        private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > limit) throw IOException("file beyond the limit")
            }
            return out.toByteArray()
        }
    }
}
