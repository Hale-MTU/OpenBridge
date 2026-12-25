package tech.mmarca.openvitals.bridge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.mmarca.openvitals.bridge.BridgeApp
import tech.mmarca.openvitals.bridge.maps.DownloadState
import tech.mmarca.openvitals.bridge.maps.MapDownloadWorker
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsGroup
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsPaths

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BridgeApp
    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** The OpenVitals the first screen speaks of: the preferred one of those installed. */
    var build: OpenVitalsBuild? = null
        private set

    private var download: DownloadState? = null
    private var ready: List<String> = emptyList()
    private var stopped: List<String> = emptyList()

    init {
        viewModelScope.launch {
            WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(MapDownloadWorker.UniqueWorkName).collect { infos ->
                val before = download
                download = infos.firstOrNull()?.let(DownloadState::of)
                // Progress comes many times a second: look at the files again only when a download starts or ends.
                if (before?.running != download?.running) readMaps() else showMaps()
            }
        }
    }

    /** On every resume: OpenVitals, its switch, a grant or the maps here may have changed. */
    fun refresh() {
        viewModelScope.launch { readMaps() }
        viewModelScope.launch {
            val installed = app.reader.installedBuilds().firstOrNull()
            build = installed
            val answer = installed?.let { app.reader.read(it, OpenVitalsPaths.GROUPS) }
            val groups = OpenVitalsGroup.entries
            val allowed = installed?.let { groups.count { group -> app.reader.isGranted(it, group) } } ?: 0
            _state.update { it.copy(openVitals = OpenVitalsState.of(answer, allowed, groups.size)) }
        }
    }

    private suspend fun readMaps() {
        val downloading = download?.takeIf { it.running }?.progress?.stem
        withContext(Dispatchers.IO) { app.maps.ready(downloading).map { it.stem } to app.maps.stopped(downloading) }
            .let { (whole, parts) ->
                ready = whole
                stopped = parts
            }
        showMaps()
    }

    private fun showMaps() = _state.update { it.copy(maps = MapsSummary.of(download, ready, stopped)) }
}
