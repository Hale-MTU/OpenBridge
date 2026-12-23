package tech.mmarca.openvitals.bridge.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.GroupReading
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsGroup
import tech.mmarca.openvitals.bridge.openvitals.ReadResult
import tech.mmarca.openvitals.bridge.satellites.SatellitesCard

/** What the screen can ask its host to do. */
class BridgeActions(
    val onSelectBuild: (OpenVitalsBuild) -> Unit,
    val onAskAll: () -> Unit,
    val onAsk: (OpenVitalsGroup) -> Unit,
    val onRead: (OpenVitalsGroup) -> Unit,
    val onReadAll: () -> Unit,
    val onOpenSharingSettings: () -> Unit,
    val onOpenMaps: () -> Unit,
    /** Null in a build without VertMatch (no client id): the screen then leaves it out. */
    val onOpenVertMatch: (() -> Unit)?,
)

@Composable
fun BridgeScreen(state: BridgeUiState, actions: BridgeActions) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item { Header(state, actions) }
        item { ServicesCard(actions) }
        item { SatellitesCard() }
        if (state.build != null) {
            items(state.groups, key = { it.group.name }) { group -> GroupCard(group, actions) }
        }
    }
}

@Composable
private fun Header(state: BridgeUiState, actions: BridgeActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        if (state.build == null) {
            Text(stringResource(R.string.bridge_no_openvitals))
            return@Column
        }
        if (state.builds.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.builds.forEach { build ->
                    FilterChip(
                        selected = build == state.build,
                        onClick = { actions.onSelectBuild(build) },
                        label = { Text(build.name.lowercase()) },
                    )
                }
            }
        }
        Text(stringResource(R.string.bridge_reading_from, state.build.packageName))
        val status = state.sharingStatus ?: state.sharingProblem?.let { problemText(it) } ?: "…"
        Text(stringResource(R.string.bridge_sharing_status, status, state.apiVersion?.toString() ?: "?"))
        if (state.sharingStatus == "sharing_off") {
            Text(stringResource(R.string.bridge_sharing_off), color = MaterialTheme.colorScheme.error)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = actions.onAskAll) { Text(stringResource(R.string.bridge_ask_all)) }
            OutlinedButton(onClick = actions.onReadAll, enabled = !state.busy) {
                Text(stringResource(R.string.bridge_read_all))
            }
        }
        TextButton(onClick = actions.onOpenSharingSettings) {
            Text(stringResource(R.string.bridge_open_sharing_settings))
        }
        if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
}

/** The services the bridge can pass data on to. Each has a screen of its own. */
@Composable
private fun ServicesCard(actions: BridgeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.bridge_services), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.bridge_maps_body))
            OutlinedButton(onClick = actions.onOpenMaps) { Text(stringResource(R.string.bridge_open_maps)) }
            actions.onOpenVertMatch?.let { openVertMatch ->
                Text(stringResource(R.string.bridge_vertmatch_body))
                OutlinedButton(onClick = openVertMatch) { Text(stringResource(R.string.bridge_open_vertmatch)) }
            }
        }
    }
}

@Composable
private fun GroupCard(state: GroupState, actions: BridgeActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(state.group.title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(stringResource(if (state.granted) R.string.group_allowed else R.string.group_not_allowed))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!state.granted) {
                    OutlinedButton(onClick = { actions.onAsk(state.group) }) { Text(stringResource(R.string.group_ask)) }
                }
                OutlinedButton(onClick = { actions.onRead(state.group) }) { Text(stringResource(R.string.group_read)) }
            }
            state.reading?.results?.forEach { (label, result) -> ResultLine(label, result) }
        }
    }
}

/** One table's outcome: its row count and status, and the first rows as text. */
@Composable
private fun ResultLine(label: String, result: ReadResult) {
    val name = tableName(label)
    val summary = if (result is ReadResult.Read) {
        val rows = result.table.rows.size
        val status = result.table.status ?: stringResource(R.string.read_no_status)
        val read = pluralStringResource(R.plurals.read_rows, rows, rows, name, status)
        result.table.historyStart?.let { stringResource(R.string.read_history, read, it) } ?: read
    } else {
        "$name: ${problemText(result)}"
    }
    Text(summary, style = MaterialTheme.typography.bodyMedium)
    if (result is ReadResult.Read) {
        result.table.rows.take(PreviewRows).forEach { row ->
            Text(
                result.table.columns.zip(row).joinToString(" ") { (name, value) -> "$name=$value" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

/** Why a query gave no table, or null when it gave one. The reason itself comes from Android or OpenVitals, in English. */
@Composable
private fun problemText(result: ReadResult): String? = when (result) {
    is ReadResult.Read -> null
    is ReadResult.Denied -> stringResource(R.string.read_denied, result.message)
    is ReadResult.Failed -> stringResource(R.string.read_failed, result.message)
    ReadResult.Unavailable -> stringResource(R.string.read_unavailable)
}

/** The name of a table, from the label [GroupReading] files its result under. */
@Composable
private fun tableName(label: String): String = when (label) {
    "daily" -> stringResource(R.string.table_daily)
    "samples" -> stringResource(R.string.table_samples)
    "sessions" -> stringResource(R.string.table_sessions)
    "workouts" -> stringResource(R.string.group_workouts)
    "routes" -> stringResource(R.string.group_routes)
    else -> stringResource(R.string.table_route, label.removePrefix("route "))
}

/** The group's name, as OpenVitals' "Share with other apps" settings write it. */
@get:StringRes
private val OpenVitalsGroup.title: Int
    get() = when (this) {
        OpenVitalsGroup.ACTIVITY -> R.string.group_activity
        OpenVitalsGroup.WORKOUTS -> R.string.group_workouts
        OpenVitalsGroup.ROUTES -> R.string.group_routes
        OpenVitalsGroup.SLEEP -> R.string.group_sleep
        OpenVitalsGroup.HEART -> R.string.group_heart
        OpenVitalsGroup.VITALS -> R.string.group_vitals
        OpenVitalsGroup.BODY -> R.string.group_body
        OpenVitalsGroup.NUTRITION -> R.string.group_nutrition
        OpenVitalsGroup.RECOVERY -> R.string.group_recovery
        OpenVitalsGroup.CYCLE -> R.string.group_cycle
        OpenVitalsGroup.SEXUAL_ACTIVITY -> R.string.group_sexual_activity
    }

private const val PreviewRows = 3
