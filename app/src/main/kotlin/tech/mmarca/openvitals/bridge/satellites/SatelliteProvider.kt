package tech.mmarca.openvitals.bridge.satellites

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException

/**
 * Gives OpenWatch, which has no internet permission, the GPS assistance data its watches ask for:
 * one call, [METHOD], answered with the file and when it was made ([SatelliteData.fresh]), made
 * while the call waits where none fresh is kept. A second call, [METHOD_PREDICTED], makes or
 * keeps Huawei's predicted orbits ([PredictedData.fresh]); they are too big for the answer, so
 * OpenWatch then reads them, zipped, from [PREDICTED_PATH]. Only OpenWatch's own packages are
 * answered, so no other app can have the phone download on its behalf.
 */
class SatelliteProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == METHOD_PREDICTED) return predicted()
        if (method != METHOD) return null
        if (callingPackage !in CALLERS) return Bundle().apply { putString(STATUS, "refused") }
        val context = context ?: return null
        return Bundle().apply {
            when (val result = SatelliteData.get(context).fresh()) {
                is SatelliteResult.Ready -> {
                    putString(STATUS, "ready")
                    putByteArray(AGNSS, result.agnss)
                    putLong(MADE_AT, result.madeAt.toEpochMilli())
                }
                SatelliteResult.Off -> putString(STATUS, "off")
                is SatelliteResult.Failed -> putString(STATUS, "failed")
            }
        }
    }

    private fun predicted(): Bundle? {
        if (callingPackage !in CALLERS) return Bundle().apply { putString(STATUS, "refused") }
        val context = context ?: return null
        return Bundle().apply {
            when (val result = PredictedData.get(context).fresh()) {
                is PredictedResult.Ready -> {
                    putString(STATUS, "ready")
                    putLong(MADE_AT, result.madeAt.toEpochMilli())
                    putString(SEED_VERSION, result.seedVersion)
                    putLong(SIZE, result.file.length())
                }
                PredictedResult.Off -> putString(STATUS, "off")
                is PredictedResult.Failed -> putString(STATUS, "failed")
            }
        }
    }

    /** The predicted orbits last made, zipped, read-only, for OpenWatch's packages only. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (callingPackage !in CALLERS) throw SecurityException("not for this app")
        if (mode != "r" || uri.pathSegments != listOf(PREDICTED_PATH)) throw FileNotFoundException(uri.toString())
        val context = context ?: throw FileNotFoundException(uri.toString())
        val ready = PredictedData.get(context).latest() ?: throw FileNotFoundException("no predicted orbits made")
        return ParcelFileDescriptor.open(ready, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val METHOD = "agnss"
        const val STATUS = "status"
        const val AGNSS = "HW_AGNSS_RTCM_33"
        const val MADE_AT = "made_at"
        const val METHOD_PREDICTED = "predicted"
        const val SEED_VERSION = "seed_version"
        const val SIZE = "size"
        const val PREDICTED_PATH = "predicted"

        /** OpenWatch's builds: its release and nightly share one id; its debug and CI builds have their own. */
        val CALLERS = setOf("tech.mmarca.openwatch", "tech.mmarca.openwatch.debug", "tech.mmarca.openwatch.ci")
    }
}
