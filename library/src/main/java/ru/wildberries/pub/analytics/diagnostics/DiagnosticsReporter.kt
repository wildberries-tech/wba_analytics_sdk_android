package ru.wildberries.pub.analytics.diagnostics

import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.isLoggable

internal class DiagnosticsReporter(
    private val log: WBAnalytics2Logger,
    private val sdkVersion: String,
) {

    /**
     * [attributesProvider] runs only after the level gate passes (it may do IPC or sorting).
     * The default lambda is a non-capturing singleton, so plain calls allocate nothing.
     *
     * Catches [Throwable], not [Exception]: neither method is suspend, so no `CancellationException`
     * can occur here, while a host logger may throw any [Error] and it must not escape into the
     * send loop or `logEvent`.
     */
    fun report(
        marker: DiagnosticMarker,
        message: String,
        attributesProvider: () -> Map<String, String> = { emptyMap() },
        throwable: Throwable? = null,
    ) {
        try {
            if (!log.isLoggable(marker.level)) return
            emit(marker, message, attributesProvider(), throwable)
        } catch (_: Throwable) {
        }
    }

    private fun emit(
        marker: DiagnosticMarker,
        message: String,
        attributes: Map<String, String>,
        throwable: Throwable?,
    ) {
        val text = "[${marker.id}] $message"
        val fullAttributes = attributes + (DiagnosticAttributes.SDK_VERSION to sdkVersion)
        when (marker.level) {
            LogLevel.FATAL -> log.logFatal(Error(text, throwable), fullAttributes)
            LogLevel.ERROR -> log.logError(Error(text, throwable), fullAttributes)
            LogLevel.WARN -> log.logWarn(
                "$text " + fullAttributes.entries.joinToString(separator = ", ") { (key, value) -> "$key=$value" },
            )
            else -> Unit
        }
    }
}
