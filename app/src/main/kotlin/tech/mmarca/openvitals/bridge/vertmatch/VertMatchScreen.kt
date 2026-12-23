package tech.mmarca.openvitals.bridge.vertmatch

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.vertmatch.api.VertMatchSummary

/** What the screen can ask its host to do. Workouts are named by their session id. */
internal class VertMatchActions(
    val onBack: () -> Unit,
    val onConnect: () -> Unit,
    val onDisconnect: () -> Unit,
    val onReloadSummary: () -> Unit,
    val onSelectBuild: (OpenVitalsBuild) -> Unit,
    val onAskWorkouts: () -> Unit,
    val onAskRoutes: () -> Unit,
    val onSend: (String) -> Unit,
    val onSendAnyway: (String) -> Unit,
    val onCancelSend: () -> Unit,
    val onRemove: (String) -> Unit,
)

@Composable
internal fun VertMatchScreen(
    connection: VertMatchUiState,
    workouts: VertMatchWorkoutsState,
    canReadSummary: Boolean,
    actions: VertMatchActions,
) {
    val connected = connection.status == VertMatchStatus.Connected
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = actions.onBack) { Text(stringResource(R.string.action_back)) }
                Text(stringResource(R.string.vertmatch_name), style = MaterialTheme.typography.headlineSmall)
                if (connection.busy || workouts.loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        item { AboutCard() }
        item { ConnectionCard(connection, actions) }
        if (connected && canReadSummary) {
            item { SummaryCard(connection.summary, connection.busy, actions.onReloadSummary) }
        }
        if (connection.status != VertMatchStatus.NotConfigured) {
            item { WorkoutsHeader(workouts, actions) }
            items(workouts.workouts, key = { it.sessionId }) { workout ->
                WorkoutCard(workout, connection, workouts.confirmNoDistance == workout.sessionId, actions)
            }
        }
    }
}

@Composable
private fun AboutCard() {
    Section(R.string.vertmatch_about) {
        Text(stringResource(R.string.vertmatch_about_body))
        Text(
            stringResource(R.string.vertmatch_about_privacy),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConnectionCard(state: VertMatchUiState, actions: VertMatchActions) {
    Section(R.string.vertmatch_connection) {
        Text(stringResource(statusText(state.status)))
        state.message?.let { Text(stringResource(it)) }
        when (state.status) {
            VertMatchStatus.Connected ->
                OutlinedButton(onClick = actions.onDisconnect, enabled = !state.busy) {
                    Text(stringResource(R.string.vertmatch_disconnect))
                }
            VertMatchStatus.Disconnected, VertMatchStatus.AppStopped ->
                Button(onClick = actions.onConnect, enabled = !state.busy) {
                    Text(stringResource(R.string.vertmatch_connect))
                }
            VertMatchStatus.NotConfigured -> Unit
        }
    }
}

@Composable
private fun SummaryCard(summary: VertMatchSummary?, busy: Boolean, onReload: () -> Unit) {
    Section(R.string.vertmatch_summary) {
        if (summary == null) {
            Text(stringResource(R.string.vertmatch_summary_none))
        } else {
            val race = summary.targetRace
            Text(
                if (race?.name != null) {
                    stringResource(R.string.vertmatch_goal_race, race.name.orEmpty(), race.date.orEmpty())
                } else {
                    stringResource(R.string.vertmatch_no_goal_race)
                },
            )
            val week = summary.week
            Text(
                if (week == null) {
                    stringResource(R.string.vertmatch_load_premium)
                } else {
                    stringResource(
                        R.string.vertmatch_load,
                        week.load.formatted(0),
                        week.ctl.formatted(1),
                        week.atl.formatted(1),
                    )
                },
            )
        }
        OutlinedButton(onClick = onReload, enabled = !busy) { Text(stringResource(R.string.vertmatch_summary_reload)) }
    }
}

@Composable
private fun WorkoutsHeader(state: VertMatchWorkoutsState, actions: VertMatchActions) {
    Section(R.string.group_workouts) {
        if (state.build == null) {
            Text(stringResource(R.string.vertmatch_no_openvitals))
            return@Section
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
        if (!state.workoutsGranted) {
            Text(stringResource(R.string.vertmatch_workouts_not_allowed))
            Button(onClick = actions.onAskWorkouts) { Text(stringResource(R.string.vertmatch_allow_workouts)) }
            return@Section
        }
        if (!state.routesGranted) {
            Text(stringResource(R.string.vertmatch_routes_not_allowed))
            OutlinedButton(onClick = actions.onAskRoutes) { Text(stringResource(R.string.vertmatch_allow_routes)) }
        }
        problemText(state.problem)?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (state.workouts.isEmpty() && !state.loading && state.problem == null) {
            Text(stringResource(R.string.vertmatch_no_workouts))
        }
    }
}

@Composable
private fun WorkoutCard(workout: WorkoutRow, state: VertMatchUiState, confirmNoDistance: Boolean, actions: VertMatchActions) {
    val externalId = VertMatchConnection.externalIdFor(workout.sessionId)
    val connected = state.status == VertMatchStatus.Connected
    val sent = externalId != null && externalId in state.sent
    val deletedThere = externalId != null && externalId in state.known
    val formatter = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(workout.title ?: workout.type.replace('_', ' '), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    R.string.vertmatch_workout_time,
                    formatter.format(workout.start.atZone(ZoneId.systemDefault())),
                    Duration.between(workout.start, workout.end).toMinutes(),
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when {
                externalId == null -> Text(stringResource(R.string.vertmatch_cannot_send))
                deletedThere -> Text(stringResource(R.string.vertmatch_known))
                !connected -> Text(stringResource(R.string.vertmatch_connect_first))
                confirmNoDistance -> {
                    Text(stringResource(R.string.vertmatch_no_distance))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { actions.onSendAnyway(workout.sessionId) }, enabled = !state.busy) {
                            Text(stringResource(R.string.vertmatch_send_anyway))
                        }
                        TextButton(onClick = actions.onCancelSend) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
                sent -> {
                    Text(stringResource(R.string.vertmatch_workout_sent))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { actions.onSend(workout.sessionId) }, enabled = !state.busy) {
                            Text(stringResource(R.string.vertmatch_send_again))
                        }
                        TextButton(onClick = { actions.onRemove(workout.sessionId) }, enabled = !state.busy) {
                            Text(stringResource(R.string.vertmatch_remove))
                        }
                    }
                }
                else -> Button(onClick = { actions.onSend(workout.sessionId) }, enabled = !state.busy) {
                    Text(stringResource(R.string.vertmatch_send))
                }
            }
        }
    }
}

@Composable
private fun Section(@StringRes title: Int, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@StringRes
internal fun statusText(status: VertMatchStatus): Int = when (status) {
    VertMatchStatus.NotConfigured -> R.string.vertmatch_status_not_configured
    VertMatchStatus.Disconnected -> R.string.vertmatch_status_disconnected
    VertMatchStatus.Connected -> R.string.vertmatch_status_connected
    VertMatchStatus.AppStopped -> R.string.vertmatch_status_stopped
}

/** Why the workouts list may be missing rows, in words. Null when it was read whole. */
@StringRes
private fun problemText(problem: String?): Int? = when (problem) {
    null -> null
    "sharing_off" -> R.string.bridge_sharing_off
    "background_read_missing" -> R.string.vertmatch_background_read_missing
    "rate_limited" -> R.string.vertmatch_openvitals_busy
    "denied" -> R.string.vertmatch_not_allowed
    "unavailable" -> R.string.vertmatch_not_shared
    else -> R.string.vertmatch_some_missing
}

/** A dash, never a zero, for a value VertMatch left out: its document says null is "not available". */
private fun Double?.formatted(decimals: Int): String = this?.let { "%.${decimals}f".format(it) } ?: "-"
