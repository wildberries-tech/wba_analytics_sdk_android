package ru.wildberries.pub.analytics.diagnostics

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.utils.TestLogger

internal class DiagnosticsReporterTest {

    private val logger = TestLogger()
    private val reporter = DiagnosticsReporter(log = logger, sdkVersion = "9.9.9")

    @Test
    fun markerLevelSelectsChannelAndShape() {
        val fatalCause = IllegalStateException("disk is full")
        reporter.report(DiagnosticMarker.QUEUE_EVICTION, "Evicted 6 events", { mapOf("removed" to "6") }, fatalCause)
        reporter.report(DiagnosticMarker.INSERT_FAILED, "Event dropped: failed to store", throwable = IllegalStateException("x"))

        logger.fatals shouldHaveSize 2
        val (fatalError, fatalDetails) = logger.fatals.first()
        fatalError.message shouldBe "[wba_queue_eviction] Evicted 6 events"
        fatalError.cause shouldBe fatalCause
        fatalDetails shouldBe mapOf("removed" to "6", DiagnosticAttributes.SDK_VERSION to "9.9.9")
        logger.errors.shouldBeEmpty()
        logger.warns.shouldBeEmpty()

        val errorCause = IllegalStateException("route switched")
        reporter.report(DiagnosticMarker.ENDPOINT_FALLBACK, "Fell back", { mapOf("to" to "v2") }, errorCause)

        val (error, details) = logger.errors.single()
        error.message shouldBe "[wba_endpoint_fallback] Fell back"
        error.cause shouldBe errorCause
        details shouldBe mapOf("to" to "v2", DiagnosticAttributes.SDK_VERSION to "9.9.9")
        logger.fatals shouldHaveSize 2

        reporter.report(
            DiagnosticMarker.SEND_FAILED,
            "Batch was not sent",
            { mapOf("code" to "500", "attempts" to "10") },
            IllegalStateException("ignored for warn"),
        )

        logger.warns.single() shouldBe
            "[wba_send_failed] Batch was not sent code=500, attempts=10, sdk_version=9.9.9"
        logger.errors shouldHaveSize 1
        logger.fatals shouldHaveSize 2
    }

    @Test
    fun levelGatesMarkers() {
        val cases = mapOf(
            LogLevel.OFF to emptyList<LogLevel>(),
            LogLevel.FATAL to listOf(LogLevel.FATAL),
            LogLevel.ERROR to listOf(LogLevel.FATAL, LogLevel.ERROR),
            LogLevel.WARN to listOf(LogLevel.FATAL, LogLevel.ERROR, LogLevel.WARN),
        )

        for ((threshold, delivered) in cases) {
            val gated = TestLogger(logLevel = threshold)
            val gatedReporter = DiagnosticsReporter(log = gated, sdkVersion = "9.9.9")

            gatedReporter.report(DiagnosticMarker.QUEUE_EVICTION, "evicted")
            gatedReporter.report(DiagnosticMarker.ENDPOINT_FALLBACK, "fallback")
            gatedReporter.report(DiagnosticMarker.SEND_FAILED, "failed")

            gated.fatals shouldHaveSize delivered.count { it == LogLevel.FATAL }
            gated.errors shouldHaveSize delivered.count { it == LogLevel.ERROR }
            gated.warns shouldHaveSize delivered.count { it == LogLevel.WARN }
        }
    }

    @Test
    fun markersHaveExpectedIdsAndLevels() {
        DiagnosticMarker.entries.associate { it.id to it.level } shouldBe mapOf(
            "wba_queue_eviction" to LogLevel.FATAL,
            "wba_insert_failed" to LogLevel.FATAL,
            "wba_send_failed" to LogLevel.WARN,
            "wba_endpoint_fallback" to LogLevel.ERROR,
            "wba_send_loop_restarted" to LogLevel.WARN,
        )
    }

    @Test
    fun everyReportIsDelivered() {
        repeat(100) { reporter.report(DiagnosticMarker.QUEUE_EVICTION, "evicted") }

        logger.fatals shouldHaveSize 100
    }

    @Test
    fun doesNotPropagateLoggerFailure() {
        val brokenReporter = DiagnosticsReporter(
            log = object : TestLogger() {
                override fun logError(e: Error, details: Map<String, String>) = error("broken logger")
                override fun logFatal(e: Error, details: Map<String, String>) = error("broken logger")
                override fun logWarn(message: String) = error("broken logger")
            },
            sdkVersion = "9.9.9",
        )

        brokenReporter.report(DiagnosticMarker.QUEUE_EVICTION, "evicted")
        brokenReporter.report(DiagnosticMarker.ENDPOINT_FALLBACK, "fallback")
        brokenReporter.report(DiagnosticMarker.SEND_FAILED, "failed")
    }

    @Test
    fun doesNotPropagateLoggerError() {
        // A host logger may throw any Error; report() is not suspend, so it must swallow it too.
        val brokenReporter = DiagnosticsReporter(
            log = object : TestLogger() {
                override fun logError(e: Error, details: Map<String, String>): Unit = throw AssertionError("broken logger")
                override fun logFatal(e: Error, details: Map<String, String>): Unit = throw AssertionError("broken logger")
                override fun logWarn(message: String): Unit = throw AssertionError("broken logger")
            },
            sdkVersion = "9.9.9",
        )

        brokenReporter.report(DiagnosticMarker.QUEUE_EVICTION, "evicted")
        brokenReporter.report(DiagnosticMarker.ENDPOINT_FALLBACK, "fallback")
        brokenReporter.report(DiagnosticMarker.SEND_FAILED, "failed")
    }

    @Test
    fun lazyAttributesAreBuiltOnlyAfterTheLevelGate() {
        var built = false
        val attributesProvider: () -> Map<String, String> = {
            built = true
            mapOf("code" to "500")
        }

        val gated = DiagnosticsReporter(log = TestLogger(logLevel = LogLevel.OFF), sdkVersion = "9.9.9")
        gated.report(DiagnosticMarker.SEND_FAILED, "failed", attributesProvider = attributesProvider)
        built shouldBe false

        reporter.report(DiagnosticMarker.SEND_FAILED, "failed", attributesProvider = attributesProvider)
        built shouldBe true
        logger.warns.single() shouldContain "code=500"
    }

    @Test
    fun sdkVersionAttributeIsNotOverriddenByCaller() {
        reporter.report(DiagnosticMarker.QUEUE_EVICTION, "evicted", { mapOf(DiagnosticAttributes.SDK_VERSION to "fake") })
        reporter.report(DiagnosticMarker.SEND_FAILED, "failed", { mapOf(DiagnosticAttributes.SDK_VERSION to "fake") })

        logger.fatals.single().second shouldContain (DiagnosticAttributes.SDK_VERSION to "9.9.9")
        logger.warns.single() shouldStartWith "[wba_send_failed] failed"
        logger.warns.single() shouldContain "sdk_version=9.9.9"
    }
}
