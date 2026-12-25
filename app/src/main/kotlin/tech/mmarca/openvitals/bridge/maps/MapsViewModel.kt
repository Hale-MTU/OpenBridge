package tech.mmarca.openvitals.bridge.maps

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.mmarca.openvitals.bridge.BridgeApp
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild

/** A map picked in the listing, with what its first bytes told: its exact size and its area. */
data class SelectedMap(
    val entry: MirrorEntry.Map,
    val info: MapInfo? = null,
    val loading: Boolean = true,
    val error: MapsError? = null,
    val withElevation: Boolean = true,
    /** The regions of a large map, offered instead of the whole of it. */
    val regions: Regions? = null,
) {
    val tiles: List<String> get() = info?.box?.let(ElevationTiles::tilesFor).orEmpty()
    val tooManyTiles: Boolean get() = tiles.size > ElevationTiles.MaxTiles

    /** The tiles a download fetches: those OpenVitals lacks, or all of them for a download [again]. */
    fun tilesToFetch(taken: TakenMaps, again: Boolean): List<String> =
        if (again) tiles else tiles.filterNot { it in taken.tiles }

    /** About what the download weighs: the map, and the tiles it fetches with the switch as it is. */
    fun downloadBytes(taken: TakenMaps, again: Boolean): Long? {
        val map = info?.sizeBytes ?: entry.approximateBytes ?: return null
        val tiles = if (withElevation && !tooManyTiles) tilesToFetch(taken, again).size else 0
        return map + tiles * ElevationTiles.ApproximateTileBytes
    }
}

/** The running or last download, from WorkManager. */
data class DownloadState(
    val progress: MapDownloadProgress,
    val running: Boolean,
    val error: MapsError? = null,
    val missingTiles: Int = 0,
) {
    companion object {
        /** Null for a download the user cancelled. */
        fun of(info: WorkInfo): DownloadState? {
            val stem = info.tags.firstOrNull { it.startsWith(MapDownloadWorker.StemTag) }
                ?.removePrefix(MapDownloadWorker.StemTag)
                .orEmpty()
            return when (info.state) {
                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING ->
                    DownloadState(MapDownloadProgress.from(info.progress, stem), running = true)
                WorkInfo.State.SUCCEEDED -> DownloadState(
                    MapDownloadProgress(stem = stem),
                    running = false,
                    missingTiles = info.outputData.getInt(MapDownloadWorker.KeyMissingTiles, 0),
                )
                WorkInfo.State.FAILED ->
                    DownloadState(MapDownloadProgress(stem = stem), running = false, error = MapsError.from(info.outputData))
                WorkInfo.State.CANCELLED -> null
            }
        }
    }
}

data class MapsUiState(
    val folder: String = "",
    val entries: List<MirrorEntry> = emptyList(),
    val loading: Boolean = false,
    val error: MapsError? = null,
    val selected: SelectedMap? = null,
    val download: DownloadState? = null,
    val ready: List<MapSet> = emptyList(),
    val stopped: List<String> = emptyList(),
    val targets: List<OpenVitalsBuild> = emptyList(),
    val target: OpenVitalsBuild? = null,
    @param:StringRes val message: Int? = null,
    /** Regions OpenVitals said yes to and has not taken yet: it imports them in the background. */
    val sent: Set<String> = emptySet(),
    /** What [target] has taken from here before. */
    val taken: TakenMaps = TakenMaps(),
) {
    /** Where the selected region's newest copy is, once its first bytes have come. */
    val selectedStatus: RegionStatus?
        get() = selected?.info?.let { info ->
            RegionStatus.of(selected.entry.stem, info.createdMillis, ready.firstOrNull { it.stem == selected.entry.stem }, taken)
        }

    /** The regions with something on this phone or on its way to it, one card each. */
    val cards: List<RegionCard> get() = RegionCard.of(download, ready, stopped, sent)
}

class MapsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BridgeApp
    private val _state = MutableStateFlow(MapsUiState())
    val state: StateFlow<MapsUiState> = _state.asStateFlow()

    /** The OpenVitals that opened this screen, when it did: maps go back to that build. */
    private var caller: String? = null

    /** What the last hand-off sent, so a "no" from OpenVitals can take the grants back. */
    private var handedOver: HandedOver? = null

    /** The folders seen since the screen opened: going back up one shows it at once, not after another download. */
    private val listings = mutableMapOf<String, List<MirrorEntry>>()

    private class HandedOver(val target: OpenVitalsBuild, val uris: List<Uri>, val set: MapSet)

    private var lastWorkState: WorkInfo.State? = null

    init {
        open("")
        viewModelScope.launch {
            WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(MapDownloadWorker.UniqueWorkName).collect { infos ->
                onWork(infos.firstOrNull())
            }
        }
    }

    fun setCaller(packageName: String?) {
        caller = packageName
        refresh()
    }

    /** On every resume: OpenVitals may have taken files, or been installed or updated. */
    fun refresh() {
        viewModelScope.launch {
            val downloading = _state.value.download?.takeIf { it.running }?.progress?.stem
            val targets = MapHandoff.targets(app)
            val target = _state.value.target?.takeIf { it in targets }
                ?: targets.firstOrNull { it.packageName == caller }
                ?: targets.firstOrNull()
            val (ready, stopped, taken) = withContext(Dispatchers.IO) {
                settle()
                Triple(app.maps.ready(downloading), app.maps.stopped(downloading), target?.let { app.mapRecords.taken(it.packageName) })
            }
            _state.update { state ->
                state.copy(
                    ready = ready,
                    stopped = stopped,
                    targets = targets,
                    target = target,
                    taken = taken ?: TakenMaps(),
                    sent = state.sent.filterTo(mutableSetOf()) { stem -> ready.any { it.stem == stem } },
                )
            }
        }
    }

    /** Records the files OpenVitals has taken since the last look, and takes back the grants on them. */
    private fun settle() {
        app.mapRecords.settle { handover -> app.maps.present(handover.stem, handover.tiles) }.forEach(::revoke)
    }

    private fun revoke(handover: Handover) {
        val files = app.maps.files(handover.stem, handover.withMap, handover.tiles)
        MapHandoff.revoke(app, handover.target, MapHandoff.uris(app, files))
    }

    fun open(folder: String) {
        val kept = listings[folder]
        _state.update { it.copy(folder = folder, entries = kept.orEmpty(), loading = kept == null, error = null, selected = null) }
        if (kept != null) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { app.mirror.listing(folder) } }
            result.onSuccess { listings[folder] = it }
            _state.update { state ->
                if (state.folder != folder) return@update state
                result.fold(
                    onSuccess = { entries -> state.copy(entries = entries, loading = false) },
                    onFailure = { error -> state.copy(loading = false, error = MapsError.of(MapsError.Kind.LIST, error)) },
                )
            }
        }
    }

    fun up() {
        val folder = _state.value.folder.trimEnd('/')
        open(if (folder.contains('/')) folder.substringBeforeLast('/') + "/" else "")
    }

    fun select(map: MirrorEntry.Map) {
        val folder = MapsforgeMirror.regionsFolder(_state.value.entries, map)
        _state.update { it.copy(selected = SelectedMap(map)) }
        if (folder != null && map.approximateBytes?.let(MapsforgeMirror::isLongDownload) == true) {
            viewModelScope.launch {
                val regions = withContext(Dispatchers.IO) { runCatching { app.mirror.listing(folder.path) }.getOrNull() }
                    ?.let { MapsforgeMirror.regions(folder, it) }
                _state.update { state ->
                    val selected = state.selected?.takeIf { it.entry == map } ?: return@update state
                    state.copy(selected = selected.copy(regions = regions))
                }
            }
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { app.mirror.mapInfo(map.path) } }
            _state.update { state ->
                val selected = state.selected?.takeIf { it.entry == map } ?: return@update state
                state.copy(
                    selected = result.fold(
                        onSuccess = { info -> selected.copy(info = info, loading = false) },
                        onFailure = { error -> selected.copy(loading = false, error = MapsError.of(MapsError.Kind.DETAILS, error)) },
                    ),
                )
            }
        }
    }

    fun closeSelected() = _state.update { it.copy(selected = null) }

    fun setWithElevation(enabled: Boolean) =
        _state.update { state -> state.copy(selected = state.selected?.copy(withElevation = enabled)) }

    /** Downloads the selected region, or downloads it [again] though OpenVitals has it. */
    fun download(again: Boolean = false) {
        val state = _state.value
        val selected = state.selected ?: return
        val stem = selected.entry.stem
        val tiles = if (selected.withElevation && !selected.tooManyTiles) selected.tilesToFetch(state.taken, again) else emptyList()
        val replacing = (state.selectedStatus as? RegionStatus.Here)?.newerMillis != null
        _state.update { it.copy(selected = null, message = null) }
        viewModelScope.launch {
            if (replacing) {
                // The worker keeps a map that is already whole: the older one waiting here goes first.
                withContext(Dispatchers.IO) {
                    app.mapRecords.drop(stem).forEach(::revoke)
                    app.maps.mapFile(stem).delete()
                }
            }
            MapDownloadWorker.enqueue(app, selected.entry, selected.info?.sizeBytes, tiles)
        }
    }

    fun cancelDownload() {
        WorkManager.getInstance(app).cancelUniqueWork(MapDownloadWorker.UniqueWorkName)
    }

    fun delete(stem: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // What OpenVitals took counts before the rest goes.
                settle()
                app.mapRecords.drop(stem).forEach(::revoke)
                app.maps.delete(stem)
            }
            refresh()
        }
    }

    fun selectTarget(build: OpenVitalsBuild) {
        _state.update { it.copy(target = build) }
        refresh()
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    /** The intent that opens OpenVitals' import screen with [set], or null with a message why not. */
    fun handoff(set: MapSet): Intent? {
        val target = _state.value.target
        if (target == null) {
            _state.update { it.copy(message = R.string.maps_no_target_to_send) }
            return null
        }
        val uris = MapHandoff.uris(app, set)
        handedOver = HandedOver(target, uris, set)
        return MapHandoff.intent(app, target, uris)
    }

    fun onHandoffResult(accepted: Boolean) {
        val handed = handedOver ?: return
        handedOver = null
        if (!accepted) {
            MapHandoff.revoke(app, handed.target, handed.uris)
            refresh()
            return
        }
        val set = handed.set
        _state.update { it.copy(sent = it.sent + set.stem) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                app.mapRecords.handOver(
                    Handover(set.stem, handed.target.packageName, set.createdMillis, withMap = set.map != null, tiles = set.tileNames),
                )
            }
            watchSent()
        }
    }

    /** OpenVitals deletes each file here once it has its copy: look again until the region is gone. */
    private fun watchSent() {
        watching?.cancel()
        watching = viewModelScope.launch {
            repeat(SentWatchRounds) {
                delay(SentWatchMillis)
                refresh()
                if (_state.value.sent.isEmpty()) return@launch
            }
        }
    }

    private var watching: Job? = null

    fun onHandoffFailed() {
        handedOver?.let { MapHandoff.revoke(app, it.target, it.uris) }
        handedOver = null
        _state.update { it.copy(message = R.string.maps_target_too_old) }
    }

    private fun onWork(info: WorkInfo?) {
        val download = info?.let(DownloadState::of)
        _state.update { it.copy(download = download) }
        // Progress comes many times a second: read the disk again only when the state changes.
        if (info != null && info.state != lastWorkState) {
            lastWorkState = info.state
            refresh()
        }
    }

    private companion object {
        const val SentWatchMillis = 2_000L
        const val SentWatchRounds = 150
    }
}
