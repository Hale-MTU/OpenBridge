package tech.mmarca.openvitals.bridge.shared

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import tech.mmarca.openvitals.bridge.openvitals.Table

/** A reading in words: its [name], its [value] with the unit, and the day or the moment it is of. */
data class PreviewReading(val name: String, val value: String, val day: LocalDate? = null, val at: Instant? = null)

data class PreviewSession(val name: String, val start: Instant, val end: Instant)

/** A route by its size: its points would show where someone lives, which a preview does not need. */
data class PreviewRoute(val start: Instant?, val points: Int)

/**
 * What a group's tables say, for a person: OpenVitals' rows are for programs. The names are those of
 * the sharing API made readable, so in English in every language, like the API.
 */
class GroupPreview(private val locale: Locale) {

    /** The latest reading of each metric of a daily or a samples table, in the table's order. */
    fun latest(table: Table): List<PreviewReading> = table.rows
        .groupBy { table.column(it, "metric") as? String }
        .mapNotNull { (metric, rows) ->
            if (metric == null) return@mapNotNull null
            rows.mapNotNull { row -> reading(table, row, metric) }.maxByOrNull { it.at ?: it.day.startOrMin() }
        }

    /** The sessions of a table, latest first. */
    fun sessions(table: Table): List<PreviewSession> = table.rows.mapNotNull { row ->
        val start = (table.column(row, "start_time") as? Long)?.let(Instant::ofEpochMilli) ?: return@mapNotNull null
        val end = (table.column(row, "end_time") as? Long)?.let(Instant::ofEpochMilli) ?: return@mapNotNull null
        val title = (table.column(row, "title") as? String)?.takeIf { it.isNotBlank() }
        PreviewSession(title ?: readable(table.column(row, "type") as? String ?: "session"), start, end)
    }.sortedByDescending { it.start }

    fun route(table: Table): PreviewRoute = PreviewRoute(
        start = table.rows.firstOrNull()?.let { table.column(it, "time") as? Long }?.let(Instant::ofEpochMilli),
        points = table.rows.size,
    )

    private fun reading(table: Table, row: List<Any?>, metric: String): PreviewReading? {
        val number = table.column(row, "value") as? Number
        val text = table.column(row, "text_value") as? String
        val value = when {
            number != null -> withUnit(number.toDouble(), table.column(row, "unit") as? String)
            text != null -> readable(text)
            else -> return null
        }
        return PreviewReading(
            name = readable(metric),
            value = value,
            day = (table.column(row, "date") as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            at = (table.column(row, "start_time") as? Long)?.let(Instant::ofEpochMilli),
        )
    }

    private fun withUnit(value: Double, unit: String?): String {
        val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = if (value < 10) 2 else 1 }.format(value)
        val shown = when (unit) {
            null, "count", "score", "level", "text" -> return number
            "degC" -> "°C"
            "kg/m2" -> "kg/m²"
            else -> unit
        }
        return "$number $shown"
    }

    private fun LocalDate?.startOrMin(): Instant = this?.atStartOfDay(java.time.ZoneOffset.UTC)?.toInstant() ?: Instant.MIN

    companion object {
        private val Acronyms = setOf("bmi", "bmr", "ffmi", "hrr", "hrv", "rem", "rmssd", "vo2", "waso")

        /** `resting_heart_rate` as "Resting heart rate". */
        fun readable(key: String): String = key.split('_')
            .joinToString(" ") { if (it in Acronyms) it.uppercase(Locale.ROOT) else it }
            .replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
}
