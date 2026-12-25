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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.ui.BridgeCard
import tech.mmarca.openvitals.bridge.ui.SectionHeader
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/** What the screen can ask its host to do. */
class MapsActions(
    val onOpen: (String) -> Unit,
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

/**
 * The mirror's folders and maps. On top of each folder, a card for every region on its way to
 * OpenVitals; a tapped region opens in a sheet over the list, so it shows wherever the list is.
 */
@Composable
fun MapsScreen(state: MapsUiState, actions: MapsActions) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val folders = rememberSaveableStateHolder()
    folders.SaveableStateProvider(state.folder) {
        FolderList(state, actions, onDelete = { deleting = it })
    }
    deleting?.let { stem ->
        DeleteDialog(
            name = MapsforgeMirror.displayName(stem),
            onDelete = {
                deleting = null
                actions.onDelete(stem)
            },
            onDismiss = { deleting = null },
        )
    }
}

/** One folder, with its own place in the list and its own filter, both kept for when the user comes back up to it. */
@Composable
private fun FolderList(state: MapsUiState, actions: MapsActions, onDelete: (String) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val cards = state.cards
    val shown = state.entries.matching(query)
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        if (state.folder.isEmpty()) item { Text(stringResource(R.string.maps_intro)) }
        if (state.targets.size != 1) item { Targets(state, actions) }
        state.message?.let { message -> item { MessageCard(message, actions.onDismissMessage) } }
        items(cards, key = { "card-${it.stem}" }) { card ->
            RegionCard(card, canSend = state.targets.isNotEmpty(), actions = actions, onDelete = onDelete)
        }
        if (cards.isNotEmpty()) item { SectionHeader(stringResource(R.string.maps_regions)) }
        if (state.loading) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        state.error?.let { error ->
            item {
                Column {
                    Text(error.text(), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { actions.onOpen(state.folder) }) { Text(stringResource(R.string.action_try_again)) }
                }
            }
        }
        if (state.entries.size > FilterFrom) item { FilterField(query, onChange = { query = it }) }
        if (shown.isEmpty() && query.isNotBlank()) item { Text(stringResource(R.string.maps_no_match)) }
        items(shown, key = { it.path }) { entry ->
            EntryRow(entry, inOpenVitals = entry is MirrorEntry.Map && entry.stem in state.taken.maps, actions = actions)
        }
        item { Attribution() }
    }
    state.selected?.let { selected ->
        SelectedSheet(state, selected, actions) { again ->
            actions.onDownload(again)
            // The download's card is on top of the list.
            scope.launch { list.animateScrollToItem(0) }
        }
    }
}

/** Which OpenVitals the maps go to, where that is not plain: none takes them, or several do. */
@Composable
private fun Targets(state: MapsUiState, actions: MapsActions) {
    if (state.targets.isEmpty()) {
        Text(
            stringResource(R.string.maps_no_target),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        state.targets.forEach { build ->
            FilterChip(
                selected = build == state.target,
                onClick = { actions.onSelectTarget(build) },
                label = { Text(build.name.lowercase()) },
            )
        }
    }
}

@Composable
private fun MessageCard(@StringRes message: Int, onDismiss: () -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg)) {
            Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) }
        }
    }
}

@Composable
private fun FilterField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        label = { Text(stringResource(R.string.maps_filter)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.action_clear))
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** One region, from its download to OpenVitals. */
@Composable
private fun RegionCard(card: RegionCard, canSend: Boolean, actions: MapsActions, onDelete: (String) -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(MapsforgeMirror.displayName(card.stem), style = MaterialTheme.typography.titleMedium)
            when (card) {
                is RegionCard.Downloading -> Downloading(card.progress, actions.onCancelDownload)
                is RegionCard.Failed -> {
                    Text(
                        card.error.text(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (card.partial) Stopped(onDelete = { onDelete(card.stem) })
                }
                is RegionCard.Ready -> Ready(card, canSend, actions, onDelete)
                is RegionCard.Stopped -> Stopped(onDelete = { onDelete(card.stem) })
            }
        }
    }
}

@Composable
private fun Stopped(onDelete: () -> Unit) {
    CardText(stringResource(R.string.maps_stopped))
    OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
}

@Composable
private fun CardText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Downloading(progress: MapDownloadProgress, onCancel: () -> Unit) {
    CardText(progress.describe(LocalContext.current))
    val percent = progress.percent
    if (percent != null) {
        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    CardText(stringResource(R.string.maps_download_goes_on))
    OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
}

@Composable
private fun Ready(card: RegionCard.Ready, canSend: Boolean, actions: MapsActions, onDelete: (String) -> Unit) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val set = card.set
    set.map?.let { CardText(stringResource(R.string.maps_map_size, size(it.length()))) }
    if (set.tiles.isNotEmpty()) {
        CardText(stringResource(R.string.maps_tiles_size, set.tiles.size, size(set.tiles.sumOf { it.length() })))
    }
    if (card.missingTiles > 0) CardText(pluralStringResource(R.plurals.maps_sea_cells, card.missingTiles, card.missingTiles))
    if (card.sent) {
        Text(stringResource(R.string.maps_sent), style = MaterialTheme.typography.bodyMedium)
        return
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Button(onClick = { actions.onSend(set) }, enabled = canSend) { Text(stringResource(R.string.maps_send)) }
        OutlinedButton(onClick = { onDelete(set.stem) }) { Text(stringResource(R.string.action_delete)) }
    }
}

@Composable
private fun DeleteDialog(name: String, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.maps_delete_title, name)) },
        text = { Text(stringResource(R.string.maps_delete_body)) },
        confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A tapped region: what it weighs, what OpenVitals has of it, and its download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectedSheet(state: MapsUiState, selected: SelectedMap, actions: MapsActions, onDownload: (again: Boolean) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = actions.onCloseSelected,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The colour of a card: Material's own for a sheet is darker than the page in dark mode.
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.lg),
        ) {
            Selected(
                selected = selected,
                status = state.selectedStatus,
                taken = state.taken,
                sending = selected.entry.stem in state.sent,
                downloading = state.download?.running == true,
                actions = actions,
                onDownload = onDownload,
            )
        }
    }
}

@Composable
private fun Selected(
    selected: SelectedMap,
    status: RegionStatus?,
    taken: TakenMaps,
    sending: Boolean,
    downloading: Boolean,
    actions: MapsActions,
    onDownload: (again: Boolean) -> Unit,
) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    // Downloading again is for a map OpenVitals has and the mirror has no newer one of.
    val again = status is RegionStatus.InOpenVitals && status.newerMillis == null
    val offered = when (status) {
        null -> R.string.maps_download.takeIf { selected.loading }
        RegionStatus.New -> R.string.maps_download
        is RegionStatus.Here -> R.string.maps_update.takeIf { status.newerMillis != null && !sending }
        is RegionStatus.InOpenVitals -> if (again) R.string.maps_download_again else R.string.maps_update
    }
    Text(
        selected.entry.name,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() },
    )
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
                selected.downloadBytes(taken, again)?.takeIf(MapsforgeMirror::isLongDownload)?.let { heavy ->
                    LongDownloadNote(MapsforgeMirror.downloadMinutes(heavy), selected, ::size, actions)
                }
            }
        }
    }
    if (offered == null) return
    val enabled = !selected.loading && selected.error == null && !downloading
    if (downloading) CardText(stringResource(R.string.maps_other_download))
    if (again) {
        OutlinedButton(onClick = { onDownload(true) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(offered))
        }
    } else {
        Button(onClick = { onDownload(false) }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(offered))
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
    CardText(pluralStringResource(R.plurals.maps_long_download, minutes, minutes))
    selected.regions?.let { regions ->
        CardText(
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
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = selected.withElevation, onCheckedChange = null)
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

/** A list this short is read at a glance; a longer one gets a filter. */
private const val FilterFrom = 12
