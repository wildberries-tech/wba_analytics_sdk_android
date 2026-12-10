package ru.wildberries.pub.analytics

import android.util.Log
import ru.wildberries.pub.WBAnalytics2.BuildConfig

/*
 * Android boundary of the logging layer: the log tag, the platform probe, the level -> liblog priority table
 * and the platform/disabled strategies. The only file in the logging layer that imports android.util.Log and BuildConfig.
 */

/** Shared by the platform probe and the logcat sink: must match or `log.tag.WBA2` stops controlling output. */
internal const val WBA2_LOG_TAG: String = "WBA2"

internal fun isLoggableOnPlatform(target: LogLevel): Boolean = when {
    target == LogLevel.OFF -> false
    BuildConfig.DEBUG -> true
    else -> Log.isLoggable(WBA2_LOG_TAG, target.platformPriority())
}

/** Total mapping: OFF never reaches liblog (see [isLoggableOnPlatform]) but must not crash if asked. */
internal fun LogLevel.platformPriority(): Int = when (this) {
    LogLevel.FATAL -> Log.ASSERT
    LogLevel.ERROR -> Log.ERROR
    LogLevel.WARN -> Log.WARN
    LogLevel.INFO -> Log.INFO
    LogLevel.DEBUG -> Log.DEBUG
    LogLevel.OFF -> Int.MAX_VALUE
}

/** Follows the platform `log.tag.WBA2` property: one probe per decision. */
internal val platformLogStrategy: LogStrategy = LogStrategy(::isLoggableOnPlatform)

/** [LogLevel.OFF] threshold: the one-way bridge for a legacy host with `isEnabled = false`. */
internal val disabledLogStrategy: LogStrategy = LogStrategy(LogLevel.OFF)
