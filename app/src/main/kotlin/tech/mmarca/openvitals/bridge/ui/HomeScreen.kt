package tech.mmarca.openvitals.bridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/** What the first screen can ask its host to do. */
class HomeActions(
    val onGetOpenVitals: () -> Unit,
    val onOpenSharingSettings: () -> Unit,
    val onTryAgain: () -> Unit,
    val onOpenMaps: () -> Unit,
    val onOpenSharedData: () -> Unit,
    val onOpenSatellites: () -> Unit,
    /** Null in a build without VertMatch (no client id): the screen then leaves it out. */
    val onOpenVertMatch: (() -> Unit)?,
    val onOpenPrivacyPolicy: () -> Unit,
)

/** What OpenBridge does, by the app it does it for, each with how it stands now. The rest is a tap away. */
@Composable
fun HomeScreen(state: HomeUiState, satellites: SatellitesSummary, actions: HomeActions) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        item { OpenVitalsCard(state.openVitals, actions) }
        item { SectionHeader(stringResource(R.string.home_for_openvitals)) }
        item {
            LinkCard(
                icon = R.drawable.ic_map,
                title = stringResource(R.string.home_maps),
                status = mapsText(state.maps),
                problem = state.maps is MapsSummary.Failed,
                onClick = actions.onOpenMaps,
            )
        }
        item {
            LinkCard(
                icon = R.drawable.ic_shared_data,
                title = stringResource(R.string.shared_title),
                status = stringResource(R.string.home_shared_body),
                onClick = actions.onOpenSharedData,
            )
        }
        item { SectionHeader(stringResource(R.string.home_for_openwatch)) }
        item {
            LinkCard(
                icon = R.drawable.ic_satellite,
                title = stringResource(R.string.satellites_title),
                status = satellitesText(satellites),
                problem = satellites is SatellitesSummary.Failed || satellites is SatellitesSummary.PredictedFailed,
                onClick = actions.onOpenSatellites,
            )
        }
        actions.onOpenVertMatch?.let { openVertMatch ->
            item { SectionHeader(stringResource(R.string.home_online_services)) }
            item {
                LinkCard(
                    icon = R.drawable.ic_run,
                    title = stringResource(R.string.vertmatch_name),
                    status = stringResource(R.string.home_vertmatch_body),
                    onClick = openVertMatch,
                )
            }
        }
        item {
            TextButton(onClick = actions.onOpenPrivacyPolicy) { Text(stringResource(R.string.home_privacy_policy)) }
        }
    }
}

/** How OpenVitals stands, and at most one thing to do about it. */
@Composable
private fun OpenVitalsCard(state: OpenVitalsState, actions: HomeActions) {
    BridgeCard {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(stringResource(R.string.openvitals_name), style = MaterialTheme.typography.titleMedium)
            Text(
                when (state) {
                    OpenVitalsState.Checking -> ""
                    OpenVitalsState.Missing -> stringResource(R.string.home_openvitals_missing)
                    OpenVitalsState.SharingOff -> stringResource(R.string.home_openvitals_sharing_off)
                    is OpenVitalsState.NotAnswering -> notAnswering(state.reason)
                    is OpenVitalsState.Sharing ->
                        pluralStringResource(R.plurals.home_openvitals_sharing, state.allowed, state.allowed, state.groups)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (state) {
                OpenVitalsState.Missing ->
                    Button(onClick = actions.onGetOpenVitals) { Text(stringResource(R.string.home_get_openvitals)) }
                OpenVitalsState.SharingOff -> OutlinedButton(onClick = actions.onOpenSharingSettings) {
                    Text(stringResource(R.string.bridge_open_sharing_settings))
                }
                is OpenVitalsState.NotAnswering ->
                    OutlinedButton(onClick = actions.onTryAgain) { Text(stringResource(R.string.action_try_again)) }
                OpenVitalsState.Checking, is OpenVitalsState.Sharing -> Unit
            }
        }
    }
}

/** The reason, when there is one, comes from Android or OpenVitals, in English. */
@Composable
fun notAnswering(reason: String?): String = if (reason == null) {
    stringResource(R.string.openvitals_not_answering)
} else {
    stringResource(R.string.openvitals_not_answering_reason, reason)
}

@Composable
private fun mapsText(maps: MapsSummary): String = when (maps) {
    MapsSummary.Nothing -> stringResource(R.string.home_maps_body)
    is MapsSummary.Downloading ->
        maps.percent?.let { stringResource(R.string.home_maps_downloading, maps.region, it) }
            ?: stringResource(R.string.maps_downloading, maps.region)
    is MapsSummary.Failed -> stringResource(R.string.maps_not_downloaded, maps.region)
    is MapsSummary.Stopped -> stringResource(R.string.home_maps_stopped, maps.region)
    is MapsSummary.Waiting -> stringResource(R.string.home_maps_waiting, maps.regions.joinToString(", "))
}

@Composable
private fun satellitesText(satellites: SatellitesSummary): String = when (satellites) {
    SatellitesSummary.Off -> stringResource(R.string.home_satellites_off)
    SatellitesSummary.NoneMade -> stringResource(R.string.home_satellites_none_made)
    is SatellitesSummary.Made -> stringResource(R.string.home_satellites_made, shortMoment(LocalContext.current, satellites.at))
    is SatellitesSummary.Failed -> stringResource(R.string.satellites_failed, satellites.reason)
    is SatellitesSummary.PredictedFailed -> stringResource(R.string.home_predicted_failed, satellites.reason)
}
