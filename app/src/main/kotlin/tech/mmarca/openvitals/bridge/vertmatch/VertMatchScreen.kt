package tech.mmarca.openvitals.bridge.vertmatch

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.time.Duration
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.shared.GroupPreview
import tech.mmarca.openvitals.bridge.ui.BridgeCard
import tech.mmarca.openvitals.bridge.ui.DetailText
import tech.mmarca.openvitals.bridge.ui.Details
import tech.mmarca.openvitals.bridge.ui.SectionHeader
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.shortMoment
import tech.mmarca.openvitals.bridge.ui.theme.Spacing
import tech.mmarca.openvitals.bridge.vertmatch.api.VertMatchSummary

/** What the screen can ask its host to do. Workouts are named by their session id. */
internal class VertMatchActions(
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

/** The connection first, then the training summary, then the workouts, each with the one thing to do with it. */
@Composable
internal fun VertMatchScreen(
    connection: VertMatchUiState,
    workouts: VertMatchWorkoutsState,
    canReadSummary: Boolean,
    actions: VertMatchActions,
) {
    val connected = connection.status == VertMatchStatus.Connected
    LazyColumn(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        if (connection.busy || workouts.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        }
        item { ConnectionCard(connection, actions) }
        if (connected && canReadSummary) {
            item { SummaryCard(connection.summary, connection.busy, actions.onReloadSummary) }
        }
        if (connection.status != VertMatchStatus.NotConfigured) {
            item { SectionHeader(stringResource(R.string.group_workouts)) }
            item { WorkoutsStatus(workouts, connected, actions) }
            items(workouts.workouts, key = { it.sessionId }) { workout ->
                WorkoutCard(workout, WorkoutState.of(workout.sessionId, connection), busy = connection.busy, actions = actions)
            }
        }
    }
    workouts.confirmNoDistance?.let { sessionId ->
        AlertDialog(
            onDismissRequest = actions.onCancelSend,
            title = { Text(stringResource(R.string.vertmatch_no_distance_title)) },
            text = { Text(stringResource(R.string.vertmatch_no_distance)) },
            confirmButton = {
                TextButton(onClick = { actions.onSendAnyway(sessionId) }) { Text(stringResource(R.string.vertmatch_send_anyway)) }
            },
            dismissButton = { TextButton(onClick = actions.onCancelSend) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Before connecting, what is sent and received stands open to be read; once connected, a tap away. */
@Composable
private fun ConnectionCard(state: VertMatchUiState, actions: VertMatchActions) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(statusText(state.status)), style = MaterialTheme.typography.titleMedium)
            when (state.status) {
                VertMatchStatus.Connected -> {
                    Muted(stringResource(R.string.vertmatch_connected_body))
                    OutlinedButton(onClick = actions.onDisconnect, enabled = !state.busy) {
                        Text(stringResource(R.string.vertmatch_disconnect))
                    }
                    Details(stringResource(R.string.vertmatch_what_is_sent)) {
                        DetailText(stringResource(R.string.vertmatch_about_privacy))
                        DetailText(stringResource(R.string.vertmatch_about_deleting))
                    }
                }
                VertMatchStatus.Disconnected, VertMatchStatus.AppStopped -> {
                    Muted(stringResource(R.string.vertmatch_about_body))
                    Muted(stringResource(R.string.vertmatch_about_privacy))
                    Muted(stringResource(R.string.vertmatch_about_deleting))
                    Button(onClick = actions.onConnect, enabled = !state.busy) {
                        Text(stringResource(R.string.vertmatch_connect))
                    }
                }
                VertMatchStatus.NotConfigured -> Unit
            }
        }
    }
}

@Composable
private fun SummaryCard(summary: VertMatchSummary?, busy: Boolean, onReload: () -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(stringResource(R.string.vertmatch_summary), style = MaterialTheme.typography.titleMedium)
            if (summary == null) {
                Muted(stringResource(R.string.vertmatch_summary_none))
            } else {
                val race = summary.targetRace
                Muted(
                    if (race?.name != null) {
                        stringResource(R.string.vertmatch_goal_race, race.name.orEmpty(), race.date.orEmpty())
                    } else {
                        stringResource(R.string.vertmatch_no_goal_race)
                    },
                )
                val week = summary.week
                if (week == null) {
                    Muted(stringResource(R.string.vertmatch_load_premium))
                } else {
                    Text(stringResource(R.string.vertmatch_week), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Figure(stringResource(R.string.vertmatch_load), week.load.formatted(0), Modifier.weight(1f))
                        Figure(stringResource(R.string.vertmatch_fitness), week.ctl.formatted(1), Modifier.weight(1f))
                        Figure(stringResource(R.string.vertmatch_fatigue), week.atl.formatted(1), Modifier.weight(1f))
                    }
                }
            }
            OutlinedButton(onClick = onReload, enabled = !busy) { Text(stringResource(R.string.vertmatch_summary_reload)) }
        }
    }
}

@Composable
private fun Figure(name: String, value: String, modifier: Modifier) {
    // One stop for TalkBack: a number without its name says nothing.
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Muted(name)
    }
}

/** Why the list may be short or empty, and the one thing to do about it. */
@Composable
private fun WorkoutsStatus(state: VertMatchWorkoutsState, connected: Boolean, actions: VertMatchActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (state.build == null) {
            Text(stringResource(R.string.vertmatch_no_openvitals))
            return@Column
        }
        if (state.builds.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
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
            return@Column
        }
        if (!connected) Muted(stringResource(R.string.vertmatch_connect_first))
        if (!state.routesGranted) {
            Muted(stringResource(R.string.vertmatch_routes_not_allowed))
            OutlinedButton(onClick = actions.onAskRoutes) { Text(stringResource(R.string.vertmatch_allow_routes)) }
        }
        problemText(state.problem)?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (state.workouts.isEmpty() && !state.loading && state.problem == null) {
            Muted(stringResource(R.string.vertmatch_no_workouts))
        }
    }
}

/** A workout in one row. One already on VertMatch opens to send it again or to remove it. */
@Composable
private fun WorkoutCard(workout: WorkoutRow, state: WorkoutState, busy: Boolean, actions: VertMatchActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    val sent = state == WorkoutState.Sent
    val openOrClosed = stringResource(if (open) R.string.details_open else R.string.details_closed)
    BridgeCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (sent) Modifier.clickable(role = Role.Button) { open = !open }.semantics { stateDescription = openOrClosed } else Modifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(workout.title ?: GroupPreview.readable(workout.type), style = MaterialTheme.typography.titleSmall)
                Muted(
                    stringResource(
                        R.string.vertmatch_workout_time,
                        shortMoment(LocalContext.current, workout.start),
                        Duration.between(workout.start, workout.end).toMinutes(),
                    ),
                )
                if (state == WorkoutState.DeletedThere) Muted(stringResource(R.string.vertmatch_known))
                if (state == WorkoutState.CannotSend) Muted(stringResource(R.string.vertmatch_cannot_send))
            }
            if (state == WorkoutState.CanSend) {
                Button(onClick = { actions.onSend(workout.sessionId) }, enabled = !busy) { Text(stringResource(R.string.vertmatch_send)) }
            }
            if (sent) {
                Muted(stringResource(R.string.vertmatch_on_vertmatch))
                Icon(
                    painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(if (open) 180f else 0f),
                )
            }
        }
        if (sent && open) {
            Column(modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm)) {
                Muted(stringResource(R.string.vertmatch_workout_sent))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedButton(onClick = { actions.onSend(workout.sessionId) }, enabled = !busy) {
                        Text(stringResource(R.string.vertmatch_send_again))
                    }
                    TextButton(onClick = { actions.onRemove(workout.sessionId) }, enabled = !busy) {
                        Text(stringResource(R.string.vertmatch_remove))
                    }
                }
            }
        }
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    "background_read_missing" -> R.string.openvitals_background_read_missing
    "rate_limited" -> R.string.openvitals_busy
    "denied" -> R.string.vertmatch_not_allowed
    "unavailable" -> R.string.vertmatch_not_shared
    else -> R.string.vertmatch_some_missing
}

/** A dash, never a zero, for a value VertMatch left out: its document says null is "not available". */
private fun Double?.formatted(decimals: Int): String = this?.let { "%.${decimals}f".format(it) } ?: "-"
