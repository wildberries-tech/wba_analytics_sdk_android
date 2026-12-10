package ru.wildberries.pub.analytics.diagnostics

import ru.wildberries.pub.analytics.LogLevel

internal enum class DiagnosticMarker(
    val id: String,
    val level: LogLevel,
) {
    QUEUE_EVICTION(id = "wba_queue_eviction", level = LogLevel.FATAL),
    INSERT_FAILED(id = "wba_insert_failed", level = LogLevel.FATAL),
    SEND_FAILED(id = "wba_send_failed", level = LogLevel.WARN),
    ENDPOINT_FALLBACK(id = "wba_endpoint_fallback", level = LogLevel.ERROR),
    SEND_LOOP_RESTARTED(id = "wba_send_loop_restarted", level = LogLevel.WARN),
}
