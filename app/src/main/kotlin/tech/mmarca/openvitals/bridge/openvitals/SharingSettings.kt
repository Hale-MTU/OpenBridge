package tech.mmarca.openvitals.bridge.openvitals

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import tech.mmarca.openvitals.bridge.R

/**
 * OpenVitals' sharing settings are OpenVitals' own main screen, so they open in OpenVitals' task.
 * Started in the bridge's task, they stayed on top of it, and the bridge's icon showed OpenVitals.
 */
fun Context.openSharingSettings(build: OpenVitalsBuild?) {
    val intent = Intent(OpenVitalsApi.ACTION_MANAGE_DATA_SHARING)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .apply { build?.let { setPackage(it.packageName) } }
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.bridge_no_sharing_settings, Toast.LENGTH_SHORT).show()
    }
}
