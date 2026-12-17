package tech.mmarca.openvitals.bridge.maps

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild

/** What the screen can ask its host to do. */
class MapsActions(
    val onBack: () -> Unit,
    val onOpen: (String) -> Unit,
    val onUp: () -> Unit,
    val onSelect: (MirrorEntry.Map) -> Unit,
    val onCloseSelected: () -> Unit,
    val onWithElevation: (Boolean) -> Unit,
    val onDownload: () -> Unit,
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
        state.selected?.let { selected -> item { SelectedCard(selected, state.download?.running == true, actions) } }
        item { FolderHeader(state, actions) }
        if (state.loading) item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
        state.error?.let { error ->
            item {
                Column {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { actions.onOpen(state.folder) }) { Text("Try again") }
                }
            }
        }
        items(state.entries, key = { it.path }) { entry -> EntryRow(entry, actions) }
        item { Attribution() }
    }
}

@Composable
private fun Header(state: MapsUiState, actions: MapsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = actions.onBack) { Text("Back") }
        Text("Maps for OpenVitals", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Download the map of a region, with the elevation tiles it covers, and hand it to OpenVitals. " +
                "OpenVitals has no internet access, so it cannot download them itself.",
        )
        when {
            state.targets.isEmpty() -> Text(
                "No OpenVitals on this phone takes maps yet. You can still download; install or update OpenVitals to hand them over.",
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
private fun MessageCard(message: String, onDismiss: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(message)
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

@Composable
private fun DownloadCard(download: DownloadState, actions: MapsActions) {
    val context = LocalContext.current
    val name = MapsforgeMirror.displayName(download.progress.stem)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                download.running -> {
                    Text("Downloading $name", style = MaterialTheme.typography.titleMedium)
                    Text(download.progress.describe { Formatter.formatShortFileSize(context, it) })
                    val percent = download.progress.percent
                    if (percent != null) {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    OutlinedButton(onClick = actions.onCancelDownload) { Text("Cancel") }
                }
                download.error != null -> {
                    Text("$name did not download", style = MaterialTheme.typography.titleMedium)
                    Text(download.error, color = MaterialTheme.colorScheme.error)
                }
                else -> {
                    Text("$name is downloaded", style = MaterialTheme.typography.titleMedium)
                    if (download.missingTiles > 0) {
                        Text("${download.missingTiles} of its cells are open sea, which has no elevation tile.")
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadyCard(set: MapSet, canSend: Boolean, sent: Boolean, actions: MapsActions) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(set.name, style = MaterialTheme.typography.titleMedium)
            set.map?.let { Text("Map: ${Formatter.formatShortFileSize(context, it.length())}") }
            if (set.tiles.isNotEmpty()) {
                val bytes = set.tiles.sumOf { it.length() }
                Text("Elevation tiles: ${set.tiles.size}, ${Formatter.formatShortFileSize(context, bytes)}")
            }
            if (sent) {
                Text("Sent to OpenVitals. It imports the files in the background and removes each from here once it has it.")
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { actions.onSend(set) }, enabled = canSend) { Text("Send to OpenVitals") }
                    OutlinedButton(onClick = { actions.onDelete(set.stem) }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun StoppedCard(stem: String, actions: MapsActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(MapsforgeMirror.displayName(stem), style = MaterialTheme.typography.titleMedium)
            Text("The download stopped part way. Download the region again to finish it.")
            OutlinedButton(onClick = { actions.onDelete(stem) }) { Text("Delete") }
        }
    }
}

@Composable
private fun SelectedCard(selected: SelectedMap, downloading: Boolean, actions: MapsActions) {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(selected.entry.name, style = MaterialTheme.typography.titleMedium)
            when {
                selected.loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                selected.error != null -> Text(selected.error, color = MaterialTheme.colorScheme.error)
                else -> {
                    val bytes = selected.info?.sizeBytes ?: selected.entry.approximateBytes
                    Text("Map: ${bytes?.let(::size) ?: "size unknown"}")
                    ElevationChoice(selected, ::size, actions)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = actions.onDownload, enabled = !selected.loading && selected.error == null && !downloading) {
                    Text("Download")
                }
                TextButton(onClick = actions.onCloseSelected) { Text("Close") }
            }
            if (downloading) Text("Another download is running. Wait for it, or cancel it.")
        }
    }
}

@Composable
private fun ElevationChoice(selected: SelectedMap, size: (Long) -> String, actions: MapsActions) {
    val tiles = selected.tiles
    when {
        selected.info?.box == null -> Text("This file does not say which area it covers, so no elevation tiles go with it.")
        selected.tooManyTiles -> Text(
            "The region covers ${tiles.size} elevation tiles, more than ${ElevationTiles.MaxTiles}. " +
                "Pick a smaller region for its elevation tiles.",
        )
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Elevation tiles")
                Text(
                    "${tiles.size}, about ${size(tiles.size * ElevationTiles.ApproximateTileBytes)}. " +
                        "OpenVitals corrects a recorded route's altitude with them.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = selected.withElevation, onCheckedChange = actions.onWithElevation)
        }
    }
}

@Composable
private fun FolderHeader(state: MapsUiState, actions: MapsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Regions", style = MaterialTheme.typography.titleMedium)
        if (state.folder.isNotEmpty()) {
            Text(state.folder.trimEnd('/').split('/').joinToString(" / ") { MapsforgeMirror.displayName(it) })
            TextButton(onClick = actions.onUp) { Text("Up") }
        }
    }
}

@Composable
private fun EntryRow(entry: MirrorEntry, actions: MapsActions) {
    val context = LocalContext.current
    val onClick = when (entry) {
        is MirrorEntry.Folder -> { -> actions.onOpen(entry.path) }
        is MirrorEntry.Map -> { -> actions.onSelect(entry) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(entry.name, modifier = Modifier.weight(1f))
        when (entry) {
            is MirrorEntry.Folder -> Text("Regions ›", style = MaterialTheme.typography.bodySmall)
            is MirrorEntry.Map -> Text(
                entry.approximateBytes?.let { Formatter.formatShortFileSize(context, it) } ?: "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Attribution() {
    Text(
        "Maps: Mapsforge, from the mirror of Hochschule Esslingen. Map data © OpenStreetMap contributors (ODbL). " +
            "Elevation tiles: viewfinderpanoramas.org, mostly from SRTM. The mirror sees which files this phone downloads.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
