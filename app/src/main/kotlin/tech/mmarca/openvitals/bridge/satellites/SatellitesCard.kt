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

/** The switch for satellite data for OpenWatch's watches, what it does, and how the last file went. */
@Composable
fun SatellitesCard() {
    val context = LocalContext.current
    val data = remember(context) { SatelliteData.get(context) }
    val status by data.status.collectAsStateWithLifecycle()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Satellite data for watches", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(checked = status.enabled, onCheckedChange = data::setEnabled)
            }
            Text(
                "When a Huawei watch connected to OpenWatch asks for GPS assistance data, OpenWatch asks here, and the " +
                    "bridge downloads the latest public broadcast ephemerides from BKG, Germany's federal agency for " +
                    "cartography and geodesy (igs.bkg.bund.de), and makes them into the file the watch takes. Nothing is " +
                    "sent but the download request. A file is made at most every 15 minutes, about 2 MB each.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!status.enabled) return@Column
            val made = status.madeAt?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it) }
            Text(if (made == null) "No file made yet: one is made when OpenWatch asks." else "Last file made $made, ${status.bytes} bytes.")
            status.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            status.failure?.let { Text("Last try failed: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
