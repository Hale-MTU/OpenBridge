package tech.mmarca.openvitals.bridge.ui

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import org.junit.Test
import tech.mmarca.openvitals.bridge.maps.DownloadState
import tech.mmarca.openvitals.bridge.maps.MapDownloadProgress
import tech.mmarca.openvitals.bridge.maps.MapsError
import tech.mmarca.openvitals.bridge.openvitals.ReadResult
import tech.mmarca.openvitals.bridge.openvitals.Table
import tech.mmarca.openvitals.bridge.satellites.PredictedStatus
import tech.mmarca.openvitals.bridge.satellites.SatelliteStatus

class HomeStateTest {
    private val noon = Instant.parse("2026-12-25T12:00:00Z")

    private fun answer(status: String?) = ReadResult.Read(Table(listOf("group"), listOf(listOf("activity")), status, null))

    @Test
    fun `OpenVitals is missing where there is none to ask`() {
        assertThat(OpenVitalsState.of(null, 0, 11)).isEqualTo(OpenVitalsState.Missing)
    }

    @Test
    fun `sharing off is said before how many groups are allowed`() {
        assertThat(OpenVitalsState.of(answer("sharing_off"), 3, 11)).isEqualTo(OpenVitalsState.SharingOff)
    }

    @Test
    fun `an answer with or without a status counts the allowed groups`() {
        assertThat(OpenVitalsState.of(answer("ok"), 3, 11)).isEqualTo(OpenVitalsState.Sharing(3, 11))
        assertThat(OpenVitalsState.of(answer(null), 0, 11)).isEqualTo(OpenVitalsState.Sharing(0, 11))
    }

    @Test
    fun `a read that failed keeps its reason`() {
        assertThat(OpenVitalsState.of(ReadResult.Denied("no"), 0, 11)).isEqualTo(OpenVitalsState.NotAnswering("no"))
        assertThat(OpenVitalsState.of(ReadResult.Failed("bad"), 0, 11)).isEqualTo(OpenVitalsState.NotAnswering("bad"))
        assertThat(OpenVitalsState.of(ReadResult.Unavailable, 0, 11)).isEqualTo(OpenVitalsState.NotAnswering(null))
    }

    @Test
    fun `a running download comes before the maps that wait`() {
        val running = DownloadState(MapDownloadProgress("switzerland", bytes = 64, total = 100), running = true)
        assertThat(MapsSummary.of(running, listOf("andorra"), listOf("austria"))).isEqualTo(MapsSummary.Downloading("Switzerland", 64))
        val starting = DownloadState(MapDownloadProgress("switzerland"), running = true)
        assertThat(MapsSummary.of(starting, emptyList(), emptyList())).isEqualTo(MapsSummary.Downloading("Switzerland", null))
    }

    @Test
    fun `a failed download comes before the maps that wait, a finished one does not`() {
        val failed = DownloadState(MapDownloadProgress("switzerland"), running = false, error = MapsError(MapsError.Kind.SPACE))
        assertThat(MapsSummary.of(failed, listOf("andorra"), emptyList())).isEqualTo(MapsSummary.Failed("Switzerland"))
        val done = DownloadState(MapDownloadProgress("andorra"), running = false)
        assertThat(MapsSummary.of(done, listOf("andorra"), listOf("austria"))).isEqualTo(MapsSummary.Waiting(listOf("Andorra")))
        assertThat(MapsSummary.of(done, emptyList(), listOf("austria"))).isEqualTo(MapsSummary.Stopped("Austria"))
        assertThat(MapsSummary.of(done, emptyList(), emptyList())).isEqualTo(MapsSummary.Nothing)
    }

    @Test
    fun `satellite data says why it failed, the current orbits first`() {
        val on = SatelliteStatus(enabled = true, madeAt = noon)
        val predictedFailed = PredictedStatus(enabled = true, failure = "3 satellites off")
        assertThat(SatellitesSummary.of(on.copy(failure = "HTTP 503"), predictedFailed)).isEqualTo(SatellitesSummary.Failed("HTTP 503"))
        assertThat(SatellitesSummary.of(on, predictedFailed)).isEqualTo(SatellitesSummary.PredictedFailed("3 satellites off"))
    }

    @Test
    fun `an old failure of a switch that is off is not a problem`() {
        val on = SatelliteStatus(enabled = true, madeAt = noon)
        assertThat(SatellitesSummary.of(on, PredictedStatus(enabled = false, failure = "old"))).isEqualTo(SatellitesSummary.Made(noon))
        assertThat(SatellitesSummary.of(SatelliteStatus(failure = "old"), PredictedStatus())).isEqualTo(SatellitesSummary.Off)
        assertThat(SatellitesSummary.of(SatelliteStatus(enabled = true), PredictedStatus())).isEqualTo(SatellitesSummary.NoneMade)
    }
}
