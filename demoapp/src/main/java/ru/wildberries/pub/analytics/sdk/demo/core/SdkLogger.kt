package ru.wildberries.pub.analytics.sdk.demo.core

import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import ru.wildberries.pub.analytics.LevelAwareLogStrategy
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.LogStrategy
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import java.util.concurrent.atomic.AtomicLong

internal const val DEMO_LOG_TAG: String = "WBA2"

/** Demo default log level. Not a `const val`: enum types cannot be compile-time constants. */
internal val DEFAULT_DEMO_LOG_LEVEL: LogLevel = LogLevel.DEBUG

/** Единственный логгер SDK в demo app: журнал записей и счётчики маркеров `wba_*`. */
class SdkLogger : WBAnalytics2Logger {

    private val nextId = AtomicLong()
    private val lock = Any()
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private val version = MutableStateFlow(0L)
    val entries: Flow<List<LogEntry>> = version.map { snapshot() }

    private val _logLevelFlow = MutableStateFlow(DEFAULT_DEMO_LOG_LEVEL)
    val logLevelFlow: StateFlow<LogLevel> = _logLevelFlow.asStateFlow()

    override val logStrategy: LevelAwareLogStrategy = LogStrategy { _logLevelFlow.value }

    fun setLogLevel(level: LogLevel) {
        _logLevelFlow.value = level
    }

    override fun logDebug(message: String): Unit = record(LogLevel.DEBUG, message) { Log.d(DEMO_LOG_TAG, message) }

    override fun logInfo(message: String): Unit = record(LogLevel.INFO, message) { Log.i(DEMO_LOG_TAG, message) }

    override fun logException(e: Exception): Unit =
        record(LogLevel.WARN, e.toString(), cause = e.cause?.toString(), isException = true) { Log.w(DEMO_LOG_TAG, "", e) }

    override fun logError(e: Error, details: Map<String, String>): Unit =
        record(LogLevel.ERROR, e.message.orEmpty(), details, e.cause?.toString()) { Log.e(DEMO_LOG_TAG, details.toString(), e) }

    override fun logWarn(message: String): Unit = record(LogLevel.WARN, message) { Log.w(DEMO_LOG_TAG, message) }

    override fun logFatal(e: Error, details: Map<String, String>): Unit =
        record(LogLevel.FATAL, e.message.orEmpty(), details, e.cause?.toString()) {
            Log.println(Log.ASSERT, DEMO_LOG_TAG, "FATAL $details\n${e.stackTraceToString()}")
        }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            version.value += 1
        }
    }

    private fun snapshot(): List<LogEntry> = synchronized(lock) { buffer.toList() }

    private fun record(
        level: LogLevel,
        message: String,
        details: Map<String, String> = emptyMap(),
        cause: String? = null,
        isException: Boolean = false,
        logcat: () -> Unit,
    ) {
        // Logcat stays unconditional: it is the only channel when the external logger is off.
        logcat()
        // Gating here skips parsing and journalling for entries the SDK would not record.
        if (!logStrategy.isLoggable(level)) return
        val parsed = MarkerParser.parse(message, details)
        val entry = LogEntry(
            id = nextId.incrementAndGet(),
            timestampMillis = System.currentTimeMillis(),
            level = level,
            marker = parsed.name,
            text = parsed.text,
            attributes = parsed.attributes,
            cause = cause,
            isException = isException,
        )
        synchronized(lock) {
            buffer.addFirst(entry)
            while (buffer.size > MAX_ENTRIES) buffer.removeLast()
            version.value += 1
        }
    }
}

data class LogEntry(
    val id: Long,
    val timestampMillis: Long,
    val level: LogLevel,
    val marker: String?,
    val text: String,
    val attributes: Map<String, String>,
    val cause: String?,
    val isException: Boolean = false,
) {
    /** Human-readable level name; exceptions keep their own label on top of the WARN channel. */
    val displayLevel: String get() = if (isException) "EXCEPTION" else level.name
}

fun List<LogEntry>.markerCounts(): Map<String, Int> =
    mapNotNull { it.marker }.groupingBy { it }.eachCount()

private const val MAX_ENTRIES = 500
