package tech.mmarca.openvitals.bridge.maps

import android.content.Context
import androidx.annotation.StringRes
import androidx.work.Data
import java.io.IOException
import tech.mmarca.openvitals.bridge.R

/**
 * What went wrong with the mirror or a download. It is put in words when it is shown, so a failure
 * a download left in WorkManager reads in the phone's language of now. [detail] is a file size for
 * [Kind.SPACE], else the reason as it came: the mirror's answer or Android's message, in English.
 */
data class MapsError(val kind: Kind, val detail: String? = null) {
    enum class Kind(@param:StringRes val text: Int) {
        LIST(R.string.maps_error_list),
        DETAILS(R.string.maps_error_details),
        DOWNLOAD(R.string.maps_error_download),
        NOTHING(R.string.maps_error_nothing),
        SPACE(R.string.maps_error_space),
        GONE(R.string.maps_error_gone),
        STOPPED(R.string.maps_error_stopped),
    }

    fun describe(context: Context): String =
        context.getString(kind.text, detail ?: context.getString(R.string.maps_error_no_connection))

    companion object {
        /** A connection that broke without a message shows as "no connection"; any other error by its name. */
        fun of(kind: Kind, error: Throwable) =
            MapsError(kind, error.message ?: error.javaClass.simpleName.takeIf { error !is IOException })

        /**
         * Why a download failed, from the output it left. OpenBridge 0.2.0 left the words
         * themselves, which name no [Kind]: they show as the reason.
         */
        fun from(output: Data): MapsError? {
            val name = output.getString(MapDownloadWorker.KeyError) ?: return null
            val kind = Kind.entries.firstOrNull { it.name == name }
                ?: return MapsError(Kind.DOWNLOAD, name.removeSuffix("."))
            return MapsError(kind, output.getString(MapDownloadWorker.KeyErrorDetail))
        }
    }
}
