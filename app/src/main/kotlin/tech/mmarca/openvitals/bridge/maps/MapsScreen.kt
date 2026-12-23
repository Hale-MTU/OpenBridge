package tech.mmarca.openvitals.bridge.maps

import android.text.format.Formatter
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.ui.BridgeCard

/** What the screen can ask its host to do. */
class MapsActions(
    val onOpen: (String) -> Unit,
    val onUp: () -> Unit,
    val onSelect: (MirrorEntry.Map) -> Unit,
    val onCloseSelected: () -> Unit,
    val onWithElevation: (Boolean) -> Unit,
    /** True to download a region again though OpenVitals has it. */
    val onDownload: (again: Boolean) -> Unit,
    val onCancelDownload: () -> Unit,
    val onSend: (MapSet) -> Unit,
    val onDelete: (String) -> Unit,
    val onSelectTarget: (OpenVitalsBuild) -> Unit,
    val onDismissMessage: () -> Unit,
)

@Composable
fun MapsScreen(state: MapsUiState, actions: MapsActions) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item { Header(state, actions) }
        state.message?.let { message -> item { MessageCard(message, actions.onDismissMessage) } }
        state.shownDownload?.let { download -> item { DownloadCard(download, actions) } }
        items(state.ready, key = { "ready-${it.stem}" }) { set ->
            ReadyCard(set, canSend = state.targets.isNotEmpty(), sent = set.stem in state.sent, actions = actions)
        }
        items(state.stopped, key = { "stopped-$it" }) { stem -> StoppedCard(stem, actions) }
        state.selected?.let { selected ->
            item {
                SelectedCard(
                    selected = selected,
                    status = state.selectedStatus,
                    taken = state.taken,
                    sending = selected.entry.stem in state.sent,
                    downloading = state.download?.running == true,
                    actions = actions,
                )
            }
        }
        item { FolderHeader(state, actions) }
        if (state.loading) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        state.error?.let { error ->
            item {
                Column {
                    Text(error.text(), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { actions.onOpen(state.folder) }) { Text(stringResource(R.string.action_try_again)) }
                }
            }
        }
        items(state.entries, key = { it.path }) { entry ->
            EntryRow(entry, inOpenVitals = entry is MirrorEntry.Map && entry.stem in state.taken.maps, actions = actions)
        }
        item { Attribution() }
    }
}

@Composable
private fun Header(state: MapsUiState, actions: MapsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.maps_intro))
        when {
            state.targets.isEmpty() -> Text(
                stringResource(R.string.maps_no_target),
                color = MaterialTheme.colorScheme.error,
            )
            state.targets.size > 1 -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.targets.forEach { build ->
                    FilterChip(
                        selected = build == state.target,
                        onClick = { actions.onSelectTarget(build) },
                        label = { Text(build.name.lowercase()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageCard(@StringRes message: Int, onDismiss: () -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(message))
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) }
        }
    }
}

@Composable
private fun DownloadCard(download: DownloadState, actions: MapsActions) {
    val context = LocalContext.current
    val name = MapsforgeMirror.displayName(download.progress.stem)
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                download.running -> {
                    Text(stringResource(R.string.maps_downloading, name), style = MaterialTheme.typography.titleMedium)
                    Text(download.progress.describe(context))
                    val percent = download.progress.percent
                    if (percent != null) {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(stringResource(R.string.maps_download_goes_on), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = actions.onCancelDownload) { Text(stringResource(R.string.action_cancel)) }
                }
                download.error != null -> {
                    Text(stringResource(R.string.maps_not_downloaded, name), style = MaterialTheme.typography.titleMedium)
                    Text(download.error.text(), color = MaterialTheme.colorScheme.error)
                }
                else -> {
                    Text(stringResource(R.string.maps_downloaded, name), style = MaterialTheme.typography.titleMedium)
                    if (download.missingTiles > 0) {
                        Text(pluralStringResource(R.plurals.maps_sea_cells, download.missingTiles, download.missingTiles))
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadyCard(set: MapSet, canSend: Boolean, sent: Boolean, actions: MapsActions) {
    val context = LocalContext.current
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(set.name, style = MaterialTheme.typography.titleMedium)
            set.map?.let { Text(stringResource(R.string.maps_map_size, Formatter.formatShortFileSize(context, it.length()))) }
            if (set.tiles.isNotEmpty()) {
                val bytes = Formatter.formatShortFileSize(context, set.tiles.sumOf { it.length() })
                Text(stringResource(R.string.maps_tiles_size, set.tiles.size, bytes))
            }
            if (sent) {
                Text(stringResource(R.string.maps_sent))
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.onSend(set) }, enabled = canSend) { Text(stringResource(R.string.maps_send)) }
                    OutlinedButton(onClick = { actions.onDelete(set.stem) }) { Text(stringResource(R.string.action_delete)) }
                }
            }
        }
    }
}

@Composable
private fun StoppedCard(stem: String, actions: MapsActions) {
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(MapsforgeMirror.displayName(stem), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.maps_stopped))
            OutlinedButton(onClick = { actions.onDelete(stem) }) { Text(stringResource(R.string.action_delete)) }
        }
    }
}

@Composable
private fun SelectedCard(
    selected: SelectedMap,
    status: RegionStatus?,
    taken: TakenMaps,
    sending: Boolean,
    downloading: Boolean,
    actions: MapsActions,
) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    // Downloading again is for a map OpenVitals has and the mirror has no newer one of.
    val again = status is RegionStatus.InOpenVitals && status.newerMillis == null
    val offered = when (status) {
        null -> null
        RegionStatus.New -> R.string.maps_download
        is RegionStatus.Here -> R.string.maps_update.takeIf { status.newerMillis != null && !sending }
        is RegionStatus.InOpenVitals -> if (again) R.string.maps_download_again else R.string.maps_update
    }
    BridgeCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(selected.entry.name, style = MaterialTheme.typography.titleMedium)
            when {
                selected.loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                selected.error != null -> Text(selected.error.text(), color = MaterialTheme.colorScheme.error)
                else -> {
                    val bytes = selected.info?.sizeBytes ?: selected.entry.approximateBytes
                    val weight = bytes?.let(::size) ?: stringResource(R.string.maps_size_unknown)
                    val made = selected.info?.createdMillis?.let(::day)
                    Text(
                        if (made == null) {
                            stringResource(R.string.maps_map_size, weight)
                        } else {
                            stringResource(R.string.maps_map_size_made, weight, made)
                        },
                    )
                    status?.let { StatusText(it, sending) }
                    if (offered != null) {
                        ElevationChoice(selected, selected.tilesToFetch(taken, again), ::size, actions)
                        selected.downloadBytes(taken, again)?.takeIf(MapsforgeMirror::isLongDownload)?.let { bytes ->
                            LongDownloadNote(MapsforgeMirror.downloadMinutes(bytes), selected, ::size, actions)
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                val enabled = !selected.loading && selected.error == null && !downloading
                when {
                    offered == null -> Unit
                    again -> OutlinedButton(onClick = { actions.onDownload(true) }, enabled = enabled) { Text(stringResource(offered)) }
                    else -> Button(onClick = { actions.onDownload(false) }, enabled = enabled) { Text(stringResource(offered)) }
                }
                TextButton(onClick = actions.onCloseSelected) { Text(stringResource(R.string.action_close)) }
            }
            if (downloading && offered != null) Text(stringResource(R.string.maps_other_download))
        }
    }
}

@Composable
private fun MapsError.text(): String = describe(LocalContext.current)

/** What OpenBridge knows of the region beyond the mirror: a copy waiting here, or one OpenVitals has. */
@Composable
private fun StatusText(status: RegionStatus, sending: Boolean) {
    val text = when (status) {
        RegionStatus.New -> return
        is RegionStatus.Here -> when {
            sending -> stringResource(R.string.maps_status_sending)
            status.newerMillis != null -> stringResource(R.string.maps_status_here_older, status.createdMillis?.let(::day).orEmpty())
            else -> stringResource(R.string.maps_status_here)
        }
        is RegionStatus.InOpenVitals -> if (status.newerMillis != null) {
            stringResource(R.string.maps_status_taken_older, day(status.createdMillis))
        } else {
            stringResource(R.string.maps_status_taken)
        }
    }
    Text(text, color = MaterialTheme.colorScheme.primary)
}

/** A large map is still offered whole; this says it takes a while, and where its smaller parts are. */
@Composable
private fun LongDownloadNote(minutes: Int, selected: SelectedMap, size: (Long) -> String, actions: MapsActions) {
    Text(pluralStringResource(R.plurals.maps_long_download, minutes, minutes))
    selected.regions?.let { regions ->
        Text(
            pluralStringResource(
                R.plurals.maps_smaller_regions,
                regions.count,
                regions.count,
                selected.entry.name,
                size(regions.smallestBytes),
                size(regions.largestBytes),
            ),
        )
        TextButton(onClick = { actions.onOpen(regions.folder.path) }) { Text(stringResource(R.string.maps_show_regions)) }
    }
}

private fun day(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

@Composable
private fun ElevationChoice(selected: SelectedMap, fetch: List<String>, size: (Long) -> String, actions: MapsActions) {
    val tiles = selected.tiles
    val had = tiles.size - fetch.size
    when {
        selected.info?.box == null -> Text(stringResource(R.string.maps_no_area))
        selected.tooManyTiles -> Text(
            pluralStringResource(R.plurals.maps_too_many_tiles, tiles.size, tiles.size, ElevationTiles.MaxTiles),
        )
        fetch.isEmpty() -> Text(pluralStringResource(R.plurals.maps_tiles_taken, tiles.size, tiles.size))
        else -> Row(
            modifier = Modifier
                .toggleable(
                    value = selected.withElevation,
                    role = Role.Switch,
                    onValueChange = actions.onWithElevation,
                )
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.maps_tiles))
                val bytes = size(fetch.size * ElevationTiles.ApproximateTileBytes)
                Text(
                    if (had > 0) {
                        stringResource(R.string.maps_tiles_choice_some_taken, fetch.size, bytes, had)
                    } else {
                        stringResource(R.string.maps_tiles_choice, fetch.size, bytes)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = selected.withElevation, onCheckedChange = null)
        }
    }
}

@Composable
private fun FolderHeader(state: MapsUiState, actions: MapsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.maps_regions), style = MaterialTheme.typography.titleMedium)
        if (state.folder.isNotEmpty()) {
            Text(state.folder.trimEnd('/').split('/').joinToString(" / ") { MapsforgeMirror.displayName(it) })
            TextButton(onClick = actions.onUp) { Text(stringResource(R.string.maps_up)) }
        }
    }
}

@Composable
private fun EntryRow(entry: MirrorEntry, inOpenVitals: Boolean, actions: MapsActions) {
    val context = LocalContext.current
    val onClick = when (entry) {
        is MirrorEntry.Folder -> { -> actions.onOpen(entry.path) }
        is MirrorEntry.Map -> { -> actions.onSelect(entry) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(entry.name, modifier = Modifier.weight(1f))
        when (entry) {
            is MirrorEntry.Folder -> {
                Text(stringResource(R.string.maps_regions), style = MaterialTheme.typography.bodySmall)
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is MirrorEntry.Map -> Text(
                listOfNotNull(
                    stringResource(R.string.maps_in_openvitals).takeIf { inOpenVitals },
                    entry.approximateBytes?.let { Formatter.formatShortFileSize(context, it) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Attribution() {
    Text(
        stringResource(R.string.maps_attribution),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
