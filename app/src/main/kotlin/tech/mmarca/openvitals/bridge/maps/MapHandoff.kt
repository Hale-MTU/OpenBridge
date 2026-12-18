package tech.mmarca.openvitals.bridge.maps

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild

/**
 * Hands a region to OpenVitals. OpenVitals has no internet permission, so it cannot download a
 * map; it takes one from another app the way it takes one from the file picker. The bridge
 * starts OpenVitals' import screen by name with the files as `content://` URIs of its own file
 * provider. OpenVitals asks the user, imports them in the background, and deletes each file
 * from the bridge once it has a copy: hence a read and a write grant, given to OpenVitals'
 * package so they outlast the screen, until the phone restarts.
 */
object MapHandoff {
    /** OpenVitals' import screen. The same name in every OpenVitals build; the package picks the build. */
    const val ImportAction = "tech.mmarca.openvitals.action.IMPORT_OFFLINE_MAPS"

    /** What OpenVitals starts the bridge's map screen with. */
    const val DownloadAction = "tech.mmarca.openvitals.bridge.action.DOWNLOAD_MAPS"

    private const val Grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    /** The installed OpenVitals builds that take maps, preferred first. An older one does not. */
    fun targets(context: Context): List<OpenVitalsBuild> = OpenVitalsBuild.entries.filter { build ->
        context.packageManager.queryIntentActivities(Intent(ImportAction).setPackage(build.packageName), 0).isNotEmpty()
    }

    fun uris(context: Context, set: MapSet): List<Uri> =
        set.files.map { FileProvider.getUriForFile(context, authority(context), it) }

    fun intent(context: Context, target: OpenVitalsBuild, uris: List<Uri>): Intent {
        require(uris.isNotEmpty()) { "nothing to hand over" }
        val clip = ClipData(
            ClipDescription("maps", arrayOf("application/octet-stream")),
            ClipData.Item(uris.first()),
        )
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        uris.forEach { context.grantUriPermission(target.packageName, it, Grants) }
        return Intent(ImportAction)
            .setPackage(target.packageName)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .addFlags(Grants)
            .also { it.clipData = clip }
    }

    /** OpenVitals said no, or has taken the files: take the grants back. */
    fun revoke(context: Context, target: OpenVitalsBuild, uris: List<Uri>) = revoke(context, target.packageName, uris)

    fun revoke(context: Context, targetPackage: String, uris: List<Uri>) {
        uris.forEach { context.revokeUriPermission(targetPackage, it, Grants) }
    }

    private fun authority(context: Context): String = "${context.packageName}.maps"
}
