package tech.mmarca.openvitals.bridge.satellites

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.BridgeCard

/** The switches for satellite data for OpenWatch's watches, what they do, and how the last files went. */
@Composable
fun SatellitesCard() {
    val context = LocalContext.current
    val data = remember(context) { SatelliteData.get(context) }
    val predicted = remember(context) { PredictedData.get(context) }
    val status by data.status.collectAsStateWithLifecycle()
    val predictedStatus by predicted.status.collectAsStateWithLifecycle()
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .toggleable(value = status.enabled, role = Role.Switch) { on ->
                        data.setEnabled(on)
                        if (!on) predicted.setEnabled(false)
                    }
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.satellites_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = status.enabled, onCheckedChange = null)
            }
            Text(
                stringResource(R.string.satellites_body),
                style = MaterialTheme.typography.bodySmall,
            )
            if (!status.enabled) return@Column
            val made = status.madeAt?.let(::shortTime)
            Text(
                if (made == null) {
                    stringResource(R.string.satellites_none_made)
                } else {
                    pluralStringResource(R.plurals.satellites_made, status.bytes, status.bytes, made)
                },
            )
            CheckNotes(status.notes, status.failure)
            PredictedOrbitsSwitch(predictedStatus, predicted::setEnabled)
        }
    }
}

private fun shortTime(at: Instant): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(at)

/** The second switch: Huawei's predicted orbits, downloaded from Huawei, and how the last set went. */
@Composable
private fun PredictedOrbitsSwitch(status: PredictedStatus, onEnabled: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .padding(top = 12.dp)
            .toggleable(value = status.enabled, role = Role.Switch, onValueChange = onEnabled)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.predicted_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = status.enabled, onCheckedChange = null)
    }
    Text(
        stringResource(R.string.predicted_body),
        style = MaterialTheme.typography.bodySmall,
    )
    if (!status.enabled) return
    val made = status.madeAt?.let(::shortTime)
    Text(
        if (made == null) {
            stringResource(R.string.predicted_none_made)
        } else {
            pluralStringResource(R.plurals.predicted_made, status.bytes, status.bytes, made, status.seedVersion.orEmpty())
        },
    )
    CheckNotes(status.notes, status.failure)
}

/** What the checks found, or why the last try failed: measurements for a bug report, so in English in every language. */
@Composable
private fun CheckNotes(notes: List<String>, failure: String?) {
    notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    failure?.let {
        Text(
            stringResource(R.string.satellites_failed, it),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
