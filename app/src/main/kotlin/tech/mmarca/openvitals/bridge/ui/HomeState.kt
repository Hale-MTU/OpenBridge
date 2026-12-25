package tech.mmarca.openvitals.bridge.ui

import java.time.Instant
import tech.mmarca.openvitals.bridge.maps.DownloadState
import tech.mmarca.openvitals.bridge.maps.MapsforgeMirror
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsApi
import tech.mmarca.openvitals.bridge.openvitals.ReadResult
import tech.mmarca.openvitals.bridge.satellites.PredictedStatus
import tech.mmarca.openvitals.bridge.satellites.SatelliteStatus

/** The first screen: one line for each thing OpenBridge does, saying how it stands now. */
data class HomeUiState(
    val openVitals: OpenVitalsState = OpenVitalsState.Checking,
    val maps: MapsSummary = MapsSummary.Nothing,
)

/** How OpenVitals stands on this phone. */
sealed interface OpenVitalsState {
    data object Checking : OpenVitalsState

    /** Not installed, or from before it could share data. */
    data object Missing : OpenVitalsState

    data object SharingOff : OpenVitalsState

    data class NotAnswering(val reason: String?) : OpenVitalsState

    data class Sharing(val allowed: Int, val groups: Int) : OpenVitalsState

    companion object {
        /** From OpenVitals' answer at `/groups`, null where no OpenVitals is there to ask. */
        fun of(answer: ReadResult?, allowed: Int, groups: Int): OpenVitalsState = when (answer) {
            null -> Missing
            is ReadResult.Read ->
                if (answer.table.status == OpenVitalsApi.STATUS_SHARING_OFF) SharingOff else Sharing(allowed, groups)
            is ReadResult.Denied -> NotAnswering(answer.message)
            is ReadResult.Failed -> NotAnswering(answer.message)
            ReadResult.Unavailable -> NotAnswering(null)
        }
    }
}

/** The maps in one line. */
sealed interface MapsSummary {
    data object Nothing : MapsSummary

    data class Downloading(val region: String, val percent: Int?) : MapsSummary

    data class Failed(val region: String) : MapsSummary

    /** Downloaded, and still here: OpenVitals has not taken them. */
    data class Waiting(val regions: List<String>) : MapsSummary

    data class Stopped(val region: String) : MapsSummary

    companion object {
        /** What runs comes first, then what went wrong, then what waits. [ready] and [stopped] are file stems. */
        fun of(download: DownloadState?, ready: List<String>, stopped: List<String>): MapsSummary {
            val region = download?.progress?.stem?.let(MapsforgeMirror::displayName).orEmpty()
            return when {
                download?.running == true -> Downloading(region, download.progress.percent)
                download?.error != null -> Failed(region)
                ready.isNotEmpty() -> Waiting(ready.map(MapsforgeMirror::displayName))
                stopped.isNotEmpty() -> Stopped(MapsforgeMirror.displayName(stopped.first()))
                else -> Nothing
            }
        }
    }
}

/** The satellite data in one line. OpenWatch sends its users to the first screen for why it failed. */
sealed interface SatellitesSummary {
    data object Off : SatellitesSummary

    /** On, and no watch has asked yet. */
    data object NoneMade : SatellitesSummary

    data class Made(val at: Instant) : SatellitesSummary

    data class Failed(val reason: String) : SatellitesSummary

    data class PredictedFailed(val reason: String) : SatellitesSummary

    companion object {
        fun of(satellites: SatelliteStatus, predicted: PredictedStatus): SatellitesSummary {
            val failure = satellites.failure
            val predictedFailure = predicted.failure.takeIf { predicted.enabled }
            val made = satellites.madeAt
            return when {
                !satellites.enabled -> Off
                failure != null -> Failed(failure)
                predictedFailure != null -> PredictedFailed(predictedFailure)
                made != null -> Made(made)
                else -> NoneMade
            }
        }
    }
}
