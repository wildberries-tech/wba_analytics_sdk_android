package ru.wildberries.pub.analytics.sdk.demo.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.logLevel
import ru.wildberries.pub.analytics.sdk.demo.R
import ru.wildberries.pub.analytics.sdk.demo.core.LogEntry
import ru.wildberries.pub.analytics.sdk.demo.core.LoggerConfigEvents
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger
import ru.wildberries.pub.analytics.sdk.demo.core.formatTime
import ru.wildberries.pub.analytics.sdk.demo.core.markerCounts
import ru.wildberries.pub.analytics.sdk.demo.core.wba2LogDebug
import ru.wildberries.pub.analytics.sdk.demo.core.wba2LogException
import ru.wildberries.pub.analytics.sdk.demo.core.wba2LogInfo
import ru.wildberries.pub.analytics.sdk.demo.core.wba2LogWarn

class DiagnosticsViewModel(
    private val logger: SdkLogger,
    private val defaultLogger: WBAnalytics2Logger,
    externalLoggerEnabled: StateFlow<Boolean>,
    private val configEvents: LoggerConfigEvents = LoggerConfigEvents(),
) : ViewModel() {

    private val filter = MutableStateFlow<DiagnosticsFilter>(DiagnosticsFilter.Sdk)
    private val expanded = MutableStateFlow<Set<Long>>(emptySet())

    // Depends only on the switch, the journal level and explicit refreshes, so journal emissions never re-probe
    // the SDK logger. The platform strategy level is not a flow (it reads log.tag.WBA2), hence configEvents.
    private val effectiveConfig: Flow<EffectiveLoggerConfig> = combine(
        externalLoggerEnabled,
        logger.logLevelFlow,
        configEvents.revisions,
    ) { external, level, _ -> effectiveConfigOf(external, level) }

    private val initialState: DiagnosticsUiState = buildState(
        entries = emptyList(),
        filter = filter.value,
        expanded = expanded.value,
        config = effectiveConfigOf(externalLoggerEnabled.value, logger.logLevelFlow.value),
    )

    val state: StateFlow<DiagnosticsUiState> = combine(
        logger.entries,
        filter,
        expanded,
        effectiveConfig,
    ) { entries, filter, expanded, config ->
        buildState(entries, filter, expanded, config)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initialState)

    /** Re-samples the effective logger level; no timers, driven only by explicit events. */
    fun refreshEffectiveLevel() {
        configEvents.notifyChanged()
    }

    fun onFilter(value: DiagnosticsFilter) {
        filter.value = value
    }

    fun onProbeLog(level: LogLevel, isException: Boolean = false) {
        filter.value = DiagnosticsFilter.All
        val action = PROBE_ACTIONS.firstOrNull { it.level == level && it.isException == isException } ?: return
        action.emit(defaultLogger)
    }

    fun onToggle(id: Long) = expanded.update { if (id in it) it - id else it + id }

    fun onClear() {
        logger.clear()
        expanded.value = emptySet()
    }

    fun copyText(): String = state.value.items.joinToString("\n\n") { entry ->
        val head = "${formatTime(entry.timestampMillis)} ${entry.displayLevel} " +
            listOfNotNull(entry.marker, entry.text.ifBlank { null }).joinToString(" ")
        val causeLine = listOfNotNull(entry.cause?.let { "  cause=$it" })
        (listOf(head) + entry.attributes.map { (key, value) -> "  $key=$value" } + causeLine).joinToString("\n")
    }

    // Without the external logger the platform threshold rules and records go to logcat only.
    private fun effectiveConfigOf(externalLogger: Boolean, logLevel: LogLevel): EffectiveLoggerConfig =
        EffectiveLoggerConfig(
            logLevel = if (externalLogger) logLevel else defaultLogger.logStrategy.logLevel,
            isExternalLoggerEnabled = externalLogger,
        )

    private fun buildState(
        entries: List<LogEntry>,
        filter: DiagnosticsFilter,
        expanded: Set<Long>,
        config: EffectiveLoggerConfig,
    ): DiagnosticsUiState {
        val markers = entries.markerCounts().toSortedMap()
            .map { (name, count) -> DiagnosticsFilter.Marker(name) to count }
        return DiagnosticsUiState(
            items = entries.filter(filter::accepts),
            filter = filter,
            filters = listOf(
                DiagnosticsFilter.All to entries.size,
                DiagnosticsFilter.Sdk to entries.count { it.marker != null },
            ) + markers,
            expandedIds = expanded,
            logLevel = config.logLevel,
            isExternalLoggerEnabled = config.isExternalLoggerEnabled,
        )
    }
}

private data class EffectiveLoggerConfig(
    val logLevel: LogLevel,
    val isExternalLoggerEnabled: Boolean,
)

/**
 * Single probe matrix: level used for the SDK channel gate, the exception marker flag and the
 * emission itself, so the probe never re-implements the level-to-channel mapping.
 */
internal class ProbeAction(
    val labelRes: Int,
    val level: LogLevel,
    val isException: Boolean = false,
    val emit: WBAnalytics2Logger.() -> Unit,
)

internal val PROBE_ACTIONS: List<ProbeAction> = listOf(
    ProbeAction(R.string.diag_log_debug, LogLevel.DEBUG) { wba2LogDebug { "Probe DEBUG" } },
    ProbeAction(R.string.diag_log_info, LogLevel.INFO) { wba2LogInfo { "Probe INFO" } },
    ProbeAction(R.string.diag_log_warn, LogLevel.WARN) { wba2LogWarn { "Probe WARN" } },
    ProbeAction(R.string.diag_log_exception, LogLevel.WARN, isException = true) {
        wba2LogException { IllegalStateException("Probe EXCEPTION") }
    },
    ProbeAction(R.string.diag_log_error, LogLevel.ERROR) {
        logError(Error("Probe ERROR"), mapOf("probe" to "error"))
    },
    ProbeAction(R.string.diag_log_fatal, LogLevel.FATAL) {
        logFatal(Error("Probe FATAL"), mapOf("probe" to "fatal"))
    },
)

data class DiagnosticsUiState(
    val items: List<LogEntry> = emptyList(),
    val filter: DiagnosticsFilter = DiagnosticsFilter.Sdk,
    val filters: List<Pair<DiagnosticsFilter, Int>> = emptyList(),
    val expandedIds: Set<Long> = emptySet(),
    val logLevel: LogLevel = LogLevel.DEBUG,
    val isExternalLoggerEnabled: Boolean = false,
)

sealed interface DiagnosticsFilter {

    fun accepts(entry: LogEntry): Boolean

    data object All : DiagnosticsFilter {
        override fun accepts(entry: LogEntry) = true
    }

    data object Sdk : DiagnosticsFilter {
        override fun accepts(entry: LogEntry) = entry.marker != null
    }

    data class Marker(val name: String) : DiagnosticsFilter {
        override fun accepts(entry: LogEntry) = entry.marker == name
    }
}
