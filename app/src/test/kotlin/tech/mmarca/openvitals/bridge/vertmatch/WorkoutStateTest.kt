package tech.mmarca.openvitals.bridge.vertmatch

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class WorkoutStateTest {
    private val connected = VertMatchUiState(VertMatchStatus.Connected, sent = setOf("openvitals-a"), known = setOf("openvitals-b"))

    @Test
    fun `a workout is sent once, and one deleted on VertMatch is not offered again`() {
        assertThat(WorkoutState.of("a", connected)).isEqualTo(WorkoutState.Sent)
        assertThat(WorkoutState.of("b", connected)).isEqualTo(WorkoutState.DeletedThere)
        assertThat(WorkoutState.of("c", connected)).isEqualTo(WorkoutState.CanSend)
    }

    @Test
    fun `nothing can be sent without a connection`() {
        listOf(VertMatchStatus.Disconnected, VertMatchStatus.AppStopped, VertMatchStatus.NotConfigured).forEach { status ->
            assertThat(WorkoutState.of("a", connected.copy(status = status))).isEqualTo(WorkoutState.NotConnected)
            assertThat(WorkoutState.of("c", connected.copy(status = status))).isEqualTo(WorkoutState.NotConnected)
        }
    }

    @Test
    fun `an id VertMatch would refuse is said to be so`() {
        assertThat(WorkoutState.of("has space", connected)).isEqualTo(WorkoutState.CannotSend)
    }
}
