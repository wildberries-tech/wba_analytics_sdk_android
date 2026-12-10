package ru.wildberries.pub.analytics

import android.util.Log
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import ru.wildberries.pub.analytics.utils.LegacyTestLogger
import ru.wildberries.pub.analytics.utils.TestLogger

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class LogLevelPlatformResolutionTest {

    @After
    fun tearDown() {
        ShadowLog.reset()
        wbAnalytics2CustomLogger = null
    }

    @Test
    fun implResolvesLevelFromCustomLoggerThenPlatform() {
        wbAnalytics2CustomLogger = TestLogger(logLevel = LogLevel.WARN)

        WBAnalytics2LoggerImpl().logStrategy.logLevel shouldBe LogLevel.WARN

        wbAnalytics2CustomLogger = null
        ShadowLog.setLoggable(WBA2_LOG_TAG, SILENT_LEVEL)
        val logger = WBAnalytics2LoggerImpl()

        logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        logger.isEnabled shouldBe true
    }

    @Test
    fun implIgnoresSelfDelegationAndFallsBackToPlatform() {
        val logger = WBAnalytics2LoggerImpl()
        // The locator may hand the impl back to the host, which then assigns it as the custom sink.
        wbAnalytics2CustomLogger = logger

        logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        logger.isEnabled shouldBe true
        logger.logWarn("self")
        logger.logFatal(Error("self"), mapOf("k" to "v"))

        val logs = ShadowLog.getLogsForTag(WBA2_LOG_TAG)
        logs.map { it.type } shouldBe listOf(Log.WARN, Log.ASSERT)
    }

    @Test
    fun throwingHostLogStrategyFallsBackToPlatform() {
        wbAnalytics2CustomLogger = object : WBAnalytics2Logger {
            override val logStrategy: LogStrategy
                get() = error("host logStrategy")

            override fun logDebug(message: String) = error("host logDebug")

            override fun logException(e: Exception) = error("host logException")

            override fun logError(e: Error, details: Map<String, String>) =
                error("host logError")

            override fun logWarn(message: String) = error("host logWarn")
        }
        val logger = WBAnalytics2LoggerImpl()

        logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        logger.isEnabled shouldBe true
        logger.logWarn("fallback")

        ShadowLog.getLogsForTag(WBA2_LOG_TAG).map { it.type } shouldBe listOf(Log.WARN)
    }

    @Test
    fun platformThresholdIsDebugInUnitTestBuild() {
        // Unit tests run the debug variant, so the debug bias is the observable platform behaviour.
        platformLogStrategy.logLevel shouldBe LogLevel.DEBUG
        for (target in LogLevel.entries - LogLevel.OFF) {
            isLoggableOnPlatform(target) shouldBe true
        }
        isLoggableOnPlatform(LogLevel.OFF) shouldBe false
    }

    @Test
    fun legacyBridgeGivesDebugWhenEnabledAndOffWhenDisabled() {
        // New semantics: the legacy bridge is unconditional and never probes the platform tag.
        ShadowLog.setLoggable(WBA2_LOG_TAG, SILENT_LEVEL)

        val disabled = LegacyTestLogger(enabled = false)
        disabled.logStrategy.logLevel shouldBe LogLevel.OFF
        disabled.isLoggable(LogLevel.ERROR) shouldBe false

        val enabled = LegacyTestLogger(enabled = true)
        enabled.logStrategy.logLevel shouldBe LogLevel.DEBUG
        enabled.isLoggable(LogLevel.DEBUG) shouldBe true
        enabled.isLoggable(LogLevel.FATAL) shouldBe true
    }

    @Test
    fun legacyBridgeEnabledIgnoresSilentPlatformTag() {
        // The platform tag is silent, yet the legacy bridge stays open: it must not consult it.
        // BuildConfig.DEBUG is true in unit tests, so the platform strategy stays permissive and
        // cannot show the difference by itself; strategy identity is the deterministic proof.
        ShadowLog.setLoggable(WBA2_LOG_TAG, SILENT_LEVEL)

        val enabled = LegacyTestLogger(enabled = true)
        (enabled.logStrategy === platformLogStrategy) shouldBe false
        (enabled.logStrategy === debugLogStrategy) shouldBe true

        var debugRan = false
        enabled.logDebug {
            debugRan = true
            "debug"
        }
        var fatalRan = false
        enabled.logFatal {
            fatalRan = true
            error(Error("fatal"))
        }

        debugRan shouldBe true
        fatalRan shouldBe true
    }

    @Test
    fun implWritesEveryChannelToLogcat() {
        val logger = WBAnalytics2LoggerImpl()

        logger.logInfo("i")
        logger.logDebug("d")
        logger.logWarn("w")
        logger.logException(Exception("x"))
        logger.logError(Error("e"), mapOf("k" to "v"))
        logger.logFatal(Error("f"), mapOf("k" to "v"))

        val logs = ShadowLog.getLogsForTag(WBA2_LOG_TAG)
        logs.map { it.type } shouldBe listOf(
            Log.INFO,
            Log.DEBUG,
            Log.WARN,
            Log.WARN,
            Log.ERROR,
            Log.ASSERT,
        )
    }

    @Test
    fun fatalRendersAsAssertWithDetailsAndStackTrace() {
        WBAnalytics2LoggerImpl().logFatal(Error("boom"), mapOf("k" to "v"))

        val log = ShadowLog.getLogsForTag(WBA2_LOG_TAG).single()
        log.type shouldBe Log.ASSERT
        log.msg shouldStartWith "FATAL {k=v}"
        log.msg shouldContain "java.lang.Error: boom"
    }

    @Test
    fun debugBuildBiasKeepsWarnAndAboveWhenPlatformTagIsSilent() {
        ShadowLog.setLoggable(WBA2_LOG_TAG, SILENT_LEVEL)
        // The platform tag is silent; only the debug-build bias keeps the channels open.
        platformLogStrategy.logLevel shouldBe LogLevel.DEBUG

        WBAnalytics2LoggerImpl().run {
            logStrategy.logLevel shouldBe LogLevel.DEBUG
            logWarn("warn")
            logException(Exception("x"))
            logError(Error("e"), mapOf("k" to "v"))
            logFatal(Error("f"), mapOf("k" to "v"))
        }

        val logs = ShadowLog.getLogsForTag(WBA2_LOG_TAG)
        logs shouldHaveSize 4
        logs.map { it.type } shouldBe listOf(Log.WARN, Log.WARN, Log.ERROR, Log.ASSERT)
    }

    private companion object {
        /** liblog `S`/`SUPPRESS`: one level above `Log.ASSERT`. */
        const val SILENT_LEVEL = 8
    }
}
