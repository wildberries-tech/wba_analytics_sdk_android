package ru.wildberries.pub.analytics.sdk.demo.core

import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.WBAnalytics2Logger

/** Demo-local lazy DEBUG helper: builds the message only when DEBUG passes the strategy gate. */
internal inline fun WBAnalytics2Logger.wba2LogDebug(lazyMessage: () -> String) {
    if (logStrategy.isLoggable(LogLevel.DEBUG)) logDebug(lazyMessage())
}

/** Demo-local lazy INFO helper: builds the message only when INFO passes the strategy gate. */
internal inline fun WBAnalytics2Logger.wba2LogInfo(lazyMessage: () -> String) {
    if (logStrategy.isLoggable(LogLevel.INFO)) logInfo(lazyMessage())
}

/** Demo-local lazy WARN helper: builds the message only when WARN passes the strategy gate. */
internal inline fun WBAnalytics2Logger.wba2LogWarn(lazyMessage: () -> String) {
    if (logStrategy.isLoggable(LogLevel.WARN)) logWarn(lazyMessage())
}

/** Demo-local lazy EXCEPTION helper: builds the exception only when WARN passes the strategy gate. */
internal inline fun WBAnalytics2Logger.wba2LogException(lazyException: () -> Exception) {
    if (logStrategy.isLoggable(LogLevel.WARN)) logException(lazyException())
}
