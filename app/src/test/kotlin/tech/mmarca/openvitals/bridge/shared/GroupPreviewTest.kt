package tech.mmarca.openvitals.bridge.shared

import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import org.junit.Test
import tech.mmarca.openvitals.bridge.openvitals.Table

class GroupPreviewTest {
    private val preview = GroupPreview(Locale.ENGLISH)

    private fun daily(vararg rows: List<Any?>) = Table(listOf("date", "metric", "value", "text_value", "unit", "origin"), rows.toList(), "ok", null)

    @Test
    fun `each metric gives its latest day, whatever the order of the rows`() {
        val readings = preview.latest(
            daily(
                listOf("2026-12-25", "steps", 8412.0, null, "count", "health_connect"),
                listOf("2026-12-24", "steps", 9001.0, null, "count", "health_connect"),
                listOf("2026-12-23", "resting_heart_rate", 58L, null, "bpm", "health_connect"),
            ),
        )
        assertThat(readings).containsExactly(
            PreviewReading("Steps", "8,412", day = LocalDate.of(2026, 12, 25)),
            PreviewReading("Resting heart rate", "58 bpm", day = LocalDate.of(2026, 12, 23)),
        ).inOrder()
    }

    @Test
    fun `a sample carries its moment, and text is read as text`() {
        val table = Table(
            listOf("start_time", "end_time", "metric", "value", "text_value", "unit", "origin"),
            listOf(
                listOf(1_000L, null, "sleep_stage", null, "deep_sleep", "text", "health_connect"),
                listOf(2_000L, null, "sleep_stage", null, "rem", "text", "health_connect"),
            ),
            "ok",
            null,
        )
        assertThat(preview.latest(table)).containsExactly(PreviewReading("Sleep stage", "REM", at = Instant.ofEpochMilli(2_000)))
    }

    @Test
    fun `a row without a value is left out`() {
        assertThat(preview.latest(daily(listOf("2026-12-25", "weight", null, null, "kg", "health_connect")))).isEmpty()
    }

    @Test
    fun `units are written as people write them, and numbers as the language does`() {
        val table = daily(
            listOf("2026-12-25", "bmi", 22.456, null, "kg/m2", "health_connect"),
            listOf("2026-12-25", "skin_temperature_delta", -0.256, null, "degC", "health_connect"),
        )
        assertThat(preview.latest(table).map { it.name to it.value })
            .containsExactly("BMI" to "22.5 kg/m²", "Skin temperature delta" to "-0.26 °C").inOrder()
        assertThat(GroupPreview(Locale.GERMAN).latest(table).first().value).isEqualTo("22,5 kg/m²")
    }

    @Test
    fun `sessions come latest first, by their title or else their type`() {
        val columns = listOf("session_id", "start_time", "end_time", "type", "kind", "title", "origin")
        val table = Table(
            columns,
            listOf(
                listOf("a", 1_000L, 61_000L, "strength_training", "recorded", null, "openvitals"),
                listOf("b", 5_000L, 9_000L, "running", "recorded", "Lake loop", "openvitals"),
                listOf("c", null, 9_000L, "running", "recorded", null, "openvitals"),
            ),
            "ok",
            null,
        )
        assertThat(preview.sessions(table).map { it.name }).containsExactly("Lake loop", "Strength training").inOrder()
    }

    @Test
    fun `a route shows its size and never its points`() {
        val table = Table(listOf("time", "latitude", "longitude", "altitude_m"), List(3) { listOf(it * 1_000L, 46.5, 6.6, 400.0) }, "ok", null)
        assertThat(preview.route(table)).isEqualTo(PreviewRoute(Instant.ofEpochMilli(0), 3))
        assertThat(preview.route(Table(emptyList(), emptyList(), "ok", null))).isEqualTo(PreviewRoute(null, 0))
    }
}
