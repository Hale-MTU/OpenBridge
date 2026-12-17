package tech.mmarca.openvitals.bridge.maps

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.io.IOException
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
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild

/** A map picked in the listing, with what its first bytes told: its exact size and its area. */
data class SelectedMap(
    val entry: MirrorEntry.Map,
    val info: MapInfo? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val withElevation: Boolean = true,
) {
    val tiles: List<String> get() = info?.box?.let(ElevationTiles::tilesFor).orEmpty()
    val tooManyTiles: Boolean get() = tiles.size > ElevationTiles.MaxTiles
}

/** The running or last download, from WorkManager. */
data class DownloadState(
    val progress: MapDownloadProgress,
    val running: Boolean,
    val error: String? = null,
    val missingTiles: Int = 0,
)

data class MapsUiState(
    val folder: String = "",
    val entries: List<MirrorEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val selected: SelectedMap? = null,
    val download: DownloadState? = null,
    val ready: List<MapSet> = emptyList(),
    val stopped: List<String> = emptyList(),
    val targets: List<OpenVitalsBuild> = emptyList(),
    val target: OpenVitalsBuild? = null,
    val message: String? = null,
    /** Regions OpenVitals said yes to and has not taken yet: it imports them in the background. */
    val sent: Set<String> = emptySet(),
) {
    /** The last download, while it runs, failed, or waits to be handed over; not once OpenVitals has it. */
    val shownDownload: DownloadState?
        get() = download?.takeIf { it.running || it.error != null || ready.any { set -> set.stem == it.progress.stem } }
}

class MapsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BridgeApp
    private val _state = MutableStateFlow(MapsUiState())
    val state: StateFlow<MapsUiState> = _state.asStateFlow()

    /** The OpenVitals that opened this screen, when it did: maps go back to that build. */
    private var caller: String? = null

    /** What the last hand-off sent, so a "no" from OpenVitals can take the grants back. */
    private var handedOver: HandedOver? = null

    private class HandedOver(val target: OpenVitalsBuild, val uris: List<Uri>, val stem: String)

    /** The grants of the regions OpenVitals said yes to, taken back once it has deleted the files. */
    private val sentGrants = mutableMapOf<String, HandedOver>()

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
            val (ready, stopped) = withContext(Dispatchers.IO) {
                app.maps.ready(downloading) to app.maps.stopped(downloading)
            }
            val targets = MapHandoff.targets(app)
            sentGrants.keys.filter { stem -> ready.none { it.stem == stem } }.forEach { stem ->
                sentGrants.remove(stem)?.let { MapHandoff.revoke(app, it.target, it.uris) }
            }
            _state.update { state ->
                val kept = state.target?.takeIf { it in targets }
                val preferred = targets.firstOrNull { it.packageName == caller }
                state.copy(
                    ready = ready,
                    stopped = stopped,
                    targets = targets,
                    target = kept ?: preferred ?: targets.firstOrNull(),
                    sent = state.sent.filterTo(mutableSetOf()) { stem -> ready.any { it.stem == stem } },
                )
            }
        }
    }

    fun open(folder: String) {
        _state.update { it.copy(folder = folder, entries = emptyList(), loading = true, error = null, selected = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { app.mirror.listing(folder) } }
            _state.update { state ->
                if (state.folder != folder) return@update state
                result.fold(
                    onSuccess = { entries -> state.copy(entries = entries, loading = false) },
                    onFailure = { error -> state.copy(loading = false, error = describe(error, "The list of maps did not load")) },
                )
            }
        }
    }

    fun up() {
        val folder = _state.value.folder.trimEnd('/')
        open(if (folder.contains('/')) folder.substringBeforeLast('/') + "/" else "")
    }

    fun select(map: MirrorEntry.Map) {
        _state.update { it.copy(selected = SelectedMap(map)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { app.mirror.mapInfo(map.path) } }
            _state.update { state ->
                val selected = state.selected?.takeIf { it.entry == map } ?: return@update state
                state.copy(
                    selected = result.fold(
                        onSuccess = { info -> selected.copy(info = info, loading = false) },
                        onFailure = { error -> selected.copy(loading = false, error = describe(error, "The map's details did not load")) },
                    ),
                )
            }
        }
    }

    fun closeSelected() = _state.update { it.copy(selected = null) }

    fun setWithElevation(enabled: Boolean) =
        _state.update { state -> state.copy(selected = state.selected?.copy(withElevation = enabled)) }

    fun download() {
        val selected = _state.value.selected ?: return
        val tiles = if (selected.withElevation && !selected.tooManyTiles) selected.tiles else emptyList()
        MapDownloadWorker.enqueue(app, selected.entry, selected.info?.sizeBytes, tiles)
        _state.update { it.copy(selected = null, message = null) }
    }

    fun cancelDownload() {
        WorkManager.getInstance(app).cancelUniqueWork(MapDownloadWorker.UniqueWorkName)
    }

    fun delete(stem: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.maps.delete(stem) }
            refresh()
        }
    }

    fun selectTarget(build: OpenVitalsBuild) = _state.update { it.copy(target = build) }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    /** The intent that opens OpenVitals' import screen with [set], or null with a message why not. */
    fun handoff(set: MapSet): Intent? {
        val target = _state.value.target
        if (target == null) {
            _state.update { it.copy(message = "No OpenVitals on this phone takes maps yet. Install or update OpenVitals.") }
            return null
        }
        val uris = MapHandoff.uris(app, set)
        handedOver = HandedOver(target, uris, set.stem)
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
        sentGrants[handed.stem] = handed
        _state.update { it.copy(sent = it.sent + handed.stem) }
        watchSent()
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
        _state.update { it.copy(message = "This OpenVitals cannot take maps yet. Update OpenVitals.") }
    }

    private fun onWork(info: WorkInfo?) {
        if (info == null) {
            _state.update { it.copy(download = null) }
            return
        }
        val stem = info.tags.firstOrNull { it.startsWith(MapDownloadWorker.StemTag) }
            ?.removePrefix(MapDownloadWorker.StemTag)
            .orEmpty()
        val download = when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING ->
                DownloadState(MapDownloadProgress.from(info.progress, stem), running = true)
            WorkInfo.State.SUCCEEDED ->
                DownloadState(
                    MapDownloadProgress(stem = stem),
                    running = false,
                    missingTiles = info.outputData.getInt(MapDownloadWorker.KeyMissingTiles, 0),
                )
            WorkInfo.State.FAILED ->
                DownloadState(MapDownloadProgress(stem = stem), running = false, error = info.outputData.getString(MapDownloadWorker.KeyError))
            WorkInfo.State.CANCELLED -> null
        }
        _state.update { it.copy(download = download) }
        // Progress comes many times a second: read the disk again only when the state changes.
        if (info.state != lastWorkState) {
            lastWorkState = info.state
            refresh()
        }
    }

    private fun describe(error: Throwable, what: String): String =
        if (error is IOException) "$what: ${error.message ?: "no connection"}." else "$what."

    private companion object {
        const val SentWatchMillis = 2_000L
        const val SentWatchRounds = 150
    }
}
