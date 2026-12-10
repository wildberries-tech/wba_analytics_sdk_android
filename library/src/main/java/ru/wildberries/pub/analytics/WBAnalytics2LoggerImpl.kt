package ru.wildberries.pub.analytics

import android.util.Log

internal class WBAnalytics2LoggerImpl : WBAnalytics2Logger {

    /**
     * Resolves the host sink, skipping self-reference: the locator may hand this implementation back
     * to the host, which then assigns it to [wbAnalytics2CustomLogger]. Delegating to itself would
     * recurse through every channel until `StackOverflowError`.
     */
    private val customLogger: WBAnalytics2Logger?
        get() = wbAnalytics2CustomLogger?.takeIf { it !== this }

    /**
     * A throwing host logger must not break logging: fall back to the platform strategy.
     * The guard lives here because [WBAnalytics2Logger.logStrategy] may be hand-written host code,
     * and this implementation is the single boundary the SDK reads it through.
     */
    override val logStrategy: LogStrategy
        get() {
            val logger = customLogger ?: return platformLogStrategy
            return try {
                logger.logStrategy
            } catch (_: Throwable) {
                platformLogStrategy
            }
        }

    /**
     * Enabled means the resolved strategy admits at least one level, i.e. its threshold is not OFF.
     * Reading the threshold directly avoids assuming threshold monotonicity.
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override val isEnabled: Boolean
        get() = logStrategy.logLevel != LogLevel.OFF

    override fun logDebug(message: String) {
        sink({ it.logDebug(message) }, { Log.d(WBA2_LOG_TAG, message) })
    }

    override fun logInfo(message: String) {
        sink({ it.logInfo(message) }, { Log.i(WBA2_LOG_TAG, message) })
    }

    override fun logWarn(message: String) {
        sink({ it.logWarn(message) }, { Log.w(WBA2_LOG_TAG, message) })
    }

    override fun logException(e: Exception) {
        sink({ it.logException(e) }, { Log.w(WBA2_LOG_TAG, "", e) })
    }

    override fun logError(e: Error, details: Map<String, String>) {
        sink({ it.logError(e, details) }, { Log.e(WBA2_LOG_TAG, details.toString(), e) })
    }

    override fun logFatal(e: Error, details: Map<String, String>) {
        // Log.wtf writes at ERROR priority, so `log.tag.WBA2=F` would drop it; ASSERT renders F/.
        sink(
            { it.logFatal(e, details) },
            { Log.println(Log.ASSERT, WBA2_LOG_TAG, "FATAL $details\n${e.stackTraceToString()}") },
        )
    }

    /**
     * Routes a channel to the host sink when present, otherwise to logcat. Inlined: no allocations.
     *
     * The catch is the single defense boundary for a throwing host logger. Public lazy helpers such
     * as [logWarn] are inline extensions: their bodies are inlined into the host call site bytecode
     * and cannot catch anything themselves. A host `Throwable` used to escape into the send loop,
     * where it was mistaken for a transport failure (false fallback, `SEND_FAILED`, eviction) or
     * restarted the loop forever. Here the failure degrades to the platform channel, as if no
     * custom logger were set — the documented "host logger may throw, nothing leaks" contract.
     * Using try/catch instead of [runCatching] avoids allocating a `Result` on the happy path.
     */
    private inline fun sink(
        custom: (WBAnalytics2Logger) -> Unit,
        platform: () -> Unit,
    ) {
        val logger = customLogger
        if (logger != null) {
            try {
                custom(logger)
                return
            } catch (_: Throwable) {
            }
        }
        platform()
    }
}
