package ru.wildberries.pub.analytics.diagnostics

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.db.EventEntity
import ru.wildberries.pub.analytics.db.EvictedEventsGroup
import ru.wildberries.pub.analytics.event.EvictionResult
import ru.wildberries.pub.analytics.device.RandomIdGenerator
import java.time.Clock

internal class HostLoggerCompatibilityTest {

    private val eviction = EvictionResult(
        limit = 10_000,
        sizeBefore = 10_150,
        removed = 150,
        groups = listOf(
            EvictedEventsGroup(name = "view_item", importance = EventEntity.IMPORTANCE_NORMAL, count = 149),
            EvictedEventsGroup(name = "begin_checkout", importance = EventEntity.IMPORTANCE_HIGH, count = 1),
        ),
    )

    private fun reporterFor(logger: WBAnalytics2Logger): QueueEvictionReporter = QueueEvictionReporter(
        reporter = DiagnosticsReporter(log = logger, sdkVersion = "1.0.60"),
        clock = Clock.systemUTC(),
        idGenerator = RandomIdGenerator(),
    )

    @Test
    fun legacyHostReceivesEvictionThroughLogFatalDefaultDelegation() {
        val hostLogger = LegacyHostLogger()
        reporterFor(hostLogger).report(eviction)

        val error = hostLogger.nonFatals.single()
        error.cause?.message.orEmpty() shouldStartWith "[wba_queue_eviction]"
        val detailsString = error.message.orEmpty()
        detailsString shouldContain "removed=150"
        detailsString shouldContain "removed_important=1"
        detailsString shouldContain "groups=view_item:0=149;begin_checkout:100=1"
        detailsString shouldContain "sdk_version=1.0.60"
    }

    @Test
    fun hostImplementingLogFatalReceivesEvictionThereAndNotInLogError() {
        val hostLogger = FatalAwareHostLogger()
        reporterFor(hostLogger).report(eviction)

        val (error, details) = hostLogger.fatals.single()
        error.message.orEmpty() shouldStartWith "[wba_queue_eviction]"
        details shouldContain ("removed" to "150")
        details shouldContain ("sdk_version" to "1.0.60")

        hostLogger.nonFatals.shouldBeEmpty()
        hostLogger.fatals shouldHaveSize 1
    }

    private abstract class RecordingHostLogger : WBAnalytics2Logger {
        val nonFatals = mutableListOf<SuppressedErrorException>()
        @Suppress("OVERRIDE_DEPRECATION")
        override val isEnabled: Boolean get() = true
        override fun logDebug(message: String) = Unit
        override fun logException(e: Exception) = Unit
        override fun logWarn(message: String) = Unit
        override fun logError(e: Error, details: Map<String, String>) {
            val detailsString = details.entries.joinToString { (name, value) -> "$name=$value" }
            nonFatals += SuppressedErrorException("Error Details: $detailsString", e)
        }
    }

    private class LegacyHostLogger : RecordingHostLogger()

    private class FatalAwareHostLogger : RecordingHostLogger() {
        val fatals = mutableListOf<Pair<Error, Map<String, String>>>()
        override fun logFatal(e: Error, details: Map<String, String>) {
            fatals += e to details
        }
    }

    private class SuppressedErrorException(message: String, cause: Throwable) : Exception(message, cause)
}
