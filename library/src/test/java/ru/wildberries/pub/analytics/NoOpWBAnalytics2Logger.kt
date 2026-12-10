package ru.wildberries.pub.analytics

internal object NoOpWBAnalytics2Logger : WBAnalytics2Logger {
    override val logStrategy: LogStrategy = LogStrategy(LogLevel.OFF)

    override fun logDebug(message: String) = Unit

    override fun logException(e: Exception) = Unit

    override fun logError(
        e: Error,
        details: Map<String, String>
    ) = Unit

    override fun logWarn(message: String) = Unit
}