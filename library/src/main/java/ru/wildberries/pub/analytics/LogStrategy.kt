package ru.wildberries.pub.analytics

/*
 * Pure logging abstraction: no android.util / BuildConfig imports.
 * Platform probing (tag, thresholds, strategies) lives in PlatformLog.kt.
 */

/**
 * The single decision point: whether a message of [level] is emitted. Override
 * [WBAnalytics2Logger.logStrategy] to change logging behaviour; the SDK asks nowhere else.
 */
public fun interface LogStrategy {

    public fun isLoggable(level: LogLevel): Boolean
}

/**
 * [LogStrategy] that knows its own threshold, so consumers can read [logLevel] directly instead of
 * probing every level. Use it when the threshold is a value the strategy can report.
 */
public interface LevelAwareLogStrategy : LogStrategy {

    /** Threshold this strategy reports directly, readable without probing [isLoggable]. */
    public val logLevel: LogLevel

    override fun isLoggable(level: LogLevel): Boolean = logLevel.includes(level)
}

/**
 * Admits every level; the legacy `isEnabled = true` bridge, matching pre-2.0 behaviour, must not
 * depend on the platform tag. [LogLevel.DEBUG] is the most verbose level, so this threshold passes
 * everything.
 */
internal val debugLogStrategy: LogStrategy = LogStrategy(LogLevel.DEBUG)

/**
 * Strategy with a fixed threshold; [LogLevel.OFF] silences everything. Delegates to the lambda
 * factory, so [logLevel] always equals the given threshold.
 */
@Suppress("FunctionNaming")
public fun LogStrategy(threshold: LogLevel): LevelAwareLogStrategy = LogStrategy { threshold }

/**
 * Strategy whose threshold is recomputed on every access, e.g. read from a mutable field or a flow.
 * Reports the current value through [LevelAwareLogStrategy.logLevel].
 */
@Suppress("FunctionNaming")
public fun LogStrategy(threshold: () -> LogLevel): LevelAwareLogStrategy =
    object : LevelAwareLogStrategy {
        override val logLevel: LogLevel
            get() = threshold()
    }

/**
 * Most verbose level this strategy lets through. [LevelAwareLogStrategy] instances report it
 * directly; for every other strategy it is probed by asking [isLoggable] from the most verbose
 * level downwards. [LogLevel.OFF] when nothing passes.
 */
public val LogStrategy.logLevel: LogLevel
    get() = (this as? LevelAwareLogStrategy)?.logLevel
        ?: LogLevel.entries.lastOrNull(::isLoggable)
        ?: LogLevel.OFF
