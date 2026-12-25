package tech.mmarca.openvitals.bridge.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import tech.mmarca.openvitals.bridge.R
import tech.mmarca.openvitals.bridge.openvitals.GroupReading
import tech.mmarca.openvitals.bridge.openvitals.OpenVitalsApi
import tech.mmarca.openvitals.bridge.openvitals.ReadResult
import tech.mmarca.openvitals.bridge.openvitals.Table
import tech.mmarca.openvitals.bridge.ui.BridgeCard
import tech.mmarca.openvitals.bridge.ui.DetailText
import tech.mmarca.openvitals.bridge.ui.Details
import tech.mmarca.openvitals.bridge.ui.notAnswering
import tech.mmarca.openvitals.bridge.ui.screenContent
import tech.mmarca.openvitals.bridge.ui.shortMoment
import tech.mmarca.openvitals.bridge.ui.theme.Spacing

/** What one group gives OpenBridge, table by table. Null while it is read. */
@Composable
fun GroupScreen(reading: GroupReading?) {
    val locale = LocalConfiguration.current.locales[0]
    val preview = remember(locale) { GroupPreview(locale) }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier.screenContent(),
    ) {
        item { Text(stringResource(R.string.preview_intro)) }
        if (reading == null) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
            return@LazyColumn
        }
        val routes = reading.results.filterKeys { it.startsWith(ROUTE) }
        (reading.results - routes.keys).forEach { (label, result) -> item(key = label) { TableCard(label, result, preview) } }
        if (routes.isNotEmpty()) item { RoutesCard(routes.values, preview) }
        item {
            Details(stringResource(R.string.details_technical)) {
                reading.results.forEach { (label, result) -> DetailText(technicalLine(label, result)) }
            }
        }
    }
}

@Composable
private fun TableCard(label: String, result: ReadResult, preview: GroupPreview) {
    PreviewCard(
        when (label) {
            "daily" -> stringResource(R.string.preview_daily)
            "samples" -> stringResource(R.string.preview_samples)
            "sessions" -> stringResource(R.string.preview_sessions)
            else -> stringResource(R.string.preview_routes)
        },
    ) {
        val table = (result as? ReadResult.Read)?.table
        problemText(result)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        if (table == null) return@PreviewCard
        if (table.rows.isEmpty()) Muted(stringResource(R.string.preview_empty))
        if (label == "sessions") Sessions(table, preview) else Readings(table, preview)
    }
}

@Composable
private fun Readings(table: Table, preview: GroupPreview) {
    val context = LocalContext.current
    val days = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    preview.latest(table).forEach { reading ->
        val moment = reading.at?.let { shortMoment(context, it) } ?: reading.day?.format(days)
        PreviewRow(reading.name, reading.value, moment)
    }
}

@Composable
private fun Sessions(table: Table, preview: GroupPreview) {
    val sessions = preview.sessions(table)
    sessions.take(SHOWN_SESSIONS).forEach { session ->
        PreviewRow(session.name, minutes(session.start, session.end), shortMoment(LocalContext.current, session.start))
    }
    val left = sessions.size - SHOWN_SESSIONS
    if (left > 0) Muted(pluralStringResource(R.plurals.preview_more, left, left))
}

@Composable
private fun RoutesCard(routes: Collection<ReadResult>, preview: GroupPreview) {
    PreviewCard(stringResource(R.string.preview_routes)) {
        routes.forEach { result ->
            problemText(result)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            val route = (result as? ReadResult.Read)?.table?.let(preview::route) ?: return@forEach
            PreviewRow(
                name = route.start?.let { shortMoment(LocalContext.current, it) } ?: stringResource(R.string.group_routes),
                value = pluralStringResource(R.plurals.preview_points, route.points, route.points),
                moment = null,
            )
        }
    }
}

@Composable
private fun PreviewCard(title: String, content: @Composable () -> Unit) {
    BridgeCard {
        Column(modifier = Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

@Composable
private fun PreviewRow(name: String, value: String, moment: String?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        // One stop for TalkBack: a value without its name says nothing.
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            moment?.let { Muted(it) }
        }
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun minutes(start: Instant, end: Instant): String =
    stringResource(R.string.preview_minutes, Duration.between(start, end).toMinutes())

/** Why a table is missing or not whole, or null when it is whole. */
@Composable
private fun problemText(result: ReadResult): String? = when (result) {
    is ReadResult.Read -> when (val status = result.table.status) {
        null, OpenVitalsApi.STATUS_OK -> null
        OpenVitalsApi.STATUS_SHARING_OFF -> stringResource(R.string.bridge_sharing_off)
        "background_read_missing" -> stringResource(R.string.openvitals_background_read_missing)
        "rate_limited" -> stringResource(R.string.openvitals_busy)
        else -> stringResource(R.string.preview_not_whole, status)
    }
    is ReadResult.Denied -> notAnswering(result.message)
    is ReadResult.Failed -> notAnswering(result.message)
    ReadResult.Unavailable -> notAnswering(null)
}

/** A table as OpenVitals answered it: its name in the API, its rows and its status. */
private fun technicalLine(label: String, result: ReadResult): String = when (result) {
    is ReadResult.Read -> listOfNotNull(
        "$label: ${result.table.rows.size}",
        result.table.status,
        result.table.historyStart?.let { "${OpenVitalsApi.EXTRA_HISTORY_START} $it" },
    ).joinToString(" · ")
    is ReadResult.Denied -> "$label: ${result.message}"
    is ReadResult.Failed -> "$label: ${result.message}"
    ReadResult.Unavailable -> "$label: -"
}

private const val ROUTE = "route "
private const val SHOWN_SESSIONS = 10
