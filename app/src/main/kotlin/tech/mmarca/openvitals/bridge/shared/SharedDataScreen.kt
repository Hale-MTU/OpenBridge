package tech.mmarca.openvitals.bridge.shared

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import tech.mmarca.openvitals.bridge.BuildConfig
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsGroup
import tech.mmarca.openvitals.bridge.ui.BridgeCard
import tech.mmarca.openvitals.bridge.ui.DetailText
import tech.mmarca.openvitals.bridge.ui.Details
import tech.mmarca.openvitals.bridge.ui.OpenVitalsState
import tech.mmarca.openvitals.bridge.ui.notAnswering
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/** What the screen can ask its host to do. */
class SharedDataActions(
    val onSelectBuild: (OpenVitalsBuild) -> Unit,
    val onAllow: (OpenVitalsGroup) -> Unit,
    val onOpen: (OpenVitalsGroup) -> Unit,
    val onOpenSharingSettings: () -> Unit,
    val onOpenAppSettings: () -> Unit,
    val onTryAgain: () -> Unit,
)

@Composable
fun SharedDataScreen(state: SharedDataUiState, actions: SharedDataActions) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        item { Intro(state, actions) }
        if (state.build == null) return@LazyColumn
        problem(state, actions)
        item { GroupsCard(state.allowed, actions) }
        item { ManageCard(state, actions) }
    }
}

@Composable
private fun Intro(state: SharedDataUiState, actions: SharedDataActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (state.openVitals == OpenVitalsState.Missing) {
            Text(stringResource(R.string.home_openvitals_missing))
            return@Column
        }
        Text(stringResource(R.string.shared_intro))
        Text(
            stringResource(if (BuildConfig.VERTMATCH_ENABLED) R.string.shared_used_by_vertmatch else R.string.shared_not_used),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    }
}

/** What keeps the groups from being read, or from being allowed, with the one thing to do about it. */
private fun LazyListScope.problem(state: SharedDataUiState, actions: SharedDataActions) {
    val openVitals = state.openVitals
    when {
        openVitals == OpenVitalsState.SharingOff -> item {
            ProblemCard(stringResource(R.string.bridge_sharing_off), R.string.bridge_open_sharing_settings, actions.onOpenSharingSettings)
        }
        openVitals is OpenVitalsState.NotAnswering -> item {
            ProblemCard(notAnswering(openVitals.reason), R.string.action_try_again, actions.onTryAgain)
        }
        state.refused -> item {
            ProblemCard(stringResource(R.string.shared_refused), R.string.shared_open_app_settings, actions.onOpenAppSettings)
        }
    }
}

@Composable
private fun ProblemCard(text: String, @StringRes action: Int, onAction: () -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = onAction) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun GroupsCard(allowed: Set<OpenVitalsGroup>, actions: SharedDataActions) {
    BridgeCard {
        OpenVitalsGroup.entries.forEachIndexed { index, group ->
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = Spacing.lg))
            GroupRow(group, group in allowed, actions)
        }
    }
}

/** An allowed group opens what it gives; one that is not has the button that asks Android for it. */
@Composable
private fun GroupRow(group: OpenVitalsGroup, allowed: Boolean, actions: SharedDataActions) {
    val name = stringResource(group.title)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (allowed) Modifier.clickable(role = Role.Button) { actions.onOpen(group) } else Modifier)
            .heightIn(min = 56.dp)
            .padding(start = Spacing.lg, end = if (allowed) Spacing.lg else Spacing.xs),
    ) {
        Text(name, modifier = Modifier.weight(1f))
        if (allowed) {
            Text(
                stringResource(R.string.group_allowed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // Eleven buttons that all say "Allow" tell TalkBack nothing: each says what it allows.
            val label = stringResource(R.string.group_allow_named, name)
            TextButton(
                onClick = { actions.onAllow(group) },
                modifier = Modifier.semantics { contentDescription = label },
            ) { Text(stringResource(R.string.group_allow)) }
        }
    }
}

/** Where to take a permission back, and what a bug report needs. */
@Composable
private fun ManageCard(state: SharedDataUiState, actions: SharedDataActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(R.string.shared_take_back),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = actions.onOpenAppSettings, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.shared_open_app_settings))
        }
        TextButton(onClick = actions.onOpenSharingSettings, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.bridge_open_sharing_settings))
        }
        Details(stringResource(R.string.details_technical)) {
            DetailText(stringResource(R.string.bridge_reading_from, state.build?.packageName.orEmpty()))
            DetailText(stringResource(R.string.bridge_sharing_status, state.status ?: "?", state.apiVersion?.toString() ?: "?"))
        }
    }
}

/** The group's name, as OpenVitals' "Share with other apps" settings write it. */
@get:StringRes
val OpenVitalsGroup.title: Int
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
