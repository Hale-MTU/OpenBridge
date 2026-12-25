package tech.mmarca.openvitals.bridge.shared

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tech.mmarca.openvitals.bridge.BridgeApp
import tech.mmarca.openvitals.bridge.openvitals.GroupReading
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsBuild
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsGroup
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsPaths
import tech.mmarca.openvitals.bridge.openvitals.ReadResult
import tech.mmarca.openvitals.bridge.ui.OpenVitalsState

data class SharedDataUiState(
    val builds: List<OpenVitalsBuild> = emptyList(),
    val build: OpenVitalsBuild? = null,
    val openVitals: OpenVitalsState = OpenVitalsState.Checking,
    /** The status of OpenVitals' answer and its contract's version, for the technical details. */
    val status: String? = null,
    val apiVersion: Long? = null,
    val allowed: Set<OpenVitalsGroup> = emptySet(),
    /** Android did not allow a group and may not have asked: only its settings can allow it then. */
    val refused: Boolean = false,
    /** The group whose preview is open. */
    val opened: OpenVitalsGroup? = null,
    /** What [opened] gave, null while it is read. */
    val reading: GroupReading? = null,
)

class SharedDataViewModel(application: Application) : AndroidViewModel(application) {
    private val reader = (application as BridgeApp).reader
    private val _state = MutableStateFlow(SharedDataUiState())
    val state: StateFlow<SharedDataUiState> = _state.asStateFlow()

    /** On every resume and after Android's dialog: a grant or the sharing switch may have changed. */
    fun refresh() {
        val builds = reader.installedBuilds()
        val build = _state.value.build?.takeIf { it in builds } ?: builds.firstOrNull()
        val allowed = build?.let { OpenVitalsGroup.entries.filterTo(mutableSetOf()) { group -> reader.isGranted(it, group) } }.orEmpty()
        _state.update { state ->
            state.copy(
                builds = builds,
                build = build,
                allowed = allowed,
                refused = state.refused && allowed == state.allowed,
                // A group taken back in Android's settings has nothing left to show.
                opened = state.opened?.takeIf { it in allowed },
            )
        }
        viewModelScope.launch {
            val answer = build?.let { reader.read(it, OpenVitalsPaths.GROUPS) }
            val table = (answer as? ReadResult.Read)?.table
            _state.update { state ->
                if (state.build != build) return@update state
                state.copy(
                    openVitals = OpenVitalsState.of(answer, allowed.size, OpenVitalsGroup.entries.size),
                    status = table?.status,
                    apiVersion = table?.rows?.firstOrNull()?.let { table.column(it, "api_version") as? Long },
                )
            }
        }
    }

    fun selectBuild(build: OpenVitalsBuild) {
        _state.update { it.copy(build = build, opened = null, reading = null, refused = false) }
        refresh()
    }

    fun permissionFor(group: OpenVitalsGroup): Array<String> =
        _state.value.build?.let { reader.permissions(it, listOf(group)) } ?: emptyArray()

    fun onAnswer(refused: Boolean) {
        _state.update { it.copy(refused = refused) }
        refresh()
    }

    fun open(group: OpenVitalsGroup) {
        val build = _state.value.build ?: return
        _state.update { it.copy(opened = group, reading = null) }
        viewModelScope.launch {
            val reading = reader.readGroup(build, group)
            _state.update { if (it.opened == group && it.build == build) it.copy(reading = reading) else it }
        }
    }

    fun close() = _state.update { it.copy(opened = null, reading = null) }
}
