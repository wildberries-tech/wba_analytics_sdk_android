package ru.wildberries.pub.analytics.sdk.demo.diagnostics

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.sdk.demo.R
import ru.wildberries.pub.analytics.sdk.demo.core.LogEntry
import ru.wildberries.pub.analytics.sdk.demo.core.MarkerParser
import ru.wildberries.pub.analytics.sdk.demo.core.copyToClipboard
import ru.wildberries.pub.analytics.sdk.demo.core.formatTime
import ru.wildberries.pub.analytics.sdk.demo.core.ui.DemoScaffold
import ru.wildberries.pub.analytics.sdk.demo.core.ui.FilterChips
import ru.wildberries.pub.analytics.sdk.demo.core.ui.LogItemRow
import ru.wildberries.pub.analytics.sdk.demo.core.ui.OverflowMenu

@Composable
fun DiagnosticsScreen(viewModel: DiagnosticsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Re-sample the level on every return to the screen: the platform threshold may change without a flow.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshEffectiveLevel() }
    DemoScaffold(
        title = stringResource(R.string.title_diagnostics),
        onBack = onBack,
        actions = {
            OverflowMenu(
                listOf(
                    R.string.action_copy to { context.copyToClipboard(viewModel.copyText()) },
                    R.string.action_clear to viewModel::onClear,
                )
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            LogLevelBench(
                selectedLevel = state.logLevel,
                isExternalLoggerEnabled = state.isExternalLoggerEnabled,
                onProbeLog = viewModel::onProbeLog,
            )
            HorizontalDivider()
            FilterChips(
                options = state.filters.map { (filter, count) -> "${filter.label()} $count" },
                selected = state.filters.indexOfFirst { it.first == state.filter },
                onSelect = { viewModel.onFilter(state.filters[it].first) },
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            )
            if (state.items.isEmpty()) {
                Text(
                    text = stringResource(R.string.label_diagnostics_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(state.items, key = { it.id }) { entry ->
                    val style = entry.style()
                    LogItemRow(
                        prefix = formatTime(entry.timestampMillis),
                        glyph = style.glyph,
                        glyphColor = style.color,
                        glyphBackground = style.background,
                        text = listOfNotNull(entry.marker?.let(MarkerParser::shortName), entry.text.ifBlank { null }).joinToString(" "),
                        attributes = entry.attributes + listOfNotNull(entry.cause?.let { "cause" to it }),
                        expanded = entry.id in state.expandedIds,
                        onToggle = { viewModel.onToggle(entry.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LogLevelBench(
    selectedLevel: LogLevel,
    isExternalLoggerEnabled: Boolean,
    onProbeLog: (LogLevel, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val hint = if (isExternalLoggerEnabled) R.string.diag_log_hint else R.string.diag_log_hint_logcat
        Text(
            text = "${stringResource(hint)} · ${selectedLevel.name}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var rowStart = 0
        while (rowStart < PROBE_ACTIONS.size) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val rowEnd = minOf(rowStart + PROBES_PER_ROW, PROBE_ACTIONS.size)
                for (index in rowStart until rowEnd) {
                    val action = PROBE_ACTIONS[index]
                    OutlinedButton(
                        onClick = { onProbeLog(action.level, action.isException) },
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = stringResource(action.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            rowStart += PROBES_PER_ROW
        }
    }
}

private const val PROBES_PER_ROW = 3

@Composable
private fun DiagnosticsFilter.label(): String = when (this) {
    DiagnosticsFilter.All -> stringResource(R.string.diag_all)
    DiagnosticsFilter.Sdk -> stringResource(R.string.diag_sdk)
    is DiagnosticsFilter.Marker -> MarkerParser.shortName(name)
}

private data class LevelStyle(val glyph: String, val color: Color, val background: Color? = null)

@Composable
private fun LogEntry.style(): LevelStyle {
    val scheme = MaterialTheme.colorScheme
    if (isException) return LevelStyle("X", scheme.error)
    return when (level) {
        LogLevel.DEBUG -> LevelStyle("D", scheme.primary)
        LogLevel.INFO -> LevelStyle("I", scheme.secondary)
        LogLevel.WARN -> LevelStyle("W", scheme.tertiary)
        LogLevel.ERROR -> LevelStyle("E", scheme.error)
        LogLevel.FATAL -> LevelStyle("F", scheme.onErrorContainer, scheme.errorContainer)
        // OFF entries are gated out of the journal; keep a neutral fallback for exhaustiveness.
        LogLevel.OFF -> LevelStyle("-", scheme.onSurfaceVariant)
    }
}
