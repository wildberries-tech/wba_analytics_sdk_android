package ru.wildberries.pub.analytics

import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.event.EventsRepository
import java.time.Clock
import java.time.ZonedDateTime
import ru.wildberries.pub.analytics.utils.mockLogger

@OptIn(ExperimentalCoroutinesApi::class)
internal class WBAnalytics2EventSizeLimitTest {

    private val repository = mockk<EventsRepository>(relaxed = true)
    private val log = mockLogger()

    @Test
    fun oversizedEventIsDroppedAndReported() = runTest {
        val subject = newSubject()

        subject.logEvent("begin_checkout", eventWithItemsOfSize(MAX_EVENT_EXTRAS_SIZE_IN_BYTES.toInt()))
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.add(any()) }
        verify(exactly = 1) { log.logFatal(any(), match { it["name"] == "begin_checkout" }) }
        verify(exactly = 0) { log.logError(any(), any()) }
    }

    @Test
    fun repeatedOversizedEventIsReportedAsFatalOnce() = runTest {
        val subject = newSubject()

        repeat(3) {
            subject.logEvent("begin_checkout", eventWithItemsOfSize(MAX_EVENT_EXTRAS_SIZE_IN_BYTES.toInt()))
        }
        advanceUntilIdle()

        verify(exactly = 1) { log.logFatal(any(), any()) }
        verify(exactly = 0) { log.logError(any(), any()) }
        verify(exactly = 2) { log.logWarn(any()) }
    }

    @Test
    fun eventExactlyAtLimitIsStored() = runTest {
        val subject = newSubject()
        val jsonOverhead = """{"items":""}""".length

        subject.logEvent(
            "begin_checkout",
            eventWithItemsOfSize(MAX_EVENT_EXTRAS_SIZE_IN_BYTES.toInt() - jsonOverhead),
        )
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.add(any()) }
    }

    @Test
    fun regularEventIsStored() = runTest {
        val subject = newSubject()

        subject.logEvent("view_cart", mapOf("a" to "1"))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.add(match { it.name == "view_cart" }) }
    }

    private fun TestScope.newSubject(): WBAnalytics2Impl {
        val zonedDateTime = ZonedDateTime.now()
        val consumerScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        return testWBAnalytics2Impl(
            coroutineScopeFactory = object : CoroutineScopeFactory {
                override fun create(debugName: String) = consumerScope
            },
            clock = Clock.fixed(zonedDateTime.toInstant(), zonedDateTime.zone),
            eventsRepository = repository,
            log = log,
        )
    }

    private fun eventWithItemsOfSize(size: Int) =
        JsonObject(mapOf("items" to JsonPrimitive("x".repeat(size))))
}
