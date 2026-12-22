package tech.mmarca.openvitals.bridge.satellites

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Gives OpenWatch, which has no internet permission, the GPS assistance data its watches ask for:
 * one call, [METHOD], answered with the file and when it was made ([SatelliteData.fresh]), made
 * while the call waits where none fresh is kept. Only OpenWatch's own packages are answered, so no
 * other app can have the phone download on its behalf; the data itself is public.
 */
class SatelliteProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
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

        /** OpenWatch's builds: its release, nightly and debug share one id; its CI build has its own. */
        val CALLERS = setOf("tech.mmarca.openwatch", "tech.mmarca.openwatch.ci")
    }
}
