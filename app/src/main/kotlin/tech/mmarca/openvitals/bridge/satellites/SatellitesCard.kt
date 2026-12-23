package tech.mmarca.openvitals.bridge.satellites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The switches for satellite data for OpenWatch's watches, what they do, and how the last files went. */
@Composable
fun SatellitesCard() {
    val context = LocalContext.current
    val data = remember(context) { SatelliteData.get(context) }
    val predicted = remember(context) { PredictedData.get(context) }
    val status by data.status.collectAsStateWithLifecycle()
    val predictedStatus by predicted.status.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Satellite data for watches", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = status.enabled,
                    onCheckedChange = { on ->
                        data.setEnabled(on)
                        if (!on) predicted.setEnabled(false)
                    },
                )
            }
            Text(
                "When a Huawei watch connected to OpenWatch asks for GPS assistance data, OpenWatch asks here, and the " +
                    "bridge downloads the latest public broadcast ephemerides from BKG, Germany's federal agency for " +
                    "cartography and geodesy (igs.bkg.bund.de), and makes them into the file the watch takes. Nothing is " +
                    "sent but the download request. A file is made at most every 15 minutes, about 2 MB each. Each satellite in " +
                    "it is checked against its broadcast before: one out of place is left out, and with several out of " +
                    "place the watch gets no file.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!status.enabled) return@Column
            val made = status.madeAt?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it) }
            Text(if (made == null) "No file made yet: one is made when OpenWatch asks." else "Last file made $made, ${status.bytes} bytes.")
            status.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            status.failure?.let { Text("Last try failed: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            PredictedOrbitsSwitch(predictedStatus, predicted::setEnabled)
        }
    }
}

private fun shortTime(at: java.time.Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(at)

/** The second switch: Huawei's predicted orbits, downloaded from Huawei, and how the last set went. */
@Composable
private fun PredictedOrbitsSwitch(status: PredictedStatus, onEnabled: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
        Text("Predicted orbits from Huawei", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Switch(checked = status.enabled, onCheckedChange = onEnabled)
    }
    Text(
        "Huawei watches also ask for the satellites' predicted orbits for the coming days; without them, a watch's " +
            "Update can end in \"timed out\". With this on, the bridge downloads the file Huawei Health makes them from " +
            "(HiEE.dat, about 460 KB, at most once a day) from Huawei's servers, without an account, and converts it " +
            "as Huawei Health does. Huawei sees your phone's IP address and that the file was downloaded. Each set is " +
            "checked against the broadcast orbits before a watch gets it, as wrong data has damaged watches: a satellite " +
            "out of place is left out, and with several out of place the set is refused.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (!status.enabled) return
    val made = status.madeAt?.let(::shortTime)
    Text(
        if (made == null) "No set made yet: one is made when OpenWatch asks." else
            "Last set made $made from Huawei's file ${status.seedVersion}, ${status.bytes} bytes.",
    )
    status.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    status.failure?.let { Text("Last try failed: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}
