package ru.wildberries.pub.analytics

/**
 * Sink for SDK logs: decides where logs go, not whether they are emitted. Emitting is decided by
 * [logStrategy], which the SDK consults before every call, so do not filter by level in the channels.
 */
public interface WBAnalytics2Logger {

    /**
     * The only thing to override to change logging behaviour.
     *
     * The default bridges the deprecated [isEnabled]: `true` admits every level unconditionally
     * (pre-2.0 behaviour, independent of the platform tag), `false` silences everything. Do not
     * derive it from [isEnabled]: the default strategy reads [isEnabled] itself, so a mutual
     * definition recurses until `StackOverflowError`.
     */
    @Suppress("DEPRECATION")
    public val logStrategy: LogStrategy
        get() = if (isEnabled) debugLogStrategy else disabledLogStrategy

    /**
     * Legacy flag kept for hosts compiled against 1.0.x: `true` delivers every level unconditionally,
     * `false` means OFF. The bridge is one-way — [logStrategy] reads this flag, never the reverse.
     */
    @Deprecated("Use logStrategy instead; deriving it from isEnabled recurses")
    public val isEnabled: Boolean
        get() = false

    public fun logDebug(message: String)

    public fun logException(e: Exception)

    public fun logError(e: Error, details: Map<String, String>)

    public fun logWarn(message: String)

    public fun logInfo(message: String): Unit = Unit

    public fun logFatal(e: Error, details: Map<String, String>): Unit = logError(e, details)
}

/** SDK calls this before every emission. */
internal fun WBAnalytics2Logger.isLoggable(level: LogLevel): Boolean = logStrategy.isLoggable(level)

/**
 * Logs at DEBUG only when [isLoggable] passes: use it for messages that cost something to build
 * (event JSON).
 */
internal inline fun WBAnalytics2Logger.logDebug(lambda: () -> String) {
    if (isLoggable(LogLevel.DEBUG)) logDebug(lambda())
}

/** Logs at WARN only when [isLoggable] passes; the exception is not constructed otherwise. */
internal inline fun WBAnalytics2Logger.logException(lambda: () -> Exception) {
    if (isLoggable(LogLevel.WARN)) logException(lambda())
}

/** Parameters of a lazy [logError]/[logFatal] call. Only evaluated when the level gate passes. */
internal class ErrorLogBuilder {
    private var error: Error? = null
    private val details = mutableMapOf<String, String>()

    fun error(error: Error) {
        this.error = error
    }

    fun detail(key: String, value: String) {
        details[key] = value
    }

    @PublishedApi
    internal fun build(): Pair<Error, Map<String, String>> {
        val finalError = error ?: throw IllegalStateException("Error must be set")
        return finalError to details
    }
}

/** Logs at WARN only when [isLoggable] passes. */
internal inline fun WBAnalytics2Logger.logWarn(lazyMessage: () -> String) {
    if (isLoggable(LogLevel.WARN)) logWarn(lazyMessage())
}

/** Logs at INFO only when [isLoggable] passes. */
internal inline fun WBAnalytics2Logger.logInfo(lazyMessage: () -> String) {
    if (isLoggable(LogLevel.INFO)) logInfo(lazyMessage())
}

/** Logs at ERROR only when [isLoggable] passes; the error and details are not built otherwise. */
internal inline fun WBAnalytics2Logger.logError(builder: ErrorLogBuilder.() -> Unit) {
    if (!isLoggable(LogLevel.ERROR)) return
    val (error, details) = ErrorLogBuilder().apply(builder).build()
    logError(error, details)
}

/** Logs at FATAL only when [isLoggable] passes; the error and details are not built otherwise. */
internal inline fun WBAnalytics2Logger.logFatal(builder: ErrorLogBuilder.() -> Unit) {
    if (!isLoggable(LogLevel.FATAL)) return
    val (error, details) = ErrorLogBuilder().apply(builder).build()
    logFatal(error, details)
}
