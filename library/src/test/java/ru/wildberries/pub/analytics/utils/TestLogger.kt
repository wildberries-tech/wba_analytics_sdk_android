package ru.wildberries.pub.analytics.utils

import io.mockk.every
import io.mockk.mockk
import ru.wildberries.pub.analytics.LogStrategy
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.WBAnalytics2Logger

/**
 * Records every channel without deciding whether it should be emitted. Deliberately leaves
 * `logStrategy` untouched, so subclasses can exercise the interface default bridge.
 */
internal abstract class RecordingLogger : WBAnalytics2Logger {

    val debugs: MutableList<String> = mutableListOf()
    val infos: MutableList<String> = mutableListOf()
    val warns: MutableList<String> = mutableListOf()
    val errors: MutableList<Pair<Error, Map<String, String>>> = mutableListOf()
    val exceptions: MutableList<Exception> = mutableListOf()
    val fatals: MutableList<Pair<Error, Map<String, String>>> = mutableListOf()

    override fun logDebug(message: String) {
        debugs += message
    }

    override fun logInfo(message: String) {
        infos += message
    }

    override fun logException(e: Exception) {
        exceptions += e
    }

    override fun logError(
        e: Error,
        details: Map<String, String>,
    ) {
        errors += e to details
    }

    override fun logWarn(message: String) {
        warns += message
    }

    override fun logFatal(
        e: Error,
        details: Map<String, String>,
    ) {
        fatals += e to details
    }
}

/** Channel-recording logger with an explicit strategy; the common case in tests. */
internal open class TestLogger(
    override val logStrategy: LogStrategy = LogStrategy(LogLevel.DEBUG),
) : RecordingLogger() {

    constructor(logLevel: LogLevel) : this(LogStrategy(logLevel))
}

/**
 * Logger implementation compiled against the legacy [WBAnalytics2Logger.isEnabled] contract. It does
 * not override `logStrategy`, so the default bridge from the interface runs: `true` admits every
 * level unconditionally and `false` means OFF, independent of the `log.tag.WBA2` platform property.
 */
internal class LegacyTestLogger(enabled: Boolean) : RecordingLogger() {
    @property:Suppress("OVERRIDE_DEPRECATION")
    override val isEnabled: Boolean = enabled
}

internal fun mockLogger(level: LogLevel = LogLevel.DEBUG): WBAnalytics2Logger =
    mockk(relaxed = true) {
        every { logStrategy } returns LogStrategy(level)
    }
