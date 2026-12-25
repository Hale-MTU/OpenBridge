package tech.mmarca.openvitals.bridge.satellites

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import java.time.Instant
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.BridgeCard
import tech.mmarca.openvitals.bridge.ui.DetailText
import tech.mmarca.openvitals.bridge.ui.Details
import tech.mmarca.openvitals.bridge.ui.SwitchRow
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.shortMoment
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/**
 * Satellite data for OpenWatch's watches: a switch for each source, with who sees its download, and
 * how the last file went. OpenWatch's own texts name the two switches, so their titles stay.
 */
@Composable
fun SatellitesScreen(
    status: SatelliteStatus,
    predicted: PredictedStatus,
    onEnabled: (Boolean) -> Unit,
    onPredictedEnabled: (Boolean) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        item { Text(stringResource(R.string.satellites_intro)) }
        item {
            SourceCard(
                title = stringResource(R.string.satellites_title),
                body = stringResource(R.string.satellites_body),
                privacy = stringResource(R.string.satellites_privacy),
                enabled = status.enabled,
                onEnabled = onEnabled,
                last = LastFile(status.madeAt, status.failure, R.string.satellites_none_made),
            ) {
                DetailText(stringResource(R.string.satellites_check))
                Findings(status.enabled, status.bytes, status.notes)
            }
        }
        item {
            SourceCard(
                title = stringResource(R.string.predicted_title),
                body = stringResource(R.string.predicted_body),
                privacy = stringResource(R.string.predicted_privacy),
                enabled = predicted.enabled,
                // The predicted orbits are checked against the broadcast ones, so they need the first switch.
                available = status.enabled,
                onEnabled = onPredictedEnabled,
                last = LastFile(predicted.madeAt, predicted.failure, R.string.predicted_none_made),
            ) {
                DetailText(stringResource(R.string.predicted_check))
                if (predicted.enabled) predicted.seedVersion?.let { DetailText(stringResource(R.string.predicted_version, it)) }
                Findings(predicted.enabled, predicted.bytes, predicted.notes)
            }
        }
    }
}

/** How a source's last file went; [none] says when the first is made. */
private class LastFile(val madeAt: Instant?, val failure: String?, val none: Int)

@Composable
private fun SourceCard(
    title: String,
    body: String,
    privacy: String,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    last: LastFile,
    available: Boolean = true,
    details: @Composable () -> Unit,
) {
    BridgeCard {
        SwitchRow(title = title, checked = enabled, onCheckedChange = onEnabled, enabled = available)
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xs),
        ) {
            if (!available) Text(stringResource(R.string.predicted_needs), style = MaterialTheme.typography.bodyMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(privacy, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (enabled) LastFileText(last)
            Details(stringResource(R.string.satellites_details)) { details() }
        }
    }
}

@Composable
private fun LastFileText(last: LastFile) {
    Text(
        when {
            last.failure != null -> stringResource(R.string.satellites_failed, last.failure)
            last.madeAt != null -> stringResource(R.string.satellites_last_made, shortMoment(LocalContext.current, last.madeAt))
            else -> stringResource(last.none)
        },
        style = MaterialTheme.typography.titleSmall,
        color = if (last.failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}

/** What the checks found in the last file: measurements for a bug report, so in English in every language. */
@Composable
private fun Findings(enabled: Boolean, bytes: Int, notes: List<String>) {
    if (!enabled) return
    if (bytes > 0) {
        val size = Formatter.formatShortFileSize(LocalContext.current, bytes.toLong())
        DetailText(stringResource(R.string.satellites_size, size))
    }
    notes.forEach { DetailText(it) }
}
